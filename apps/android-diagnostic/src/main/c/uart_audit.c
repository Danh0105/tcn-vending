/* Root-side procfs audit. stat() follows FD links without opening the underlying devices. */
#include <dirent.h>
#include <errno.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

static int is_number(const char *name) {
    return *name && strspn(name, "0123456789") == strlen(name);
}

static int gone(int error) {
    return error == ENOENT || error == ESRCH || error == ENOTDIR;
}

static void process_name(const char *pid, char *name, size_t size) {
    char path[128];
    snprintf(path, sizeof(path), "/proc/%s/cmdline", pid);
    FILE *file = fopen(path, "r");
    if (file) {
        size_t read = fread(name, 1, size - 1, file);
        name[read] = '\0';
        fclose(file);
    }
    if (!*name) snprintf(name, size, "-");
    for (char *p = name; *p; p++) {
        if (*p <= ' ' || *p > '~') *p = '?';
    }
}

static int audit_pid(const char *pid, const struct stat *primary, const struct stat *secondary,
                     int own_fd, int *holders) {
    char path[128], name[128] = {0};
    process_name(pid, name, sizeof(name));
    const char stock[] = "com.tcn.vending";
    if (secondary && strncmp(name, stock, sizeof(stock) - 1) == 0 &&
        (name[sizeof(stock) - 1] == '\0' || name[sizeof(stock) - 1] == ':')) {
        printf("STOCK %s %s\n", pid, name);
    }
    snprintf(path, sizeof(path), "/proc/%s/fd", pid);
    DIR *fds = opendir(path);
    if (!fds) return gone(errno) ? 0 : -1;
    int complete = 1;
    for (;;) {
        errno = 0;
        struct dirent *fd = readdir(fds);
        if (!fd) {
            if (errno != 0 && !gone(errno)) complete = 0;
            break;
        }
        if (!is_number(fd->d_name)) continue;
        if (own_fd >= 0 && atoi(pid) == getpid() && atoi(fd->d_name) == own_fd) continue;
        if (snprintf(path, sizeof(path), "/proc/%s/fd/%s", pid, fd->d_name) >= (int)sizeof(path)) {
            complete = 0;
            continue;
        }
        struct stat target;
        if (stat(path, &target) < 0) {
            if (!gone(errno)) complete = 0;
            continue;
        }
        if (!S_ISCHR(target.st_mode)) continue;
        if (target.st_rdev == primary->st_rdev) {
            printf("HOLDER %s %s %s %s\n", secondary ? "1" : "candidate", pid, fd->d_name, name);
            (*holders)++;
        }
        if (secondary && target.st_rdev == secondary->st_rdev) printf("HOLDER 2 %s %s %s\n", pid, fd->d_name, name);
    }
    closedir(fds);
    return complete ? 0 : -1;
}

static int audit(const struct stat *primary, const struct stat *secondary, int own_fd) {
    int holders = 0;
    DIR *proc = opendir("/proc");
    if (!proc) {
        puts("AUDIT INCOMPLETE");
        return -1;
    }
    int complete = 1;
    for (;;) {
        errno = 0;
        struct dirent *item = readdir(proc);
        if (!item) {
            if (errno != 0) complete = 0;
            break;
        }
        if (is_number(item->d_name) && audit_pid(item->d_name, primary, secondary, own_fd, &holders) < 0) {
            printf("UNREADABLE %s\n", item->d_name);
            complete = 0;
        }
    }
    closedir(proc);
    puts(complete ? "AUDIT COMPLETE" : "AUDIT INCOMPLETE");
    return complete ? holders : -1;
}

#ifdef TCN_UART_AUDIT_LIBRARY
int tcn_audit_candidate(const char *path, int own_fd) {
    struct stat candidate;
    if (geteuid() != 0 || stat(path, &candidate) < 0 || !S_ISCHR(candidate.st_mode)) {
        puts("AUDIT INCOMPLETE");
        return -1;
    }
    return audit(&candidate, NULL, own_fd);
}
#else
int main(void) {
    struct stat primary, secondary;
    if (geteuid() != 0 || stat("/dev/ttymxc1", &primary) < 0 || stat("/dev/ttymxc2", &secondary) < 0 ||
        !S_ISCHR(primary.st_mode) || !S_ISCHR(secondary.st_mode)) {
        puts("AUDIT INCOMPLETE");
        return 1;
    }
    return audit(&primary, &secondary, -1) < 0;
}
#endif
