#include <jni.h>
#include <android/log.h>
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <termios.h>
#include <time.h>
#include <unistd.h>
#include "../../../../../packages/serial-sdk/common_query.h"

#define UART "/dev/ttymxc1"
#define GUARD_DIR "/data/local/tmp/tcn-diagnostic-guard"
#define LEASE GUARD_DIR "/lease"
#define CASH_LEASE GUARD_DIR "/cash-lease"
#define MAX_READ 1024
#define LEASE_MAX_CS 1000
#define JNI_NAME(name) Java_vn_tcn_diagnostic_transport_NativeSerialTransport_##name

static pthread_mutex_t mutex = PTHREAD_MUTEX_INITIALIZER;
static int uart = -1;
static int cancelled;
static int opened_once;
static int cash_fd;
static int active_cash;
static char last_cash_nonce[33];
static int cash_query;
static int sent_mask;
static int motor_attempted;
static int64_t last_write = -2000;

static int64_t now_ms(void) {
    struct timespec time;
    if (clock_gettime(CLOCK_MONOTONIC, &time) < 0) return -1;
    return (int64_t)time.tv_sec * 1000 + time.tv_nsec / 1000000;
}

static int read_small(const char *path, char *data, size_t capacity, int trusted) {
    int file;
    do { file = open(path, O_RDONLY | O_CLOEXEC | O_NOFOLLOW); } while (file < 0 && errno == EINTR);
    if (file < 0) return -errno;
    struct stat info;
    int result = -EACCES;
    if (!trusted || (fstat(file, &info) == 0 && S_ISREG(info.st_mode) && info.st_uid == 0
                     && (info.st_mode & 022) == 0)) {
        ssize_t size;
        do { size = read(file, data, capacity - 1); } while (size < 0 && errno == EINTR);
        result = size < 0 ? -errno : (int)size;
        if (size >= 0) data[size] = '\0';
    }
    close(file);
    return result;
}

static unsigned long long process_start(void) {
    char data[1024];
    if (read_small("/proc/self/stat", data, sizeof(data), 0) <= 0) return 0;
    char *fields = strrchr(data, ')');
    if (!fields || fields[1] != ' ') return 0;
    fields += 2;
    for (int index = 3; index < 22; index++) {
        fields = strchr(fields, ' ');
        if (!fields) return 0;
        fields++;
    }
    return strtoull(fields, NULL, 10);
}

static int boot_centis(unsigned long long *now) {
    char data[160];
    unsigned long long seconds, centis;
    if (read_small("/proc/uptime", data, sizeof(data), 0) <= 0 ||
        sscanf(data, "%llu.%2llu", &seconds, &centis) != 2) return 0;
    *now = seconds * 100 + centis;
    return 1;
}

/* The supervisor authorizes this trusted marker with the current lease. */
static int cash_run(char nonce[33], int *active) {
    char data[160], mode[16] = "FULL", extra;
    int timeout, baseline;
    *active = 0;
    if (read_small(GUARD_DIR "/cash-run", data, sizeof(data), 1) <= 0) return -2;
    int fields = sscanf(data, "%32[0-9a-f] %d %d %15s %c", nonce, &timeout, &baseline, mode, &extra);
    if ((fields != 3 && fields != 4) || strlen(nonce) != 32 || timeout < 1 || timeout > 15
            || baseline < 45 || baseline > 60) return -2;
    if (!strcmp(mode, "FULL")) return -1;
    if (!strcmp(mode, "PAYMENT")) return TCN_QUERY_PAYMENT;
    if (!strcmp(mode, "BALANCE")) return TCN_QUERY_BALANCE;
    if (!strcmp(mode, "ACTIVE_PAYMENT") || !strcmp(mode, "ACTIVE_BALANCE")) {
        *active = 1;
        return !strcmp(mode, "ACTIVE_PAYMENT") ? TCN_QUERY_PAYMENT : TCN_QUERY_BALANCE;
    }
    return -2;
}

/* Classic phases 1/2. Cash phases 3/4/5 keep motor and classic queries isolated. */
static int lease_phase(void) {
    struct stat dir;
    if (lstat(GUARD_DIR, &dir) < 0 || !S_ISDIR(dir.st_mode) ||
        dir.st_uid != 0 || (dir.st_mode & 022) != 0) return 0;
    int cash = lstat(CASH_LEASE, &dir) == 0;
    if (!cash && (errno != ENOENT || lstat(GUARD_DIR "/revoke", &dir) == 0 || errno != ENOENT)) return 0;
    char data[160], extra;
    if (read_small(cash ? CASH_LEASE : LEASE, data, sizeof(data), 1) <= 0) return 0;
    int pid, phase;
    unsigned long long start, expires, now;
    if (sscanf(data, "%d %llu %llu %d %c", &pid, &start, &expires, &phase, &extra) != 4 ||
        pid != getpid() || start == 0 || start != process_start()
        || (cash ? phase < 3 || phase > 7 : phase != 1 && phase != 2)) return 0;
    if (!boot_centis(&now)) return 0;
    return expires > now && expires - now <= LEASE_MAX_CS ? phase : 0;
}

static int motor_arm_slot(void) {
    if (uart < 0 || cash_fd || motor_attempted || lease_phase() != 2) return 0;
    char data[160], extra;
    int pid, slot;
    unsigned long long start, expires, now;
    if (read_small(GUARD_DIR "/motor-arm", data, sizeof(data), 1) <= 0 ||
        sscanf(data, "%d %llu %llu %d %c", &pid, &start, &expires, &slot, &extra) != 4 ||
        pid != getpid() || start == 0 || start != process_start() || slot < 1 || slot >= 1000 ||
        !boot_centis(&now) || expires <= now || expires - now > 3000) return 0;
    return slot;
}

static int retry_ioctl(int fd, unsigned long request, void *argument) {
    int result;
    do { result = ioctl(fd, request, argument); } while (result < 0 && errno == EINTR);
    return result == -1 ? -errno : result;
}

static void close_locked(void) {
    if (uart >= 0) {
        __android_log_print(ANDROID_LOG_INFO, "TcnUart", "close fd=%d", uart);
        close(uart);
    }
    uart = -1;
}

static int io_permission(int physical) {
    if (__atomic_load_n(&cancelled, __ATOMIC_ACQUIRE)) return -ECANCELED;
    if (physical) {
        int phase = lease_phase();
        if (physical == 1 ? cash_fd || phase != 2 : !cash_fd) return -EACCES;
        if (physical > 1) {
            char nonce[33] = {0};
            int current_active;
            if (cash_run(nonce, &current_active) != cash_query || current_active != active_cash
                    || strcmp(nonce, last_cash_nonce)) return -EACCES;
            if (active_cash ? phase != 7 || physical != 2
                    : phase < (physical == 3 ? 5 : 4) || phase > 5 || (cash_query >= 0 && phase != 4)) return -EACCES;
        }
    }
    return 0;
}

static int wait_fd(int fd, short events, int64_t deadline, int physical) {
    struct pollfd item = {fd, events, 0};
    for (;;) {
        int permission = io_permission(physical);
        if (permission < 0) return permission;
        int64_t current = now_ms();
        if (current < 0) return -EIO;
        int64_t left = deadline - current;
        int delay = left <= 0 ? 0 : (left > 50 ? 50 : (int)left);
        int result = poll(&item, 1, delay);
        if (result > 0) {
            if (item.revents & (POLLERR | POLLHUP | POLLNVAL)) return -EIO;
            if (item.revents & events) return 1;
        } else if (result < 0 && errno != EINTR) {
            return -errno;
        }
        if (left <= 0) return 0;
    }
}

static int read_bytes(int fd, char *data, size_t size, int64_t deadline, int physical) {
    for (;;) {
        int result = wait_fd(fd, POLLIN, deadline, physical);
        if (result <= 0) return result;
        result = io_permission(physical);
        if (result < 0) return result;
        ssize_t count = read(fd, data, size);
        if (count > 0) return (int)count;
        if (count == 0 || errno == EAGAIN || errno == EWOULDBLOCK || errno == EINTR) {
            if (now_ms() >= deadline) return 0;
            continue;
        }
        return -errno;
    }
}

typedef ssize_t (*write_operation)(int, const void *, size_t);

static int write_all(int fd, const char *data, size_t size, int64_t deadline,
                     int physical, write_operation send_bytes) {
    size_t offset = 0;
    while (offset < size) {
        int ready = wait_fd(fd, POLLOUT, deadline, physical);
        if (ready <= 0) return ready == 0 ? -ETIMEDOUT : ready;
        int permission = io_permission(physical);
        if (permission < 0) return permission;
        ssize_t count = send_bytes(fd, data + offset, size - offset);
        if (count > 0) {
            offset += (size_t)count;
        } else if (count < 0 && errno != EINTR && errno != EAGAIN && errno != EWOULDBLOCK) {
            return -errno;
        }
        if (offset < size && now_ms() >= deadline) return -ETIMEDOUT;
    }
    return (int)offset;
}

static int current_termios(struct termios *settings) {
    memset(settings, 0, sizeof(*settings));
    return uart < 0 ? -ENOTCONN : retry_ioctl(uart, TCGETS, settings);
}

static int require_common_configuration(void) {
    struct termios cfg;
    int rc = current_termios(&cfg);
    if (rc == 0 && ((cfg.c_cflag & (CBAUD | CSIZE | PARENB | CSTOPB | CRTSCTS)) != (B38400 | CS8)
                    || (cfg.c_iflag & (IXON | IXOFF | IXANY)) || (cfg.c_lflag & ICANON))) return -EPROTO;
    return rc;
}

JNIEXPORT jint JNICALL JNI_NAME(nativeLeasePhase)(JNIEnv *env, jclass type) {
    (void)env; (void)type;
    return lease_phase();
}

JNIEXPORT jint JNICALL JNI_NAME(nativeOpen)(JNIEnv *env, jclass type, jboolean cash, jstring approval) {
    (void)type;
    char nonce[33] = {0};
    const char *requested = cash && approval ? (*env)->GetStringUTFChars(env, approval, NULL) : NULL;
    pthread_mutex_lock(&mutex);
    int result = -EACCES;
    const char *stage = "inspection_lease";
    int selected_active = 0;
    int selected = cash ? cash_run(nonce, &selected_active) : -1;
    int open_phase = cash ? (selected_active ? 6 : 3) : 1;
    if (uart >= 0 || (!cash && opened_once)) {
        stage = uart >= 0 ? "already_open" : "process_already_used";
        result = -EBUSY;
    } else if (lease_phase() == open_phase && (!cash || (requested && selected >= -1
                    && !strcmp(requested, nonce) && strcmp(nonce, last_cash_nonce)))) {
        if (cash) {
            memcpy(last_cash_nonce, nonce, sizeof(last_cash_nonce));
            cash_query = selected;
            active_cash = selected_active;
        }
        stage = "open_device";
        do { uart = open(UART, O_RDWR | O_NOCTTY | O_NONBLOCK | O_CLOEXEC | O_NOFOLLOW); }
        while (uart < 0 && errno == EINTR);
        result = uart < 0 ? -errno : 0;
        if (result == 0) {
            stage = "TIOCEXCL";
            result = retry_ioctl(uart, TIOCEXCL, NULL);
        }
        int phase = lease_phase();
        if (result == 0 && (cash ? (active_cash ? phase != 6 && phase != 7 : phase < 3 || phase > 5)
                                : phase != 1 && phase != 2)) {
            stage = "lease_after_open";
            result = -EACCES;
        }
        if (result < 0) {
            close_locked();
        } else {
            opened_once = 1;
            cash_fd = cash;
            __atomic_store_n(&cancelled, 0, __ATOMIC_RELEASE);
            sent_mask = 0;
            motor_attempted = 0;
            last_write = -2000;
        }
    }
    __android_log_print(result == 0 ? ANDROID_LOG_INFO : ANDROID_LOG_WARN, "TcnUart",
                        "open stage=%s errno=%d fd=%d", stage, -result, uart);
    pthread_mutex_unlock(&mutex);
    if (requested) (*env)->ReleaseStringUTFChars(env, approval, requested);
    return result;
}

JNIEXPORT void JNICALL JNI_NAME(nativeCancel)(JNIEnv *env, jclass type) {
    (void)env; (void)type;
    __atomic_store_n(&cancelled, 1, __ATOMIC_RELEASE);
}

JNIEXPORT void JNICALL JNI_NAME(nativeClose)(JNIEnv *env, jclass type) {
    JNI_NAME(nativeCancel)(env, type);
    pthread_mutex_lock(&mutex);
    close_locked();
    pthread_mutex_unlock(&mutex);
}

JNIEXPORT jint JNICALL JNI_NAME(nativeState)(JNIEnv *env, jclass type) {
    (void)env; (void)type;
    pthread_mutex_lock(&mutex);
    int phase = uart >= 0 ? lease_phase() : 0;
    if (phase == 0 || __atomic_load_n(&cancelled, __ATOMIC_ACQUIRE)) {
        close_locked();
        phase = 0;
    }
    pthread_mutex_unlock(&mutex);
    return phase;
}

JNIEXPORT jintArray JNICALL JNI_NAME(nativeConfiguration)(JNIEnv *env, jclass type) {
    (void)type;
    struct termios cfg;
    pthread_mutex_lock(&mutex);
    int rc = lease_phase() == 0 ? -EACCES : current_termios(&cfg);
    __android_log_print(rc < 0 ? ANDROID_LOG_WARN : ANDROID_LOG_INFO, "TcnUart",
                        "inspect TCGETS errno=%d fd=%d", -rc, uart);
    pthread_mutex_unlock(&mutex);
    if (rc < 0) return NULL;
    jint values[] = {
        (cfg.c_cflag & CBAUD) == B38400 ? 38400 : -1,
        5 + (int)((cfg.c_cflag & CSIZE) >> 4),
        !(cfg.c_cflag & PARENB) ? 0 : ((cfg.c_cflag & PARODD) ? 1 : 2),
        (cfg.c_cflag & CSTOPB) ? 2 : 1, (cfg.c_cflag & CRTSCTS) != 0,
        (cfg.c_iflag & IXON) != 0, (cfg.c_iflag & IXOFF) != 0, (cfg.c_iflag & IXANY) != 0,
        cfg.c_cc[VMIN], cfg.c_cc[VTIME], (cfg.c_lflag & ICANON) != 0,
        (cfg.c_cflag & CREAD) != 0, (cfg.c_cflag & CLOCAL) != 0
    };
    jintArray result = (*env)->NewIntArray(env, (jsize)(sizeof(values) / sizeof(values[0])));
    if (result) (*env)->SetIntArrayRegion(env, result, 0, (jsize)(sizeof(values) / sizeof(values[0])), values);
    return result;
}

/* Separate explicit operation. Inspector and query UI never call it. */
JNIEXPORT jint JNICALL JNI_NAME(nativeConfigure)(JNIEnv *env, jclass type) {
    (void)env; (void)type;
    pthread_mutex_lock(&mutex);
    struct termios cfg;
    int result = io_permission(1);
    if (result == 0) result = current_termios(&cfg);
    if (result == 0) {
        cfg.c_cflag &= ~(CBAUD | CSIZE | PARENB);
        cfg.c_cflag |= B38400 | CS8;
        result = retry_ioctl(uart, TCSETS, &cfg);
    }
    pthread_mutex_unlock(&mutex);
    return result;
}

JNIEXPORT jint JNICALL JNI_NAME(nativeRead)(JNIEnv *env, jclass type, jbyteArray target, jint timeout) {
    (void)type;
    if (!target || timeout < 0 || timeout > 500) return -EINVAL;
    jsize size = (*env)->GetArrayLength(env, target);
    if (size < 1 || size > MAX_READ) return -EINVAL;
    char data[MAX_READ];
    pthread_mutex_lock(&mutex);
    int rc = uart < 0 ? -ENOTCONN : read_bytes(uart, data, (size_t)size, now_ms() + timeout, cash_fd ? 2 : 1);
    if (rc < 0) close_locked();
    pthread_mutex_unlock(&mutex);
    if (rc > 0) (*env)->SetByteArrayRegion(env, target, 0, rc, (const jbyte *)data);
    return rc;
}

JNIEXPORT jint JNICALL JNI_NAME(nativePoll)(JNIEnv *env, jclass type, jint timeout) {
    (void)env; (void)type;
    if (timeout < 0 || timeout > 500) return -EINVAL;
    pthread_mutex_lock(&mutex);
    int rc = uart < 0 ? -ENOTCONN : wait_fd(uart, POLLIN, now_ms() + timeout, cash_fd ? 2 : 1);
    if (rc < 0) close_locked();
    pthread_mutex_unlock(&mutex);
    return rc;
}

JNIEXPORT jint JNICALL JNI_NAME(nativeWrite)(JNIEnv *env, jclass type, jint query) {
    (void)env; (void)type;
    char frame[32];
    int length = tcn_query_frame(query, frame, sizeof(frame));
    if (length == 0) return -EINVAL;
    pthread_mutex_lock(&mutex);
    int rc = uart < 0 ? -ENOTCONN : io_permission(cash_fd ? 2 : 1);
    if (rc == 0 && !tcn_query_permitted(query, lease_phase())) rc = -EACCES;
    if (rc == 0 && cash_fd && cash_query >= 0 && query != cash_query) rc = -EACCES;
    if (rc == 0) rc = require_common_configuration();
    if (rc == 0 && cash_fd && active_cash) {
        struct termios cfg;
        rc = current_termios(&cfg);
        if (rc == 0 && (cfg.c_cflag & (CREAD | CLOCAL)) != (CREAD | CLOCAL)) rc = -EPROTO;
    }
    int64_t now = now_ms();
    if (rc == 0 && (motor_attempted || (sent_mask & (1 << query)) || now - last_write < 2000)) rc = -EBUSY;
    if (rc == 0) {
        sent_mask |= 1 << query;
        last_write = now;
        int authorization = !cash_fd ? 1 : (query >= TCN_QUERY_ESCROW ? 3 : 2);
        rc = write_all(uart, frame, (size_t)length, now + 500, authorization, write);
    }
    if (rc < 0 && rc != -EBUSY) close_locked();
    pthread_mutex_unlock(&mutex);
    return rc;
}

JNIEXPORT jint JNICALL JNI_NAME(nativeArmedMotorSlot)(JNIEnv *env, jclass type) {
    (void)env; (void)type;
    pthread_mutex_lock(&mutex);
    int slot = motor_arm_slot();
    pthread_mutex_unlock(&mutex);
    return slot;
}

static size_t motor_frame(int slot, char *frame, size_t capacity) {
    char payload[20];
    int length = snprintf(payload, sizeof(payload), "|P|96|%d|", slot);
    if (length < 0 || (size_t)length >= sizeof(payload)) return 0;
    unsigned int checksum = 0;
    for (int i = 0; i < length; ++i) checksum += (unsigned char)payload[i];
    length = snprintf(frame, capacity, "$$$%s%u%%%%%%", payload, checksum);
    return length > 0 && (size_t)length < capacity ? (size_t)length : 0;
}

JNIEXPORT jint JNICALL JNI_NAME(nativeTestMotor)(JNIEnv *env, jclass type, jint slot) {
    (void)env; (void)type;
    if (slot < 1 || slot >= 1000) return -EINVAL;
    pthread_mutex_lock(&mutex);
    int rc = io_permission(1);
    if (rc == 0 && motor_arm_slot() != slot) rc = -EACCES;
    if (rc == 0) rc = require_common_configuration();
    if (rc == 0) {
        char frame[40];
        size_t length = motor_frame(slot, frame, sizeof(frame));
        motor_attempted = 1;
        rc = length > 0 ? write_all(uart, frame, length, now_ms() + 500, 1, write) : -EINVAL;
    }
    __android_log_print(rc < 0 ? ANDROID_LOG_WARN : ANDROID_LOG_INFO, "TcnUart",
                        "motor attempt slot=%d errno=%d fd=%d", slot, rc < 0 ? -rc : 0, uart);
    if (rc < 0) close_locked();
    pthread_mutex_unlock(&mutex);
    return rc;
}

static unsigned int test_writes;

JNIEXPORT jstring JNICALL JNI_NAME(nativeQueryFrameForTest)(JNIEnv *env, jclass type, jint query, jint phase) {
    (void)type;
    char frame[32];
    if (!tcn_query_permitted(query, phase) || !tcn_query_frame(query, frame, sizeof(frame))) return NULL;
    return (*env)->NewStringUTF(env, frame);
}
static ssize_t test_short_write(int fd, const void *buffer, size_t size) {
    test_writes++;
    if (test_writes == 1) { errno = EINTR; return -1; }
    if (test_writes == 2) { errno = EAGAIN; return -1; }
    return write(fd, buffer, size > 2 ? 2 : size);
}

/* Only app-private test file and unnamed sockets. Never inspects or opens a TTY. */
JNIEXPORT jint JNICALL JNI_NAME(nativeSelfTest)(JNIEnv *env, jclass type, jstring path) {
    (void)type;
    int result = 0;
    const char *file = (*env)->GetStringUTFChars(env, path, NULL);
    if (!file) return 0;
    int denied = open(file, O_RDONLY | O_CLOEXEC | O_NOFOLLOW);
    if (denied < 0 && errno == EACCES) result |= 1;
    if (denied >= 0) close(denied);
    (*env)->ReleaseStringUTFChars(env, path, file);
    int missing = open("/proc/self/tcn-diagnostic-does-not-exist", O_RDONLY | O_CLOEXEC);
    if (missing < 0 && errno == ENOENT) result |= 2;
    if (missing >= 0) close(missing);
    pthread_mutex_lock(&mutex);
    if (uart < 0) {
        char motor[40];
        if (motor_frame(11, motor, sizeof(motor)) > 0 && strcmp(motor, "$$$|P|96|11|785%%%") == 0
                && motor_arm_slot() == 0) result |= 64;
        int pair[2];
        if (socketpair(AF_UNIX, SOCK_STREAM, 0, pair) == 0) {
            __atomic_store_n(&cancelled, 0, __ATOMIC_RELEASE);
            char data[4] = {0};
            if (wait_fd(pair[1], POLLIN, now_ms() + 25, 0) == 0) result |= 4;
            test_writes = 0;
            if (write_all(pair[0], "ABCDEFG", 7, now_ms() + 500, 0, test_short_write) == 7 &&
                test_writes >= 6 && read_bytes(pair[1], data, sizeof(data), now_ms() + 500, 0) == 4 &&
                memcmp(data, "ABCD", 4) == 0 && read_bytes(pair[1], data, sizeof(data), now_ms() + 500, 0) == 3 &&
                memcmp(data, "EFG", 3) == 0) result |= 8;
            __atomic_store_n(&cancelled, 1, __ATOMIC_RELEASE);
            if (wait_fd(pair[1], POLLIN, now_ms() + 500, 0) == -ECANCELED) result |= 16;
            __atomic_store_n(&cancelled, 0, __ATOMIC_RELEASE);
            close(pair[0]);
            if (wait_fd(pair[1], POLLIN, now_ms() + 500, 0) == -EIO) result |= 32;
            close(pair[1]);
        }
    }
    pthread_mutex_unlock(&mutex);
    return result;
}
