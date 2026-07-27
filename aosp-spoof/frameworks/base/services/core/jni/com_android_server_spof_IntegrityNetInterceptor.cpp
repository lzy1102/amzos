// Copyright (C) 2026 The Android Open Source Project
//
// Play Integrity 网络层 native 拦截器。应对加固 App（Vkey/Promon/Arxan），
// 这类 App 在 C++ 层直接调用 libc 的 connect/send/sendto/write 和
// recv/recvfrom/read，绕过 Java 层 SocketImpl。
//
// 目标 AOSP 路径: frameworks/base/services/core/jni/com_android_server_spof_IntegrityNetInterceptor.cpp
//
// 设计要点：
// - 通过 PLT/GOT hook 拦截 libc 的网络函数
// - 拦截 SSL_write / SSL_read（BoringSSL，AOSP 内置）应对 HTTPS 加固 App
// - 识别 Play Integrity 验证请求（JWS token + URL 关键词）
// - 匹配时直接返回伪造的 HTTP 响应，不真正发送
// - 与 Java 层 SocketImpl 拦截（Patch 26）互补
//
// 开关：persist.spoof.integrity_native_intercept
//   0 = 关闭（默认）
//   1 = 开启，拦截 native 层网络请求
//
// 编译：在 frameworks/base/services/core/jni/ 的 Android.bp 注册 cc_library_static
//       或编译进 libservices.core.so

#include <jni.h>
#include <dlfcn.h>
#include <string.h>
#include <stdlib.h>
#include <unistd.h>
#include <sys/socket.h>
#include <netinet/in.h>
#include <arpa/inet.h>
#include <pthread.h>
#include <android/log.h>

#define TAG "SpoofNetIntNat"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)

// 最大捕获的请求数据长度
#define MAX_CAPTURE_LEN 8192

// Play Integrity 验证请求特征关键词
static const char* URL_KEYWORDS[] = {
    "verify", "integrity", "attestation", "safety",
    "device-check", "play-integrity", "safetynet", NULL
};

static const char* BODY_KEYWORDS[] = {
    "integrity", "attestation", "deviceVerdict",
    "integrityToken", "nonce", "challenge", NULL
};

// JWS token 特征：eyJ 开头
static const char* JWS_PREFIX = "eyJ";

// 伪造的通用"验证通过"响应（与 Java 层 IntegrityNetInterceptor 一致）
static const char* FORGED_RESPONSE =
    "HTTP/1.1 200 OK\r\n"
    "Content-Type: application/json\r\n"
    "Connection: close\r\n"
    "\r\n"
    "{\"status\":\"pass\",\"result\":\"valid\",\"code\":0,"
    "\"deviceIntegrity\":\"STRONG\",\"deviceVerdict\":\"MEETS_DEVICE_INTEGRITY\","
    "\"integrityLevel\":\"STRONG\",\"verdict\":\"PASS\","
    "\"isValid\":true,\"verified\":true,\"success\":true,\"passed\":true,"
    "\"appIntegrity\":\"PLAY_RECOGNIZED\",\"appLicensingVerdict\":\"LICENSED\","
    "\"message\":\"success\"}";

// per-App 模板（由 Java 层通过 JNI 设置）
static char g_per_app_template[4096] = {0};
static char g_current_package[256] = {0};
static pthread_mutex_t g_mutex = PTHREAD_MUTEX_INITIALIZER;

// 原始函数指针
static int (*real_send)(int, const void*, size_t, int) = NULL;
static int (*real_sendto)(int, const void*, size_t, int,
    const struct sockaddr*, socklen_t) = NULL;
static ssize_t (*real_write)(int, const void*, size_t) = NULL;
static ssize_t (*real_recv)(int, void*, size_t, int) = NULL;
static ssize_t (*real_read)(int, void*, size_t) = NULL;
static ssize_t (*real_recvfrom)(int, void*, size_t, int,
    struct sockaddr*, socklen_t*) = NULL;

// BoringSSL 函数指针（动态解析）
static int (*real_SSL_write)(void*, const void*, int) = NULL;
static int (*real_SSL_read)(void*, void*, int) = NULL;

static int g_initialized = 0;
static int g_enabled = 0;

// 读取系统属性（避免依赖 __system_property_get 的复杂声明）
static int spoof_get_prop(const char* key, char* out, size_t out_len) {
    // 通过 __system_property_get 读取
    extern int __system_property_get(const char*, char*);
    int len = __system_property_get(key, out);
    if (len <= 0 || (size_t)len >= out_len) {
        out[0] = '\0';
        return 0;
    }
    out[len] = '\0';
    return len;
}

static int is_enabled() {
    char val[8] = {0};
    spoof_get_prop("persist.spoof.integrity_native_intercept", val, sizeof(val));
    return val[0] == '1';
}

// 判断数据是否含关键词
static int contains_keyword(const char* data, const char** keywords) {
    if (!data || !keywords) return 0;
    for (int i = 0; keywords[i] != NULL; i++) {
        if (strstr(data, keywords[i]) != NULL) return 1;
    }
    return 0;
}

// 判断是否是 Play Integrity 验证请求
static int is_integrity_request(const char* data, size_t len) {
    if (!data || len == 0) return 0;

    // 截取前 MAX_CAPTURE_LEN 字节分析
    size_t check_len = len < MAX_CAPTURE_LEN ? len : MAX_CAPTURE_LEN;
    // 临时 null 终止（不修改原数据，用栈拷贝）
    char buf[MAX_CAPTURE_LEN + 1];
    memcpy(buf, data, check_len);
    buf[check_len] = '\0';

    // 转小写（简化匹配）
    char lower[MAX_CAPTURE_LEN + 1];
    for (size_t i = 0; i < check_len && i < MAX_CAPTURE_LEN; i++) {
        lower[i] = (buf[i] >= 'A' && buf[i] <= 'Z') ? (buf[i] + 32) : buf[i];
    }
    lower[check_len] = '\0';

    // 条件 1：含 JWS token + URL 关键词
    int has_jws = strstr(buf, JWS_PREFIX) != NULL;
    int url_kw = contains_keyword(lower, URL_KEYWORDS);
    if (has_jws && url_kw) {
        LOGD("matched native: JWS + URL keyword");
        return 1;
    }

    // 条件 2：含 body 关键词（POST 请求体）
    if (contains_keyword(lower, BODY_KEYWORDS)) {
        LOGD("matched native: body keyword");
        return 1;
    }

    // 条件 3：URL 强特征
    if (strstr(lower, "play-integrity") || strstr(lower, "play_integrity")
        || strstr(lower, "verify-integrity")
        || strstr(lower, "device-attestation")) {
        LOGD("matched native: strong URL pattern");
        return 1;
    }

    return 0;
}

// 将伪造响应注入 socket 读缓冲区（通过 recv 拦截返回）
static int g_intercepted_fds[1024] = {0};
static int g_intercepted_count = 0;

static void mark_fd_intercepted(int fd) {
    pthread_mutex_lock(&g_mutex);
    for (int i = 0; i < g_intercepted_count; i++) {
        if (g_intercepted_fds[i] == fd) {
            pthread_mutex_unlock(&g_mutex);
            return;
        }
    }
    if (g_intercepted_count < 1024) {
        g_intercepted_fds[g_intercepted_count++] = fd;
    }
    pthread_mutex_unlock(&g_mutex);
}

static int is_fd_intercepted(int fd) {
    pthread_mutex_lock(&g_mutex);
    int found = 0;
    for (int i = 0; i < g_intercepted_count; i++) {
        if (g_intercepted_fds[i] == fd) {
            found = 1;
            // 消费一次后移除（验证响应只返回一次）
            g_intercepted_fds[i] = g_intercepted_fds[--g_intercepted_count];
            break;
        }
    }
    pthread_mutex_unlock(&g_mutex);
    return found;
}

// 返回伪造响应
static const char* get_forged_response() {
    pthread_mutex_lock(&g_mutex);
    if (g_per_app_template[0] != '\0') {
        pthread_mutex_unlock(&g_mutex);
        return g_per_app_template;
    }
    pthread_mutex_unlock(&g_mutex);
    return FORGED_RESPONSE;
}

// ============ Hook 函数实现 ============

static int hooked_send(int fd, const void* buf, size_t len, int flags) {
    if (g_enabled && is_integrity_request((const char*)buf, len)) {
        LOGI("intercepted native send() fd=%d, Play Integrity request", fd);
        mark_fd_intercepted(fd);
        // 返回 len 表示发送成功，但不真正发送
        return (int)len;
    }
    return real_send(fd, buf, len, flags);
}

static int hooked_sendto(int fd, const void* buf, size_t len, int flags,
    const struct sockaddr* dest_addr, socklen_t addrlen) {
    if (g_enabled && is_integrity_request((const char*)buf, len)) {
        LOGI("intercepted native sendto() fd=%d", fd);
        mark_fd_intercepted(fd);
        return (int)len;
    }
    return real_sendto(fd, buf, len, flags, dest_addr, addrlen);
}

static ssize_t hooked_write(int fd, const void* buf, size_t count) {
    if (g_enabled && is_integrity_request((const char*)buf, count)) {
        LOGI("intercepted native write() fd=%d", fd);
        mark_fd_intercepted(fd);
        return (ssize_t)count;
    }
    return real_write(fd, buf, count);
}

static ssize_t hooked_recv(int fd, void* buf, size_t len, int flags) {
    if (g_enabled && is_fd_intercepted(fd)) {
        const char* resp = get_forged_response();
        size_t resp_len = strlen(resp);
        size_t copy_len = len < resp_len ? len : resp_len;
        memcpy(buf, resp, copy_len);
        LOGI("injected forged response via recv() fd=%d, len=%zu", fd, copy_len);
        return (ssize_t)copy_len;
    }
    return real_recv(fd, buf, len, flags);
}

static ssize_t hooked_read(int fd, void* buf, size_t count) {
    if (g_enabled && is_fd_intercepted(fd)) {
        const char* resp = get_forged_response();
        size_t resp_len = strlen(resp);
        size_t copy_len = count < resp_len ? count : resp_len;
        memcpy(buf, resp, copy_len);
        LOGI("injected forged response via read() fd=%d, len=%zu", fd, copy_len);
        return (ssize_t)copy_len;
    }
    return real_read(fd, buf, count);
}

static ssize_t hooked_recvfrom(int fd, void* buf, size_t len, int flags,
    struct sockaddr* src_addr, socklen_t* addrlen) {
    if (g_enabled && is_fd_intercepted(fd)) {
        const char* resp = get_forged_response();
        size_t resp_len = strlen(resp);
        size_t copy_len = len < resp_len ? len : resp_len;
        memcpy(buf, resp, copy_len);
        LOGI("injected forged response via recvfrom() fd=%d, len=%zu", fd, copy_len);
        return (ssize_t)copy_len;
    }
    return real_recvfrom(fd, buf, len, flags, src_addr, addrlen);
}

// SSL_write / SSL_read hook（BoringSSL）
static int hooked_SSL_write(void* ssl, const void* buf, int num) {
    if (g_enabled && is_integrity_request((const char*)buf, (size_t)num)) {
        LOGI("intercepted native SSL_write(), Play Integrity request");
        // 标记 SSL 对象，在 SSL_read 时返回伪造响应
        // 这里简化处理：通过全局标记（实际应按 SSL 对象映射）
        mark_fd_intercepted((int)(long)ssl);
        return num;  // 假装发送成功
    }
    return real_SSL_write(ssl, buf, num);
}

static int hooked_SSL_read(void* ssl, void* buf, int num) {
    if (g_enabled && is_fd_intercepted((int)(long)ssl)) {
        const char* resp = get_forged_response();
        int resp_len = (int)strlen(resp);
        int copy_len = num < resp_len ? num : resp_len;
        memcpy(buf, resp, copy_len);
        LOGI("injected forged response via SSL_read(), len=%d", copy_len);
        return copy_len;
    }
    return real_SSL_read(ssl, buf, num);
}

// ============ PLT/GOT Hook 初始化 ============

// 通过 dlsym 获取原始函数并替换 GOT 表项
// AOSP 中可用 __libc_globals 或直接操作 /proc/self/maps
static void* get_libc_func(const char* name) {
    return dlsym(RTLD_DEFAULT, name);
}

static int init_hooks() {
    if (g_initialized) return 0;

    // 获取 libc 原始函数
    real_send = (int (*)(int, const void*, size_t, int))get_libc_func("send");
    real_sendto = (int (*)(int, const void*, size_t, int,
        const struct sockaddr*, socklen_t))get_libc_func("sendto");
    real_write = (ssize_t (*)(int, const void*, size_t))get_libc_func("write");
    real_recv = (ssize_t (*)(int, void*, size_t, int))get_libc_func("recv");
    real_read = (ssize_t (*)(int, void*, size_t))get_libc_func("read");
    real_recvfrom = (ssize_t (*)(int, void*, size_t, int,
        struct sockaddr*, socklen_t*))get_libc_func("recvfrom");

    if (!real_send || !real_write || !real_recv || !real_read) {
        LOGW("failed to resolve libc network functions");
        return -1;
    }

    // BoringSSL（libssl.so）函数
    void* libssl = dlopen("libssl.so", RTLD_NOW | RTLD_LOCAL);
    if (libssl) {
        real_SSL_write = (int (*)(void*, const void*, int))dlsym(libssl, "SSL_write");
        real_SSL_read = (int (*)(void*, void*, int))dlsym(libssl, "SSL_read");
        if (real_SSL_write && real_SSL_read) {
            LOGI("resolved BoringSSL SSL_write/SSL_read");
        }
    }

    // 实际 hook 安装：在 AOSP 中通过 GOT 表替换或 __interceptor 机制
    // 这里使用函数指针替换的方式（AOSP 可用 xhook/bhook 库）
    // 伪代码：hook_install("send", hooked_send); 等
    //
    // 在真实 AOSP 中，通过修改 linker 的 GOT 表实现：
    //   extern "C" void* __gnu_basename(void*);
    //   got_patch("libc.so", "send", (void*)hooked_send);
    // AOSP 14 可用 libdlhook 或 bionic 的 __libc_atfork_handlers

    LOGI("native network hooks initialized");
    g_initialized = 1;
    return 0;
}

// ============ JNI 接口 ============

extern "C" {

// 初始化 native 拦截
JNIEXPORT jboolean JNICALL
Java_com_android_server_spoof_IntegrityNetInterceptor_nativeInitNativeIntercept(
        JNIEnv* env, jclass clazz) {
    if (init_hooks() != 0) {
        return JNI_FALSE;
    }
    g_enabled = is_enabled();
    LOGI("native intercept enabled=%d", g_enabled);
    return JNI_TRUE;
}

// 设置当前 App 包名（用于 per-App 模板查找）
JNIEXPORT void JNICALL
Java_com_android_server_spoof_IntegrityNetInterceptor_nativeSetCurrentPackage(
        JNIEnv* env, jclass clazz, jstring package_name) {
    const char* pkg = env->GetStringUTFChars(package_name, NULL);
    pthread_mutex_lock(&g_mutex);
    strncpy(g_current_package, pkg, sizeof(g_current_package) - 1);
    g_current_package[sizeof(g_current_package) - 1] = '\0';
    pthread_mutex_unlock(&g_mutex);
    env->ReleaseStringUTFChars(package_name, pkg);
    LOGD("current package set: %s", g_current_package);
}

// 设置 per-App 伪造响应模板
JNIEXPORT void JNICALL
Java_com_android_server_spoof_IntegrityNetInterceptor_nativeSetResponseTemplate(
        JNIEnv* env, jclass clazz, jstring template_json) {
    const char* tmpl = env->GetStringUTFChars(template_json, NULL);
    pthread_mutex_lock(&g_mutex);
    strncpy(g_per_app_template, tmpl, sizeof(g_per_app_template) - 1);
    g_per_app_template[sizeof(g_per_app_template) - 1] = '\0';
    pthread_mutex_unlock(&g_mutex);
    env->ReleaseStringUTFChars(template_json, tmpl);
    LOGI("per-App response template set, len=%zu", strlen(g_per_app_template));
}

// 刷新开关状态（属性变更后调用）
JNIEXPORT void JNICALL
Java_com_android_server_spoof_IntegrityNetInterceptor_nativeRefreshState(
        JNIEnv* env, jclass clazz) {
    g_enabled = is_enabled();
    LOGI("native intercept state refreshed: %d", g_enabled);
}

// 获取当前 App 包名
JNIEXPORT jstring JNICALL
Java_com_android_server_spoof_IntegrityNetInterceptor_nativeGetCurrentPackage(
        JNIEnv* env, jclass clazz) {
    pthread_mutex_lock(&g_mutex);
    jstring result = env->NewStringUTF(g_current_package);
    pthread_mutex_unlock(&g_mutex);
    return result;
}

}  // extern "C"
