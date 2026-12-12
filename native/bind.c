// Runs once per operation. No resident privileged service, shell, or global mounts.
#define _GNU_SOURCE
#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <limits.h>
#include <sched.h>
#include <stdbool.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mount.h>
#ifdef __ANDROID__
#include <linux/mount.h>
#endif
#include <sys/stat.h>
#include <sys/syscall.h>
#include <unistd.h>

#define DIR_FLAGS (O_DIRECTORY | O_NOFOLLOW | O_CLOEXEC | O_RDONLY)
#define USER_RANGE 100000U
static int rollback_fd = -1;

static int detach(int fd) {
    char path[64];
    snprintf(path, sizeof(path), "/proc/self/fd/%d", fd);
    return umount2(path, MNT_DETACH);
}

_Noreturn static void fail(const char *message, int code) {
    fprintf(stderr, "%s%s%s\n", message, code ? " · " : "", code ? strerror(code) : "");
    if (rollback_fd >= 0 && detach(rollback_fd) < 0)
        fprintf(stderr, "无法撤销，需关闭目标应用的所有进程\n");
    exit(1);
}

static bool valid_name(const char *s, bool package) {
    size_t n = strlen(s);
    if (!n || n > (package ? 200u : 48u)) return false;
    bool start = true, dotted = false;
    for (; *s; ++s) {
        bool letter = (*s >= 'a' && *s <= 'z') || (*s >= 'A' && *s <= 'Z');
        bool digit = *s >= '0' && *s <= '9';
        if (start && !letter && !(digit && !package)) return false;
        if (package && *s == '.') dotted = start = true;
        else if (letter || digit || *s == '_' || (!package && *s == '-')) start = false;
        else return false;
    }
    return !start && (!package || dotted);
}

// Decode only after the argument has crossed the shell boundary.
static int nibble(char c) {
    if (c >= '0' && c <= '9') return c - '0';
    if (c >= 'a' && c <= 'f') return c - 'a' + 10;
    fail("无效的目录编码", 0);
}

static void decode(const char *hex, char out[513]) {
    size_t len = strlen(hex);
    if (len == 0 || len > 1024 || (len & 1)) fail("无效的目录长度", 0);
    int depth = 1, count = 0;
    for (size_t i = 0; i < len; i += 2) {
        int c = nibble(hex[i]) * 16 + nibble(hex[i + 1]);
        if (c < 32 || c == 127 || c == '\\' || (!count && (c == '.' || c == '/')))
            fail("目录名无效", 0);
        if (c == '/') {
            if (++depth > 8) fail("目录过深", 0);
            count = 0;
        } else if (++count > 180) fail("目录名过长", 0);
        out[i / 2] = (char)c;
    }
    if (!count) fail("目录名不能为空", 0);
    out[len / 2] = 0;
}

static bool uid_matches(int proc, unsigned uid) {
    int fd = openat(proc, "status", O_RDONLY | O_CLOEXEC);
    if (fd < 0) return false;
    char buf[1024];
    ssize_t length = read(fd, buf, sizeof(buf) - 1);
    close(fd);
    if (length < 1) return false;
    buf[length] = 0;
    char *row = strstr(buf, "\nUid:");
    unsigned r, e, s, f;
    return row && sscanf(row, "\nUid: %u %u %u %u", &r, &e, &s, &f) == 4
        && r == uid && e == uid && s == uid && f == uid;
}

static bool main_process(int proc, unsigned uid, const char *package) {
    if (!uid_matches(proc, uid)) return false;
    int fd = openat(proc, "cmdline", O_RDONLY | O_CLOEXEC);
    if (fd < 0) return false;
    char buf[202];
    ssize_t n = read(fd, buf, sizeof(buf));
    close(fd);
    return n > (ssize_t)strlen(package) && !memcmp(buf, package, strlen(package) + 1);
}

static bool same_ns(int ns, int proc) {
    struct stat a, b;
    if (fstat(ns, &a) < 0 || fstatat(proc, "ns/mnt", &b, 0) < 0) {
        if (errno == ENOENT || errno == ESRCH) return false;
        fail("无法核验进程挂载空间", errno);
    }
    return a.st_ino == b.st_ino && a.st_dev == b.st_dev;
}

static int find_target(unsigned uid, const char *package) {
    DIR *tasks = opendir("/proc");
    if (!tasks) fail("无法读取运行进程", errno);
    int target = -1;
    struct dirent *entry;
    while ((entry = readdir(tasks))) {
        if (!*entry->d_name || entry->d_name[strspn(entry->d_name, "0123456789")]) continue;
        int proc = openat(dirfd(tasks), entry->d_name, DIR_FLAGS);
        if (proc < 0) continue;
        if (main_process(proc, uid, package)) {
            if (target >= 0) fail("找到多个主进程，暂缓操作", 0);
            target = proc;
        } else close(proc);
    }
    closedir(tasks);
    return target;
}

static unsigned long long enter_target(int proc, unsigned uid, const char *package) {
    int ns = openat(proc, "ns/mnt", O_RDONLY | O_CLOEXEC);
    if (ns < 0) fail("无法打开应用挂载空间", errno);
    struct stat info;
    if (fstat(ns, &info) < 0) fail("无法读取挂载空间编号", errno);
    // Do not join init, the calling shell, or a namespace used by another UID.
    DIR *tasks = opendir("/proc");
    if (!tasks) fail("无法核验挂载空间归属", errno);
    struct dirent *e;
    while ((e = readdir(tasks))) {
        if (!*e->d_name || e->d_name[strspn(e->d_name, "0123456789")]) continue;
        int p = openat(dirfd(tasks), e->d_name, DIR_FLAGS);
        if (p < 0) {
            if (errno == ESRCH || errno == ENOENT) continue;
            fail("无法核验挂载空间归属", errno);
        }
        if (same_ns(ns, p) && !uid_matches(p, uid)) fail("拒绝操作共享的挂载空间", 0);
        close(p);
    }
    closedir(tasks);
    if (!main_process(proc, uid, package) || !same_ns(ns, proc))
        fail("主进程已变更", 0);
    if (setns(ns, CLONE_NEWNS) < 0) fail("系统拒绝进入目标应用的挂载空间", errno);
    close(ns);
    return (unsigned long long)info.st_ino;
}

static unsigned mount_id(int fd) {
    char path[64], row[512];
    snprintf(path, sizeof(path), "/proc/self/fdinfo/%d", fd);
    FILE *info = fopen(path, "re");
    if (!info) fail("无法核验目录挂载编号", errno);
    unsigned id = 0;
    while (fgets(row, sizeof(row), info)) {
        if (sscanf(row, "mnt_id: %u", &id) == 1) break;
    }
    fclose(info);
    if (!id) fail("缺少目录挂载编号", 0);
    return id;
}

static bool has_option(const char *options, const char *name) {
    size_t len = strlen(name);
    for (const char *p = options; p; ) {
        if (!strncmp(p, name, len) && (p[len] == ',' || p[len] == 0)) return true;
        p = strchr(p, ',');
        if (p) ++p;
    }
    return false;
}

// match==NULL checks only that mounting below this parent cannot propagate out.
static bool mount_info(unsigned wanted, const char *match, bool writable) {
    FILE *f = fopen("/proc/self/mountinfo", "re");
    if (!f) fail("无法核验挂载表", errno);
    char *line = NULL;
    size_t size = 0;
    bool found = false;
    while (getline(&line, &size, f) >= 0) {
        unsigned id;
        char target[512], flags[512];
        if (sscanf(line, "%u %*s %*s %*s %511s %511s", &id, target, flags) != 3
                || id != wanted) continue;
        if (strstr(line, " shared:")) fail("拒绝向共享挂载点传播变更", 0);
        found = !match || (!strcmp(target, match) && has_option(flags, writable ? "rw" : "ro")
                && has_option(flags, "nosuid") && has_option(flags, "noexec")
                && has_option(flags, "nodev"));
        break;
    }
    free(line);
    fclose(f);
    return found;
}

static void require_path(int fd, const char *expected) {
    char path[64], actual[PATH_MAX];
    snprintf(path, sizeof(path), "/proc/self/fd/%d", fd);
    ssize_t n = readlink(path, actual, sizeof(actual) - 1);
    if (n < 0) fail("无法读取目录实际路径", errno);
    actual[n] = 0;
    if (strcmp(actual, expected)) fail("目录路径已变更", 0);
}

static int child(int parent, const char *name, bool create) {
    if (create && mkdirat(parent, name, 0755) < 0 && errno != EEXIST)
        fail("无法创建挂载目录", errno);
    int fd = openat(parent, name, DIR_FLAGS);
    if (fd < 0) fail("目录不可用，请核对源目录与应用的外部 files 目录", errno);
    return fd;
}

static void require_empty(int fd) {
    DIR *dir = fdopendir(dup(fd));
    if (!dir) fail("无法检查挂载目录", errno);
    struct dirent *e;
    errno = 0;
    while ((e = readdir(dir))) {
        if (strcmp(e->d_name, ".") && strcmp(e->d_name, ".."))
            fail("挂载目录非空，已取消", 0);
    }
    if (errno) fail("无法检查挂载目录", errno);
    closedir(dir);
}

static int detached_tree(int source, bool writable) {
    // Apply restrictions before publishing the mount. Never expose an
    // intermediate writable path for a read-only request.
    int tree = syscall(SYS_open_tree, source, "", OPEN_TREE_CLONE | OPEN_TREE_CLOEXEC | AT_EMPTY_PATH);
    if (tree < 0) fail("系统不支持或拒绝 open_tree", errno);
    struct mount_attr attr = {
        .attr_set = MOUNT_ATTR_NOSUID | MOUNT_ATTR_NODEV | MOUNT_ATTR_NOEXEC
                  | (writable ? 0 : MOUNT_ATTR_RDONLY),
        .propagation = MS_PRIVATE
    };
    if (syscall(SYS_mount_setattr, tree, "", AT_EMPTY_PATH, &attr, sizeof(attr)) < 0)
        fail("系统不支持或拒绝 mount_setattr", errno);
    return tree;
}

int main(int argc, char **argv) {
    if (getuid() != 0 || geteuid() != 0) fail("需要 root 授权", 0);
    if (argc != 6) fail("缺少挂载参数", 0);
    const char *action = argv[1], *package = argv[3], *name = argv[4], *arg = argv[5];
    bool remove = !strcmp(action, "unmount"), query = !strcmp(action, "status");
    bool create = !remove && !query, writable = !strcmp(action, "rw");
    char *end = NULL;
    unsigned long raw = strtoul(argv[2], &end, 10);
    if ((create && !writable && strcmp(action, "ro")) || *end || raw > INT_MAX
            || raw < USER_RANGE || raw % USER_RANGE < 10000 || raw % USER_RANGE >= 20000
            || !valid_name(package, true) || !valid_name(name, false))
        fail("无效的应用或挂载参数", 0);

    unsigned uid = (unsigned)raw;
    int proc = find_target(uid, package);
    if (proc < 0) {
        if (create) fail("请先打开目标应用的主进程", 0);
        puts("gone");
        return 0;
    }
    unsigned long long ns = enter_target(proc, uid, package);
    char user[16], target[512], token[64], rel[513], src_path[600];
    snprintf(user, sizeof(user), "%u", uid / USER_RANGE);
    snprintf(target, sizeof(target), "/storage/emulated/%s/Android/data/%s/files/Cage/%s",
             user, package, name);

    unsigned expected_id = 0;
    if (!create) {
        unsigned long long expected_ns;
        char mode[3], trailing;
        if (sscanf(arg, "%llu:%u:%2s%c", &expected_ns, &expected_id, mode, &trailing) != 3
                || (strcmp(mode, "ro") && strcmp(mode, "rw")))
            fail("无效挂载记录", 0);
        if (ns != expected_ns) { puts("gone"); return 0; }
        writable = !strcmp(mode, "rw");
    }
    int root = open("/", DIR_FLAGS);
    if (root < 0) fail("无法打开应用根目录", errno);
    int base = child(child(child(root, "storage", false), "emulated", false), user, false);
    int files = child(child(child(child(base, "Android", false), "data", false),
                            package, false), "files", false);
    int parent = child(files, "Cage", create);
    unsigned mid = mount_id(parent);
    if (mount_id(files) != mid || !mount_info(mid, NULL, false))
        fail("挂载目录不属于应用 files 目录", 0);
    int dest = child(parent, name, create);
    require_path(dest, target);
    if (create) {
        if (mount_id(dest) != mid) fail("目标已挂载", 0);
        decode(arg, rel);
        snprintf(src_path, sizeof(src_path), "/storage/emulated/%s/Download/%s", user, rel);
        int src = child(base, "Download", false);
        char *cursor = rel, *part;
        while ((part = strsep(&cursor, "/"))) src = child(src, part, false);
        if (mount_id(src) != mount_id(base)) fail("源目录跨越了工作资料存储挂载点", 0);
        require_path(src, src_path);
        int tree = detached_tree(src, writable);
        require_empty(dest);
        require_path(src, src_path);
        require_path(dest, target);
        if (syscall(SYS_move_mount, tree, "", dest, "",
                    MOVE_MOUNT_F_EMPTY_PATH | MOVE_MOUNT_T_EMPTY_PATH) < 0)
            fail("系统拒绝挂载", errno);
        rollback_fd = tree;
        expected_id = mount_id(tree);
        dest = child(parent, name, false);
        struct stat a, b;
        if (fstat(src, &a) < 0 || fstat(dest, &b) < 0 || a.st_ino != b.st_ino || a.st_dev != b.st_dev)
            fail("挂载后的目录与源目录不匹配", 0);
    }
    if (!main_process(proc, uid, package)) fail("主进程已退出", 0);
    if (mount_id(dest) != expected_id || !mount_info(expected_id, target, writable))
        fail("挂载编号、路径或权限不匹配", 0);
    if (remove) {
        if (detach(dest) < 0) fail("卸载失败", errno);
        if (mount_info(expected_id, NULL, false)) fail("挂载仍然存在", 0);
        puts("detached");
    } else {
        snprintf(token, sizeof(token), "%llu:%u:%s", ns, expected_id, writable ? "rw" : "ro");
        puts(token);
    }
    return 0;
}
