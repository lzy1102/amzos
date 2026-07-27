// Copyright (C) 2026 The Android Open Source Project
//
// 反 Hook 检测拦截（Native 层）。
// 过滤 /proc/self/maps 中包含 zygisk/riru/xposed/magisk 等关键字的行，
// 让 Adjust/Singular/Kochava 等归因 SDK 的 native 检测失效。
//
// 拦截方式：
//   Hook libc 的 open() / fopen() / read()：
//   - 当打开 /proc/self/maps 或 /proc/<pid>/maps 时，重定向到过滤后的临时文件
//   - 临时文件去除了包含敏感关键字的行
//
// 与 anti_hook_hider.cpp 配套的是 Java 层 AntiHookHider.java（处理 Java 层检测）。
//
// 目标 AOSP 路径: frameworks/base/services/core/jni/anti_hook_hider.cpp
// 编译：编入 libservices_core_jni.so（与其他 spoof JNI 一起）

#define LOG_TAG "AntiHookHider"

#include <jni.h>
#include <cutils/log.h>
#include <dlfcn.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <fcntl.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <pthread.h>

// hook 函数指针类型
typedef int (*open_fn)(const char*, int, ...);
typedef FILE* (*fopen_fn)(const char*, const char*);
typedef ssize_t (*read_fn)(int, void*, size_t);

// 原函数指针（dlsym 拿到）
static open_fn  real_open  = nullptr;
static fopen_fn real_fopen = nullptr;
static read_fn  real_read  = nullptr;

// 过滤后的临时文件 fd 映射（原始 fd → 过滤后 fd）
static pthread_mutex_t g_map_mutex = PTHREAD_MUTEX_INITIALIZER;
static const int MAX_FAKE_FDS = 32;
static int g_fake_fds[MAX_FAKE_FDS];
static int g_fake_fd_count = 0;

// 控制 flag（从 persist.spoof.anti_hook_enabled 读取）
static volatile bool g_enabled = false;

// 需要过滤的关键字（出现在 maps 一行中即隐藏该行）
static const char* HIDE_KEYWORDS[] = {
    "zygisk",
    "riru",
    "xposed",
    "magisk",
    "lspd",
    "lsposed",
    "edxposed",
    "substrate",
    "saurik",
    "/data/adb/",
    nullptr,
};

static bool should_hide_line(const char* line, size_t len) {
    for (int i = 0; HIDE_KEYWORDS[i] != nullptr; i++) {
        if (memmem(line, len, HIDE_KEYWORDS[i], strlen(HIDE_KEYWORDS[i])) != nullptr) {
            return true;
        }
    }
    return false;
}

// 读取 property 并刷新 g_enabled
static void refresh_enabled() {
    char buf[8] = {0};
    __system_property_get("persist.spoof.anti_hook_enabled", buf);
    g_enabled = (buf[0] == '1');
}

static bool is_maps_path(const char* path) {
    if (path == nullptr) return false;
    if (strcmp(path, "/proc/self/maps") == 0) return true;
    if (strncmp(path, "/proc/", 6) == 0) {
        const char* rest = path + 6;
        // /proc/<pid>/maps
        while (*rest >= '0' && *rest <= '9') rest++;
        if (strcmp(rest, "/maps") == 0) return true;
    }
    return false;
}

// 生成过滤后的临时文件
// 调用者负责 close 和 unlink
static int build_filtered_maps(const char* path) {
    FILE* orig = real_fopen ? real_fopen(path, "r") : fopen(path, "r");
    if (orig == nullptr) return -1;

    char tmp[] = "/data/local/tmp/.spoof_maps_XXXXXX";
    int tmp_fd = mkstemp(tmp);
    if (tmp_fd < 0) {
        fclose(orig);
        return -1;
    }
    // unlink 立即删除文件，关闭 fd 后自动释放
    unlink(tmp);

    char* line = nullptr;
    size_t cap = 0;
    ssize_t len;
    int kept = 0, hidden = 0;
    while ((len = getline(&line, &cap, orig)) > 0) {
        if (!should_hide_line(line, len)) {
            write(tmp_fd, line, len);
            kept++;
        } else {
            hidden++;
        }
    }
    free(line);
    fclose(orig);
    lseek(tmp_fd, 0, SEEK_SET);

    ALOGI("filtered %s: kept=%d hidden=%d", path, kept, hidden);
    return tmp_fd;
}

// ============ Hook open ============
extern "C" int open(const char* path, int flags, ...) {
    if (!real_open) real_open = (open_fn)dlsym(RTLD_NEXT, "open");

    refresh_enabled();
    if (g_enabled && is_maps_path(path) && (flags & O_ACCMODE) == O_RDONLY) {
        int fake_fd = build_filtered_maps(path);
        if (fake_fd >= 0) {
            pthread_mutex_lock(&g_map_mutex);
            if (g_fake_fd_count < MAX_FAKE_FDS) {
                g_fake_fds[g_fake_fd_count++] = fake_fd;
            }
            pthread_mutex_unlock(&g_map_mutex);
            return fake_fd;
        }
    }
    return real_open(path, flags);
}

// ============ Hook fopen ============
extern "C" FILE* fopen(const char* path, const char* mode) {
    if (!real_fopen) real_fopen = (fopen_fn)dlsym(RTLD_NEXT, "fopen");

    refresh_enabled();
    if (g_enabled && is_maps_path(path) && strcmp(mode, "r") == 0) {
        int fake_fd = build_filtered_maps(path);
        if (fake_fd >= 0) {
            FILE* f = fdopen(fake_fd, "r");
            if (f) {
                pthread_mutex_lock(&g_map_mutex);
                if (g_fake_fd_count < MAX_FAKE_FDS) {
                    g_fake_fds[g_fake_fd_count++] = fake_fd;
                }
                pthread_mutex_unlock(&g_map_mutex);
                return f;
            }
            close(fake_fd);
        }
    }
    return real_fopen(path, mode);
}

// ============ JNI 入口 ============

static const char* kClassPath = "com/android/server/spoof/AntiHookHiderNative";

static void native_init(JNIEnv*, jclass) {
    refresh_enabled();
    ALOGI("init, enabled=%d", g_enabled ? 1 : 0);
}

static void native_refresh_state(JNIEnv*, jclass) {
    refresh_enabled();
    ALOGI("refresh state, enabled=%d", g_enabled ? 1 : 0);
}

static const JNINativeMethod kMethods[] = {
    {"nativeInit",        "()V", (void*)native_init},
    {"nativeRefreshState","()V", (void*)native_refresh_state},
};

__attribute__((visibility("default")))
JNIEXPORT jint JNI_OnLoad(JavaVM* vm, void*) {
    JNIEnv* env = nullptr;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) {
        return JNI_ERR;
    }
    jclass clazz = env->FindClass(kClassPath);
    if (clazz == nullptr) {
        ALOGE("class not found: %s", kClassPath);
        return JNI_ERR;
    }
    if (env->RegisterNatives(clazz, kMethods, sizeof(kMethods) / sizeof(kMethods[0])) < 0) {
        ALOGE("RegisterNatives failed");
        return JNI_ERR;
    }
    refresh_enabled();
    ALOGI("JNI_OnLoad ok, enabled=%d", g_enabled ? 1 : 0);
    return JNI_VERSION_1_6;
}
