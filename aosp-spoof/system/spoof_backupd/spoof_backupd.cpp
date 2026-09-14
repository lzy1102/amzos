// Copyright (C) 2026 The Android Open Source Project
//
// spoof_backupd: AMZOS 备份/还原 root 守护进程。
// system_server 无 App 私有目录的 DAC 访问权限，本进程以 root 运行（独立 SELinux 域
// spoof_backupd），通过抽象 unix socket 提供三个原语：
//   TAR   <parentDir> <name> <outTarGz>  把 parentDir/name 打包为 tar.gz
//   UNTAR <tarGz> <parentDir> <name> <uid>  解包到 parentDir/name 并 chown 给 uid
//   PING
// 数据面由本进程完成（自带 tar 读写 + libselinux restorecon），system_server 只做编排。

#include <errno.h>
#include <fcntl.h>
#include <grp.h>
#include <inttypes.h>
#include <limits.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <sys/un.h>
#include <unistd.h>
#include <dirent.h>
#include <utime.h>
#include <zlib.h>
#include <selinux/android.h>

#include <log/log.h>

namespace {

constexpr const char* kSocketName = "spoof_backupd";
constexpr size_t kBufSize = 8192;

struct TarWriter {
    gzFile gz = nullptr;
    int error = 0;

    bool Open(const char* path) {
        gz = gzopen(path, "wb");
        return gz != nullptr;
    }

    void Close() {
        if (gz != nullptr) {
            gzclose(gz);
            gz = nullptr;
        }
    }

    bool WriteRaw(const void* data, size_t len) {
        if (len == 0) return true;
        if (gzwrite(gz, data, static_cast<unsigned>(len)) != static_cast<int>(len)) {
            error = 1;
            return false;
        }
        return true;
    }

    static void PutOctal(char* dest, size_t size, unsigned long long value) {
        snprintf(dest, size, "%0*llo", static_cast<int>(size - 1), value);
    }

    // 简化 ustar：长路径拆 prefix/name，不写 PAX 扩展。
    bool WriteHeader(const char* path, const struct stat& st, int typeflag, const char* linkname) {
        char header[512];
        memset(header, 0, sizeof(header));

        const char* name = path;
        char prefix[156];
        memset(prefix, 0, sizeof(prefix));
        size_t plen = strlen(path);
        if (plen > 100) {
            const char* slash = path;
            for (const char* p = path; *p; p++) {
                if (*p == '/' && static_cast<size_t>(p - path) <= 155 &&
                        plen - static_cast<size_t>(p - path) - 1 <= 100) {
                    slash = p;
                }
            }
            if (slash == path) {
                ALOGE("tar: path too long: %s", path);
                return false;
            }
            size_t prefixLen = static_cast<size_t>(slash - path);
            memcpy(prefix, path, prefixLen);
            name = slash + 1;
        }

        snprintf(header, 100, "%s", name);
        PutOctal(header + 100, 8, st.st_mode & 07777);
        PutOctal(header + 108, 8, st.st_uid);
        PutOctal(header + 116, 8, st.st_gid);
        PutOctal(header + 124, 12, typeflag == '0' ? static_cast<unsigned long long>(st.st_size) : 0);
        PutOctal(header + 136, 12, st.st_mtime);
        memset(header + 148, ' ', 8);
        header[156] = static_cast<char>(typeflag);
        if (linkname != nullptr) {
            snprintf(header + 157, 100, "%s", linkname);
        }
        memcpy(header + 257, "ustar", 5);
        memcpy(header + 263, "00", 2);
        memcpy(header + 345, prefix, 155);

        unsigned sum = 0;
        for (int i = 0; i < 512; i++) sum += static_cast<unsigned char>(header[i]);
        snprintf(header + 148, 7, "%06o", sum);
        header[154] = '\0';
        header[155] = ' ';

        return WriteRaw(header, sizeof(header));
    }

    bool WriteFile(const char* fullPath, const char* relPath, const struct stat& st) {
        if (!WriteHeader(relPath, st, '0', nullptr)) return false;
        int fd = open(fullPath, O_RDONLY | O_CLOEXEC);
        if (fd < 0) {
            ALOGE("tar: open %s failed: %s", fullPath, strerror(errno));
            return false;
        }
        char buf[kBufSize];
        ssize_t n;
        while ((n = read(fd, buf, sizeof(buf))) > 0) {
            if (!WriteRaw(buf, static_cast<size_t>(n))) {
                close(fd);
                return false;
            }
        }
        close(fd);
        if (n < 0) return false;
        size_t pad = (512 - (st.st_size % 512)) % 512;
        if (pad > 0) {
            char zeros[512] = {0};
            if (!WriteRaw(zeros, pad)) return false;
        }
        return true;
    }

    bool AddTree(const char* dir, const char* rel) {
        DIR* d = opendir(dir);
        if (d == nullptr) {
            ALOGE("tar: opendir %s failed: %s", dir, strerror(errno));
            return false;
        }
        struct dirent* e;
        while ((e = readdir(d)) != nullptr) {
            if (strcmp(e->d_name, ".") == 0 || strcmp(e->d_name, "..") == 0) continue;
            char full[PATH_MAX];
            char relChild[PATH_MAX];
            snprintf(full, sizeof(full), "%s/%s", dir, e->d_name);
            snprintf(relChild, sizeof(relChild), "%s/%s", rel, e->d_name);

            struct stat st;
            if (lstat(full, &st) != 0) continue;
            if (S_ISDIR(st.st_mode)) {
                if (!WriteHeader(relChild, st, '5', nullptr)) {
                    closedir(d);
                    return false;
                }
                if (!AddTree(full, relChild)) {
                    closedir(d);
                    return false;
                }
            } else if (S_ISLNK(st.st_mode)) {
                char target[PATH_MAX];
                ssize_t len = readlink(full, target, sizeof(target) - 1);
                if (len < 0) continue;
                target[len] = '\0';
                if (!WriteHeader(relChild, st, '2', target)) {
                    closedir(d);
                    return false;
                }
            } else if (S_ISREG(st.st_mode)) {
                if (!WriteFile(full, relChild, st)) {
                    closedir(d);
                    return false;
                }
            }
        }
        closedir(d);
        return true;
    }
};

bool PathHasDotDot(const char* path) {
    const char* p = path;
    while ((p = strstr(p, "..")) != nullptr) {
        bool leftOk = (p == path) || (p[-1] == '/');
        bool rightOk = (p[2] == '\0') || (p[2] == '/');
        if (leftOk && rightOk) return true;
        p += 2;
    }
    return false;
}

bool RemoveTree(const char* path) {
    struct stat st;
    if (lstat(path, &st) != 0) return errno == ENOENT;
    if (S_ISDIR(st.st_mode)) {
        DIR* d = opendir(path);
        if (d != nullptr) {
            struct dirent* e;
            while ((e = readdir(d)) != nullptr) {
                if (strcmp(e->d_name, ".") == 0 || strcmp(e->d_name, "..") == 0) continue;
                char child[PATH_MAX];
                snprintf(child, sizeof(child), "%s/%s", path, e->d_name);
                RemoveTree(child);
            }
            closedir(d);
        }
    }
    return unlink(path) == 0 || rmdir(path) == 0;
}

bool ReadTarGz(const char* tarPath, const char* parentDir, const char* name, int uid, int* count) {
    gzFile gz = gzopen(tarPath, "rb");
    if (gz == nullptr) {
        ALOGE("untar: open %s failed: %s", tarPath, strerror(errno));
        return false;
    }
    char block[512];
    bool ok = true;
    while (gzread(gz, block, sizeof(block)) == static_cast<int>(sizeof(block))) {
        if (block[0] == '\0') break;
        char entryName[256] = {0};
        char prefix[156] = {0};
        char linkName[101] = {0};
        memcpy(entryName, block, 100);
        memcpy(prefix, block + 345, 155);
        memcpy(linkName, block + 157, 100);
        char typeflag = block[156];
        unsigned long long size = strtoull(block + 124, nullptr, 8);
        unsigned long long mode = strtoull(block + 100, nullptr, 8);

        char rel[PATH_MAX];
        if (prefix[0] != '\0') {
            snprintf(rel, sizeof(rel), "%s/%s", prefix, entryName);
        } else {
            snprintf(rel, sizeof(rel), "%s", entryName);
        }
        // tar 条目自带包名前缀，直接拼到父目录即可
        char full[PATH_MAX];
        snprintf(full, sizeof(full), "%s/%s", parentDir, rel);
        if (PathHasDotDot(full)) {
            ALOGE("untar: unsafe path %s", full);
            ok = false;
            break;
        }

        if (typeflag == '5') {
            mkdir(full, 0755);
        } else if (typeflag == '2') {
            RemoveTree(full);
            if (symlink(linkName, full) != 0) {
                ALOGW("untar: symlink %s failed: %s", full, strerror(errno));
            }
        } else if (typeflag == '0' || typeflag == '\0') {
            size_t dirLen = strlen(full);
            for (size_t i = dirLen; i > 0; i--) {
                if (full[i] == '/') {
                    char dir[PATH_MAX];
                    memcpy(dir, full, i);
                    dir[i] = '\0';
                    mkdir(dir, 0755);
                    break;
                }
            }
            int fd = open(full, O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC,
                    static_cast<mode_t>(mode ? mode : 0644));
            if (fd < 0) {
                ALOGW("untar: create %s failed: %s", full, strerror(errno));
                ok = false;
            } else {
                unsigned long long remaining = size;
                char buf[kBufSize];
                while (remaining > 0) {
                    size_t want = remaining > sizeof(buf) ? sizeof(buf) : remaining;
                    int n = gzread(gz, buf, static_cast<unsigned>(want));
                    if (n <= 0) {
                        ok = false;
                        break;
                    }
                    if (write(fd, buf, static_cast<size_t>(n)) != n) {
                        ok = false;
                        break;
                    }
                    remaining -= static_cast<unsigned long long>(n);
                }
                close(fd);
                if (uid >= 0) {
                    chown(full, uid, uid);
                }
                chmod(full, static_cast<mode_t>(mode & 07777));
            }
            size_t pad = static_cast<size_t>((512 - (size % 512)) % 512);
            if (pad > 0) {
                char skip[512];
                gzread(gz, skip, static_cast<unsigned>(pad));
            }
            (*count)++;
            continue;
        } else {
            // 跳过未知类型（PAX/长名扩展等）的数据体
            size_t pad = static_cast<size_t>(size + ((512 - (size % 512)) % 512));
            char skip[kBufSize];
            while (pad > 0) {
                size_t want = pad > sizeof(skip) ? sizeof(skip) : pad;
                int n = gzread(gz, skip, static_cast<unsigned>(want));
                if (n <= 0) break;
                pad -= static_cast<size_t>(n);
            }
            continue;
        }

        if (uid >= 0) {
            chown(full, uid, uid);
        }
        chmod(full, static_cast<mode_t>(mode & 07777));
        (*count)++;
        size_t pad = static_cast<size_t>((512 - (size % 512)) % 512);
        if (typeflag != '5' && typeflag != '2' && size == 0) {
            // 无数据体
        } else if (typeflag != '5' && typeflag != '2') {
            char skip[512];
            gzread(gz, skip, static_cast<unsigned>(pad));
        }
    }
    gzclose(gz);

    char root[PATH_MAX];
    snprintf(root, sizeof(root), "%s/%s", parentDir, name);
    if (uid >= 0) {
        chown(root, uid, uid);
    }
    return ok;
}

void ReplyLine(int fd, const char* fmt, ...) {
    char buf[512];
    va_list ap;
    va_start(ap, fmt);
    vsnprintf(buf, sizeof(buf), fmt, ap);
    va_end(ap);
    size_t len = strlen(buf);
    buf[len] = '\n';
    write(fd, buf, len + 1);
}

void HandleCommand(int fd, char* line) {
    char* save = nullptr;
    char* cmd = strtok_r(line, " \t", &save);
    if (cmd == nullptr) {
        ReplyLine(fd, "ERR empty");
        return;
    }
    if (strcmp(cmd, "PING") == 0) {
        ReplyLine(fd, "OK");
        return;
    }
    if (strcmp(cmd, "TAR") == 0) {
        char* parent = strtok_r(nullptr, " \t", &save);
        char* name = strtok_r(nullptr, " \t", &save);
        char* out = strtok_r(nullptr, " \t", &save);
        if (parent == nullptr || name == nullptr || out == nullptr) {
            ReplyLine(fd, "ERR args");
            return;
        }
        if (PathHasDotDot(parent) || strchr(name, '/') != nullptr || PathHasDotDot(out)) {
            ReplyLine(fd, "ERR unsafe");
            return;
        }
        char src[PATH_MAX];
        snprintf(src, sizeof(src), "%s/%s", parent, name);
        struct stat st;
        if (lstat(src, &st) != 0) {
            ReplyLine(fd, "ERR noent");
            return;
        }
        TarWriter w;
        if (!w.Open(out)) {
            ReplyLine(fd, "ERR open");
            return;
        }
        bool ok = w.WriteHeader(name, st, '5', nullptr) && w.AddTree(src, name);
        w.WriteRaw("", 0);
        char zeros[1024] = {0};
        w.WriteRaw(zeros, sizeof(zeros));
        w.Close();
        if (!ok) {
            ReplyLine(fd, "ERR tar");
            return;
        }
        chmod(out, 0644);
        struct stat ost;
        stat(out, &ost);
        ReplyLine(fd, "OK %lld", static_cast<long long>(ost.st_size));
        return;
    }
    if (strcmp(cmd, "UNTAR") == 0) {
        char* tar = strtok_r(nullptr, " \t", &save);
        char* parent = strtok_r(nullptr, " \t", &save);
        char* name = strtok_r(nullptr, " \t", &save);
        char* uidStr = strtok_r(nullptr, " \t", &save);
        if (tar == nullptr || parent == nullptr || name == nullptr || uidStr == nullptr) {
            ReplyLine(fd, "ERR args");
            return;
        }
        if (PathHasDotDot(tar) || PathHasDotDot(parent) || strchr(name, '/') != nullptr) {
            ReplyLine(fd, "ERR unsafe");
            return;
        }
        int uid = atoi(uidStr);
        char dest[PATH_MAX];
        snprintf(dest, sizeof(dest), "%s/%s", parent, name);
        // 保留目标目录本身（由 installd 创建、SELinux 标签正确），仅清空其中内容；
        // 解包产生的新文件继承父目录标签，无需 restorecon。
        DIR* d = opendir(dest);
        if (d != nullptr) {
            struct dirent* e;
            while ((e = readdir(d)) != nullptr) {
                if (strcmp(e->d_name, ".") == 0 || strcmp(e->d_name, "..") == 0) continue;
                char child[PATH_MAX];
                snprintf(child, sizeof(child), "%s/%s", dest, e->d_name);
                RemoveTree(child);
            }
            closedir(d);
        } else {
            mkdir(parent, 0755);
            mkdir(dest, 0755);
        }
        int count = 0;
        if (!ReadTarGz(tar, parent, name, uid, &count)) {
            ReplyLine(fd, "ERR untar");
            return;
        }
        ReplyLine(fd, "OK %d", count);
        return;
    }
    ReplyLine(fd, "ERR unknown");
}

}  // namespace

int main(int argc, char** argv) {
    (void)argc;
    (void)argv;

    int fd = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0);
    if (fd < 0) {
        ALOGE("spoof_backupd: socket failed: %s", strerror(errno));
        return 1;
    }
    struct sockaddr_un addr;
    memset(&addr, 0, sizeof(addr));
    addr.sun_family = AF_UNIX;
    addr.sun_path[0] = '\0';
    snprintf(addr.sun_path + 1, sizeof(addr.sun_path) - 1, "%s", kSocketName);
    socklen_t addrLen = static_cast<socklen_t>(
            offsetof(struct sockaddr_un, sun_path) + 1 + strlen(kSocketName));
    if (bind(fd, reinterpret_cast<struct sockaddr*>(&addr), addrLen) != 0) {
        ALOGE("spoof_backupd: bind failed: %s", strerror(errno));
        close(fd);
        return 1;
    }
    if (listen(fd, 8) != 0) {
        ALOGE("spoof_backupd: listen failed: %s", strerror(errno));
        close(fd);
        return 1;
    }
    ALOGI("spoof_backupd: listening");

    while (true) {
        int client = accept4(fd, nullptr, nullptr, SOCK_CLOEXEC);
        if (client < 0) {
            if (errno == EINTR) continue;
            ALOGE("spoof_backupd: accept failed: %s", strerror(errno));
            break;
        }
        char buf[4096];
        size_t used = 0;
        bool closed = false;
        while (!closed) {
            ssize_t n = read(client, buf + used, sizeof(buf) - used - 1);
            if (n <= 0) break;
            used += static_cast<size_t>(n);
            buf[used] = '\0';
            char* start = buf;
            char* nl;
            while ((nl = strchr(start, '\n')) != nullptr) {
                *nl = '\0';
                HandleCommand(client, start);
                start = nl + 1;
            }
            used = strlen(start);
            memmove(buf, start, used + 1);
        }
        close(client);
    }
    close(fd);
    return 0;
}
