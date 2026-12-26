#include <jni.h>
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <sys/ioctl.h>
#include <termios.h>
#include <unistd.h>
#include <string.h>
#include <stdio.h>

#define JNI(name) Java_vn_tcn_vending_price03_Price03_##name
static int used;
JNIEXPORT jint JNICALL JNI(openPort)(JNIEnv *env, jclass type) {
    (void)env; (void)type;
    int fd = open("/dev/ttymxc1", O_RDWR | O_NOCTTY | O_CLOEXEC | O_NONBLOCK);
    if (fd < 0) return -errno;
    struct termios t;
    if (ioctl(fd, TCGETS, &t) < 0 ||
        (t.c_cflag & (CBAUD|CSIZE|PARENB|CSTOPB|CRTSCTS|CREAD)) != (B38400|CS8|CREAD)
        || (t.c_lflag & (ICANON|ECHO|ECHONL)) || (t.c_iflag & (IXON|IXOFF|IXANY))
        || ioctl(fd, TIOCEXCL, 0) < 0) {
        close(fd);
        return -EPROTO;
    }
    return fd;
}
JNIEXPORT jint JNICALL JNI(send)(JNIEnv *env, jclass type, jint fd, jint command) {
    (void)env; (void)type;
    const char *wire;
    char query[32];
    if (command >= 1 && command <= 49) {
        char body[16];
        snprintf(body, sizeof(body), "|O|74|%d|", command);
        int sum = 0;
        for (int i = 0; body[i]; ++i) sum += body[i];
        snprintf(query, sizeof(query), "$$$%s%d%s", body, sum, "%%%");
        wire = query;
    } else if (command == 74) {
        if (used) return -EALREADY;
        used = 1;
        wire = "$$$|P|74|3|3|5|1086%%%";
    } else return -EINVAL;
    ssize_t n = write(fd, wire, strlen(wire));
    return n < 0 ? -errno : (jint)n;
}
JNIEXPORT jint JNICALL JNI(readPort)(JNIEnv *env, jclass type, jint fd, jbyteArray target) {
    (void)type;
    struct pollfd p = {fd, POLLIN, 0};
    int rc = poll(&p, 1, 100);
    if (rc == 0 || (rc < 0 && errno == EINTR)) return 0;
    if (rc < 0 || !(p.revents & POLLIN)) return -EIO;
    jbyte buf[512];
    if ((*env)->GetArrayLength(env,target) < 512) return -EINVAL;
    ssize_t n = read(fd, buf, sizeof(buf));
    if (n < 0 && (errno == EAGAIN || errno == EINTR)) return 0;
    if (n <= 0) return -EIO;
    (*env)->SetByteArrayRegion(env, target, 0, n, buf);
    return (jint)n;
}
JNIEXPORT void JNICALL JNI(closePort)(JNIEnv *env, jclass type, jint fd) {
    (void)env; (void)type;
    ioctl(fd, TIOCNXCL, 0);
    close(fd);
}
