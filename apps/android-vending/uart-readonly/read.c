#include <jni.h>
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <sys/ioctl.h>
#include <termios.h>
#include <unistd.h>
#if PRICE_SYNC
#include <stdio.h>
#endif

#if CANCEL_PROBE
#define PROBE(name) Java_vn_tcn_vending_cancelprobe_CancelProbe_##name
#else
#define PROBE(name) Java_vn_tcn_vending_uartread_ReadProbe_##name
#endif
JNIEXPORT jint JNICALL PROBE(openInput)(JNIEnv *env, jclass cls, jint port) {
    (void)env; (void)cls;
    if (port != 1 && port != 2) return -ENODEV;
#if CANCEL_PROBE
    if (port != 1) return -ENODEV;
#endif
    int fd = open(port == 1 ? "/dev/ttymxc1" : "/dev/ttysWK2",
                  (PRICE_SYNC ? O_RDWR : O_RDONLY) | O_NONBLOCK | O_NOCTTY | O_CLOEXEC);
    if (fd < 0) return -errno;
    struct termios t;
    if (ioctl(fd, TCGETS, &t) < 0) {
        int err = errno;
        close(fd);
        return -err;
    }
    if ((t.c_cflag & (CBAUD | CSIZE | PARENB | CSTOPB | CRTSCTS | CREAD)) != (B38400 | CS8 | CREAD)
            || (t.c_lflag & (ICANON | ECHO | ECHONL)) || (t.c_iflag & (IXON | IXOFF | IXANY))) {
        close(fd);
        return -EPROTO;
    }
    if (PRICE_SYNC && ioctl(fd, TIOCEXCL, 0) < 0) { close(fd); return -EBUSY; }
    return fd;
}

#if PRICE_SYNC
static jboolean send_body(int fd, const char *body) {
    char wire[48];
    int sum = 0;
    for (int i = 0; body[i]; ++i) sum += body[i];
    int len = snprintf(wire,sizeof(wire),"$$$%s%d%s",body,sum,"%%%");
    return len > 0 && len < (int)sizeof(wire) && write(fd,wire,len) == len;
}
#if CANCEL_PROBE
JNIEXPORT jboolean JNICALL PROBE(probe)(JNIEnv *env, jclass cls, jint fd, jboolean cancel) {
    (void)env; (void)cls;
    static int attempted;
    if (!cancel) return send_body(fd,"|G|");
    if (attempted) return JNI_FALSE;
    attempted = 1;
    return send_body(fd,"|H|K|11|");
}
#else
JNIEXPORT jboolean JNICALL PROBE(refundCommand)(JNIEnv *env, jclass cls, jint fd, jboolean cancel) {
    (void)env; (void)cls;
    return send_body(fd,cancel ? "|H|K|11|" : "|G|");
}
JNIEXPORT jboolean JNICALL PROBE(queryInfo)(JNIEnv *env, jclass cls, jint fd, jboolean slots) {
    (void)env; (void)cls;
    return send_body(fd,slots ? "|C|" : "|F|");
}
JNIEXPORT jboolean JNICALL PROBE(priceCommand)(JNIEnv *env, jclass cls, jint fd, jint slot, jint value) {
    (void)env; (void)cls;
    if (slot < 1 || slot > 999 || value < 0 || value > 99999999) return JNI_FALSE;
    char body[32];
    if (value % 100) snprintf(body,sizeof(body),"|P|74|%d|%d|%d.%02d|",slot,slot,value/100,value%100);
    else if (value) snprintf(body,sizeof(body),"|P|74|%d|%d|%d|",slot,slot,value/100);
    else snprintf(body,sizeof(body),"|O|74|%d|",slot);
    return send_body(fd,body);
}
JNIEXPORT jboolean JNICALL PROBE(selectSlot)(JNIEnv *env, jclass cls, jint fd, jint slot) {
    (void)env; (void)cls;
    if (slot < 1 || slot > 999) return JNI_FALSE;
    char body[16];
    snprintf(body,sizeof(body),"|H|S|%d|",slot);
    return send_body(fd,body);
}
#endif
#endif

JNIEXPORT jint JNICALL PROBE(readInput)(JNIEnv *env, jclass cls, jint fd, jbyteArray bytes) {
    (void)cls;
    struct pollfd p = {fd, POLLIN, 0};
    int rc = poll(&p, 1, PRICE_SYNC ? 60 : 250);
    if (rc == 0 || (rc < 0 && errno == EINTR)) return 0;
    if (rc < 0) return -errno;
    if (!(p.revents & POLLIN)) return -EIO;
    jbyte buf[256];
    if ((*env)->GetArrayLength(env, bytes) < 256) return -EINVAL;
    ssize_t n = read(fd, buf, sizeof(buf));
    if (n < 0) return errno == EAGAIN || errno == EINTR ? 0 : -errno;
    if (!n) return -EIO;
    (*env)->SetByteArrayRegion(env, bytes, 0, n, buf);
    return (jint)n;
}

JNIEXPORT void JNICALL PROBE(closeInput)(JNIEnv *env, jclass cls, jint fd) {
    (void)env; (void)cls;
    if (PRICE_SYNC) ioctl(fd, TIOCNXCL, 0);
    close(fd);
}
