/* Privileged, one-shot TCN MDB Bridge discovery. UART I/O is shared with the Common JNI. */
#include <fcntl.h>
#include <stdio.h>
#include <string.h>
#include <termios.h>
#include "serial_io.h"

#define PORT "/dev/ttymxc3"
#define WINDOW_MS 600
#define MAX_CAPTURE 4096

int tcn_audit_candidate(const char *path, int own_fd);

static int64_t wall_ms(void) {
    struct timespec time;
    return clock_gettime(CLOCK_REALTIME, &time) < 0 ? 0
        : (int64_t)time.tv_sec * 1000 + time.tv_nsec / 1000000;
}

static void record(const char *direction, const char *bytes, size_t length) {
    printf("%s %lld ", direction, (long long)wall_ms());
    for (size_t i = 0; i < length; i++) printf("%02X", (unsigned char)bytes[i]);
    putchar('\n');
}

static int known_console(const char *file) {
    char text[2048];
    FILE *stream = fopen(file, "r");
    if (!stream) return -errno;
    size_t length = fread(text, 1, sizeof(text) - 1, stream);
    int failed = ferror(stream);
    fclose(stream);
    text[length] = '\0';
    if (failed || length == sizeof(text) - 1) return -EIO;
    return strstr(text, "ttymxc3") != NULL;
}

static int status(const char *stage, int error) {
    printf("RESULT %s %d\n", stage, error < 0 ? -error : error);
    return error == 0 ? 0 : 1;
}

int main(int argc, char **argv) {
    if (argc != 3 || strcmp(argv[2], PORT) || geteuid() != 0) return status("policy", -EACCES);
    printf("PORT %s\n", PORT);
    int console = known_console("/proc/cmdline");
    int active = known_console("/sys/class/tty/console/active");
    if (console != 0 || (active != 0 && active != -ENOENT)) return status("console_check", -EBUSY);
    if (tcn_audit_candidate(PORT, -1) != 0) return status("ownership_before_open", -EBUSY);
    if (!strcmp(argv[1], "audit")) return status("audit", 0);
    if (strcmp(argv[1], "query-paper")) return status("policy", -EACCES);

    int fd = open(PORT, O_RDWR | O_NOCTTY | O_NONBLOCK | O_CLOEXEC);
    if (fd < 0) return status("open", -errno);
    const char *stage = "exclusive";
    int rc = retry_ioctl(fd, TIOCEXCL, NULL);
    struct termios original, requested, confirmed;
    int restore = 0;
    if (rc < 0) goto done;
    stage = "ownership_after_open";
    if (tcn_audit_candidate(PORT, fd) != 0) {
        rc = -EBUSY;
        goto done;
    }
    stage = "termios_before";
    rc = retry_ioctl(fd, TCGETS, &original);
    if (rc < 0) goto done;
    printf("TERM_BEFORE iflag=%08lX cflag=%08lX oflag=%08lX lflag=%08lX\n",
           (unsigned long)original.c_iflag, (unsigned long)original.c_cflag,
           (unsigned long)original.c_oflag, (unsigned long)original.c_lflag);
    if (original.c_cflag & (CSTOPB | CRTSCTS)) {
        stage = "stock_stopbits_or_flow_mismatch";
        rc = -EPROTO;
        goto done;
    }
    requested = original;
    cfmakeraw(&requested);
    requested.c_iflag &= ~(IXON | IXOFF | IXANY);
    requested.c_cflag &= ~(CBAUD | CSIZE | PARENB | PARODD | CSTOPB | CRTSCTS);
    requested.c_cflag |= B9600 | CS8 | CLOCAL | CREAD;
    requested.c_cc[VMIN] = 0;
    requested.c_cc[VTIME] = 0;
    stage = "configure";
    restore = 1;
    rc = retry_ioctl(fd, TCSETS, &requested);
    if (rc < 0) goto done;
    stage = "verify_configuration";
    rc = retry_ioctl(fd, TCGETS, &confirmed);
    if (rc < 0) goto done;
    if ((confirmed.c_cflag & (CBAUD | CSIZE | PARENB | CSTOPB | CRTSCTS)) != (B9600 | CS8)
            || (confirmed.c_iflag & (IXON | IXOFF | IXANY)) || (confirmed.c_lflag & ICANON)) {
        rc = -EPROTO;
        goto done;
    }
    puts("TERM_ACTIVE 9600 8N1 flow=none");

    char buffer[256];
    stage = "reader_preflight";
    rc = read_bytes(fd, buffer, sizeof(buffer), now_ms() + 50);
    if (rc < 0) goto done;
    if (rc > 0) record("PRE_RX", buffer, (size_t)rc);
    printf("PRE_READ_BYTES %d\n", rc);
    stage = "ownership_before_tx";
    if (tcn_audit_candidate(PORT, fd) != 0) {
        rc = -EBUSY;
        goto done;
    }
    static const char query[] = {0x48, 0x01, 0x0C, 0x55};
    stage = "tx_ready";
    rc = wait_fd(fd, POLLOUT, now_ms() + 100);
    if (rc < 0) goto done;
    if (rc == 0) {
        rc = -ETIMEDOUT;
        goto done;
    }
    stage = "tx";
    ssize_t sent;
    do { sent = write(fd, query, sizeof(query)); } while (sent < 0 && errno == EINTR);
    if (sent > 0) record("TX", query, (size_t)sent);
    if (sent != (ssize_t)sizeof(query)) {
        rc = sent < 0 ? -errno : -EIO;
        goto done;
    }

    stage = "rx";
    int total = 0;
    int64_t deadline = now_ms() + WINDOW_MS;
    while (now_ms() < deadline) {
        rc = read_bytes(fd, buffer, sizeof(buffer), deadline);
        if (rc < 0) break;
        if (rc == 0) break;
        record("RX", buffer, (size_t)rc);
        total += rc;
        if (total >= MAX_CAPTURE) {
            rc = -EOVERFLOW;
            break;
        }
    }
    printf("RX_BYTES %d\n", total);
done:
    if (restore) {
        int restored = retry_ioctl(fd, TCSETS, &original);
        printf("TERM_RESTORE_ERRNO %d\n", -restored);
        if (restored < 0 && rc >= 0) {
            rc = restored;
            stage = "restore_termios";
        }
    }
    close(fd);
    return status(stage, rc < 0 ? rc : 0);
}
