#define _GNU_SOURCE
#include <errno.h>
#include <linux/filter.h>
#include <sys/resource.h>
#include <sys/socket.h>
#include <netinet/in.h>
#include <string.h>
#include <sched.h>
#include <unistd.h>

static int limited(int resource, rlim_t maximum) {
    struct rlimit value;
    return getrlimit(resource, &value) == 0 && value.rlim_cur <= maximum;
}

int main(int argc, char **argv) {
    if (!limited(RLIMIT_CPU, 25) || !limited(RLIMIT_AS, 2UL * 1024 * 1024 * 1024)
        || !limited(RLIMIT_FSIZE, 64UL * 1024 * 1024) || !limited(RLIMIT_NOFILE, 128)) return 3;
    if (argc > 1 && strcmp(argv[1], "isolated") == 0) {
        int internet = socket(AF_INET, SOCK_STREAM, 0);
        struct sockaddr_in destination = {.sin_family = AF_INET, .sin_port = htons(443), .sin_addr = {.s_addr = htonl(0xc6336401)}};
        if (internet < 0) return 4;
        if (connect(internet, (struct sockaddr *)&destination, sizeof(destination)) == 0
            || (errno != ENETUNREACH && errno != EHOSTUNREACH)) return 5;
        close(internet);
        int pair[2];
        if (socketpair(AF_UNIX, SOCK_STREAM, 0, pair)) return 6;
        char byte = 0;
        if (write(pair[0], "x", 1) != 1 || read(pair[1], &byte, 1) != 1 || byte != 'x') return 7;
        close(pair[0]); close(pair[1]);
        errno = 0;
        if (unshare(CLONE_NEWNET) == 0 || errno != EPERM) return 8;
        return 0;
    }
    errno = 0;
    int fd = socket(AF_INET, SOCK_STREAM, 0);
    if (fd >= 0) {
        close(fd);
        return 1;
    }
    if (errno != EPERM) return 2;
    return 0;
}
