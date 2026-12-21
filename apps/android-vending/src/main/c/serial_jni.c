#include <jni.h>
#include <android/log.h>
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <pthread.h>
#include <stdint.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/stat.h>
#include <termios.h>
#include <time.h>
#include <unistd.h>

#include "serial_io.h"
#include "../../../../../packages/serial-sdk/common_query.h"

#define UART "/dev/ttymxc1"
#define MAX_IO 256
#define JNI_NAME(name) Java_vn_tcn_vending_transport_NativeSerialTransport_##name

static pthread_mutex_t mutex = PTHREAD_MUTEX_INITIALIZER;
static int uart = -1;

static void close_locked(void) {
    if (uart >= 0) {
        __android_log_print(ANDROID_LOG_INFO, "TcnVendUart", "close fd=%d", uart);
        close(uart);
    }
    uart = -1;
}

/* No other process configures this line now that stock is gone: set it explicitly on every open. */
static int configure_common(void) {
    struct termios cfg;
    memset(&cfg, 0, sizeof(cfg));
    int rc = retry_ioctl(uart, TCGETS, &cfg);
    if (rc < 0) return rc;
    cfmakeraw(&cfg);
    cfg.c_cflag &= ~(CBAUD | CSIZE | PARENB | CSTOPB | CRTSCTS);
    cfg.c_cflag |= B38400 | CS8 | CLOCAL | CREAD;
    cfg.c_cc[VMIN] = 0;
    cfg.c_cc[VTIME] = 0;
    return retry_ioctl(uart, TCSETS, &cfg);
}

/* Re-checked before every write so a line reset elsewhere is never sent garbage. */
static int require_common_configuration(void) {
    struct termios cfg;
    memset(&cfg, 0, sizeof(cfg));
    int rc = retry_ioctl(uart, TCGETS, &cfg);
    if (rc == 0 && ((cfg.c_cflag & (CBAUD | CSIZE | PARENB | CSTOPB | CRTSCTS)) != (B38400 | CS8)
                    || (cfg.c_iflag & (IXON | IXOFF | IXANY)) || (cfg.c_lflag & ICANON))) return -EPROTO;
    return rc;
}

JNIEXPORT jint JNICALL JNI_NAME(nativeOpen)(JNIEnv *env, jclass type) {
    (void)env; (void)type;
    pthread_mutex_lock(&mutex);
    const char *stage = "open_device";
    int result;
    if (uart >= 0) {
        stage = "already_open";
        result = -EBUSY;
    } else {
        do { uart = open(UART, O_RDWR | O_NOCTTY | O_NONBLOCK | O_CLOEXEC); } while (uart < 0 && errno == EINTR);
        result = uart < 0 ? -errno : 0;
        if (result == 0) {
            stage = "TIOCEXCL";
            result = retry_ioctl(uart, TIOCEXCL, NULL);
        }
        if (result == 0) {
            stage = "configure";
            result = configure_common();
        }
        if (result < 0) close_locked();
    }
    __android_log_print(result == 0 ? ANDROID_LOG_INFO : ANDROID_LOG_WARN, "TcnVendUart",
                        "open stage=%s errno=%d fd=%d", stage, -result, uart);
    pthread_mutex_unlock(&mutex);
    return result;
}

/* Discards bytes the board queued while nothing was reading, so a long-idle line
   does not dump stale backlog into the next select the instant it is read. */
JNIEXPORT jint JNICALL JNI_NAME(nativeFlushInput)(JNIEnv *env, jclass type) {
    (void)env; (void)type;
    pthread_mutex_lock(&mutex);
    int rc = uart < 0 ? -ENOTCONN : (tcflush(uart, TCIFLUSH) < 0 ? -errno : 0);
    if (rc < 0) close_locked();
    pthread_mutex_unlock(&mutex);
    return rc;
}

JNIEXPORT void JNICALL JNI_NAME(nativeClose)(JNIEnv *env, jclass type) {
    (void)env; (void)type;
    pthread_mutex_lock(&mutex);
    close_locked();
    pthread_mutex_unlock(&mutex);
}

JNIEXPORT jint JNICALL JNI_NAME(nativeRead)(JNIEnv *env, jclass type, jbyteArray target, jint timeout) {
    (void)type;
    if (!target || timeout < 0 || timeout > 2000) return -EINVAL;
    jsize size = (*env)->GetArrayLength(env, target);
    if (size < 1 || size > MAX_IO) return -EINVAL;
    char data[MAX_IO];
    pthread_mutex_lock(&mutex);
    int rc = uart < 0 ? -ENOTCONN : read_bytes(uart, data, (size_t)size, now_ms() + timeout);
    if (rc < 0) close_locked();
    pthread_mutex_unlock(&mutex);
    if (rc > 0) {
        data[rc < MAX_IO ? rc : MAX_IO - 1] = '\0';
        __android_log_print(ANDROID_LOG_INFO, "TcnVendUart", "read size=%d data=%s", rc, data);
        (*env)->SetByteArrayRegion(env, target, 0, rc, (const jbyte *)data);
    }
    return rc;
}

JNIEXPORT jint JNICALL JNI_NAME(nativeWrite)(JNIEnv *env, jclass type, jbyteArray source) {
    (void)type;
    if (!source) return -EINVAL;
    jsize size = (*env)->GetArrayLength(env, source);
    if (size < 1 || size > MAX_IO) return -EINVAL;
    char data[MAX_IO];
    (*env)->GetByteArrayRegion(env, source, 0, size, (jbyte *)data);
    pthread_mutex_lock(&mutex);
    int rc = uart < 0 ? -ENOTCONN : require_common_configuration();
    if (rc == 0) rc = write_all(uart, data, (size_t)size, now_ms() + 500);
    __android_log_print(rc < 0 ? ANDROID_LOG_WARN : ANDROID_LOG_INFO, "TcnVendUart",
                        "write size=%d errno=%d fd=%d", (int)size, rc < 0 ? -rc : 0, uart);
    if (rc < 0) close_locked();
    pthread_mutex_unlock(&mutex);
    return rc;
}

/* Production inventory retains the same C exchange. Cash diagnostics use the separate guarded JNI. */
JNIEXPORT jint JNICALL JNI_NAME(nativeQuerySlots)(JNIEnv *env, jclass type) {
    (void)env;
    (void)type;
    char frame[32];
    int length = tcn_query_frame(TCN_QUERY_SLOTS, frame, sizeof(frame));
    if (!length) return -EINVAL;
    pthread_mutex_lock(&mutex);
    int rc = uart < 0 ? -ENOTCONN : require_common_configuration();
    if (rc == 0) rc = write_all(uart, frame, (size_t)length, now_ms() + 500);
    if (rc < 0) close_locked();
    pthread_mutex_unlock(&mutex);
    return rc;
}
