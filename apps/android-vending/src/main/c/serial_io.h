#ifndef TCN_SERIAL_IO_H
#define TCN_SERIAL_IO_H

#include <errno.h>
#include <poll.h>
#include <stdint.h>
#include <sys/ioctl.h>
#include <time.h>
#include <unistd.h>

static inline int64_t now_ms(void) {
    struct timespec time;
    if (clock_gettime(CLOCK_MONOTONIC, &time) < 0) return -1;
    return (int64_t)time.tv_sec * 1000 + time.tv_nsec / 1000000;
}

static inline int retry_ioctl(int fd, unsigned long request, void *argument) {
    int result;
    do { result = ioctl(fd, request, argument); } while (result < 0 && errno == EINTR);
    return result == -1 ? -errno : result;
}

static inline int wait_fd(int fd, short events, int64_t deadline) {
    struct pollfd item = {fd, events, 0};
    for (;;) {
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

static inline int read_bytes(int fd, char *data, size_t size, int64_t deadline) {
    for (;;) {
        int result = wait_fd(fd, POLLIN, deadline);
        if (result <= 0) return result;
        ssize_t count = read(fd, data, size);
        if (count > 0) return (int)count;
        if (count == 0 || errno == EAGAIN || errno == EWOULDBLOCK || errno == EINTR) {
            if (now_ms() >= deadline) return 0;
            continue;
        }
        return -errno;
    }
}

static inline int write_all(int fd, const char *data, size_t size, int64_t deadline) {
    size_t offset = 0;
    while (offset < size) {
        int ready = wait_fd(fd, POLLOUT, deadline);
        if (ready <= 0) return ready == 0 ? -ETIMEDOUT : ready;
        ssize_t count = write(fd, data + offset, size - offset);
        if (count > 0) {
            offset += (size_t)count;
        } else if (count < 0 && errno != EINTR && errno != EAGAIN && errno != EWOULDBLOCK) {
            return -errno;
        }
        if (offset < size && now_ms() >= deadline) return -ETIMEDOUT;
    }
    return (int)offset;
}

#endif
