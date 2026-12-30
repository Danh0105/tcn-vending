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
    if (PRICE_SYNC && ioctl(fd, TIOCEXCL, 0) < 0) { close(fd); return -EBUSY; }
    struct termios t;
    int err;
    if (ioctl(fd, TCGETS, &t) < 0) { err = errno; goto fail; }
#if KIOSK && PRICE_SYNC
    // On a cold INBOX310 boot there is no stock app to configure the local UART.
    if (port == 1) {
        cfmakeraw(&t);
        t.c_iflag &= ~(IXON | IXOFF | IXANY);
        t.c_cflag &= ~(CBAUD | CSIZE | PARENB | CSTOPB | CRTSCTS);
        t.c_cflag |= B38400 | CS8 | CLOCAL | CREAD;
        t.c_cc[VMIN] = 0;
        t.c_cc[VTIME] = 0;
        if (ioctl(fd, TCSETS, &t) < 0 || ioctl(fd, TCGETS, &t) < 0) {
            err = errno;
            goto fail;
        }
    }
#endif
    if ((t.c_cflag & (CBAUD | CSIZE | PARENB | CSTOPB | CRTSCTS | CREAD)) != (B38400 | CS8 | CREAD)
            || (t.c_lflag & (ICANON | ECHO | ECHONL)) || (t.c_iflag & (IXON | IXOFF | IXANY))) {
        err = EPROTO;
        goto fail;
    }
    return fd;

fail:
    if (PRICE_SYNC) ioctl(fd, TIOCNXCL, 0);
    close(fd);
    return -err;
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
#if KIOSK
JNIEXPORT jboolean JNICALL PROBE(stockCommand)(JNIEnv *env, jclass cls, jint fd, jint slot, jint value) {
    (void)env; (void)cls;
    if (slot < 1 || slot > 999 || value < 0 || value > 999) return JNI_FALSE;
    char body[32];
    snprintf(body,sizeof(body),"|P|72|%d,%d|",slot,value);
    return send_body(fd,body);
}
#endif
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
JNIEXPORT jboolean JNICALL PROBE(paymentCommand)(JNIEnv *env, jclass cls, jint fd, jint command, jint slot, jint price) {
    (void)env; (void)cls;
#if KIOSK
    switch(command) {
        case 1: return send_body(fd,"|P|65|0|");
        case 2: return send_body(fd,"|P|66|0|");
        case 3: return send_body(fd,"|O|65|");
        case 4: return send_body(fd,"|O|66|");
        case 5: return send_body(fd,"|G|");
        case 8: return send_body(fd,"|P|65|1|1|1|");
        case 9: return send_body(fd,"|P|66|1|");
        default: break;
    }
    if(slot<1 || slot>999 || price<1 || price>99999999) return JNI_FALSE;
    char body[40];
    if(command==6) snprintf(body,sizeof(body),"|H|S|%d|",slot);
    else if(command==7) snprintf(body,sizeof(body),"|A|%d.%02d|%d|16||",price/100,price%100,slot);
    else return JNI_FALSE;
    return send_body(fd,body);
#else
    (void)fd; (void)command; (void)slot; (void)price;
    return JNI_FALSE;
#endif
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
