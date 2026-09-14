// Copyright (C) 2026 The Android Open Source Project
//
// Native 属性改机过滤层。由 __system_property_get / __system_property_read /
// __system_property_read_callback 返回前调用，对白名单内的 key 返回改机值。
//
// 镜像属性：persist.vdpm.<FNV-1a 64 位十六进制(key)>，值 = XOR + Base64，
// 与 Java 侧 android.spoof.SpoofOverride 的实现保持一致，避免第三方应用通过
// 属性枚举直接读到 spoof 关键字与明文改机值。
//
// 目标 AOSP 路径: bionic/libc/system_properties/prop_spoof.cpp

#include <fcntl.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/system_properties.h>
#include <unistd.h>

namespace {

constexpr const char* kMirrorPrefix = "persist.vdpm.";
constexpr uint64_t kFnvOffset = 0xcbf29ce484222325ULL;
constexpr uint64_t kFnvPrime = 0x100000001b3ULL;

// 值混淆密钥（必须与 SpoofOverride.java 的 OBF_KEY 一致）
constexpr uint8_t kObKey[16] = {
        0x2b, 0x71, 0x9d, 0x14, 0xe6, 0x4f, 0x38, 0xa2,
        0x6d, 0xc9, 0x07, 0x53, 0xbe, 0x88, 0x31, 0xf0,
};

void mirror_name(const char* key, char* out, size_t out_size) {
    uint64_t h = kFnvOffset;
    for (const unsigned char* p = reinterpret_cast<const unsigned char*>(key); *p != '\0'; p++) {
        h ^= *p;
        h *= kFnvPrime;
    }
    snprintf(out, out_size, "%s%016llx", kMirrorPrefix,
             static_cast<unsigned long long>(h));
}

int b64_value(char c) {
    if (c >= 'A' && c <= 'Z') return c - 'A';
    if (c >= 'a' && c <= 'z') return c - 'a' + 26;
    if (c >= '0' && c <= '9') return c - '0' + 52;
    if (c == '+') return 62;
    if (c == '/') return 63;
    return -1;
}

// 返回解码字节数，失败返回 -1
int base64_decode(const char* in, uint8_t* out, size_t out_cap) {
    size_t o = 0;
    int buf = 0;
    int bits = 0;
    for (const char* p = in; *p != '\0'; p++) {
        if (*p == '=' || *p == '\n' || *p == '\r' || *p == ' ' || *p == '\t') continue;
        int v = b64_value(*p);
        if (v < 0) return -1;
        buf = (buf << 6) | v;
        bits += 6;
        if (bits >= 8) {
            bits -= 8;
            if (o >= out_cap) return -1;
            out[o++] = static_cast<uint8_t>((buf >> bits) & 0xFF);
        }
    }
    return static_cast<int>(o);
}

// 当前进程 SELinux 上下文是否为 App 域。只缓存正结果并按 pid 失效。
bool is_app_domain() {
    static __thread int cached_pid = -1;
    static __thread bool cached_yes = false;
    pid_t pid = getpid();
    if (cached_yes && cached_pid == pid) return true;

    bool result = false;
    char buf[128] = {0};
    int fd = open("/proc/self/attr/current", O_RDONLY | O_CLOEXEC);
    if (fd >= 0) {
        ssize_t n = read(fd, buf, sizeof(buf) - 1);
        close(fd);
        if (n > 0) {
            result = strstr(buf, "untrusted_app") != nullptr ||
                     strstr(buf, "platform_app") != nullptr ||
                     strstr(buf, "priv_app") != nullptr ||
                     strstr(buf, "runas_app") != nullptr;
        }
    }
    if (result) {
        cached_yes = true;
        cached_pid = pid;
    }
    return result;
}

// 白名单前缀/精确匹配。native 层不拦截 ro.hardware / ro.board.platform /
// ro.boot.*（HAL/init 硬件路径选择需要真实值），反检测键按精确匹配放行。
bool is_spoofed_key(const char* key) {
    if (key == nullptr) return false;
    if (strstr(key, "ro.product.") == key) return true;
    if (strstr(key, "ro.build.") == key) return true;
    if (strstr(key, "ro.bootimage.") == key) return true;
    if (strcmp(key, "ro.bootloader") == 0) return true;
    if (strcmp(key, "ro.serialno") == 0) return true;
    if (strcmp(key, "ro.sf.lcd_density") == 0) return true;
    if (strcmp(key, "ro.kernel.qemu") == 0) return true;
    if (strcmp(key, "ro.dalvik.vm.native.bridge") == 0) return true;
    if (strcmp(key, "ro.debuggable") == 0) return true;
    if (strcmp(key, "ro.secure") == 0) return true;
    if (strcmp(key, "ro.boot.verifiedbootstate") == 0) return true;
    if (strcmp(key, "ro.boot.flash.locked") == 0) return true;
    if (strcmp(key, "ro.boot.vbmeta.device_state") == 0) return true;
    if (strcmp(key, "ro.boot.veritymode") == 0) return true;
    if (strcmp(key, "ro.warranty_bit") == 0) return true;
    return false;
}

// 服务端部分字段名与系统属性不一致时的镜像别名（返回逻辑 key 或 nullptr）
const char* mirror_alias(const char* key) {
    if (strcmp(key, "ro.kernel.qemu") == 0) return "kernel_qemu";
    if (strcmp(key, "ro.dalvik.vm.native.bridge") == 0) return "vm_native_bridge";
    return nullptr;
}

// 分块读取镜像值（最多 8 块，每块 ≤ 80 编码字符），返回是否有值
bool read_chunks(const char* base, char* out, size_t out_size) {
    size_t used = 0;
    bool any = false;
    out[0] = '\0';
    for (int i = 0; i < 8; i++) {
        char name[80];
        snprintf(name, sizeof(name), "%s_%d", base, i);
        char part[PROP_VALUE_MAX];
        int len = __system_property_get(name, part);
        if (len <= 0) break;
        if (used + static_cast<size_t>(len) >= out_size) break;
        memcpy(out + used, part, static_cast<size_t>(len));
        used += static_cast<size_t>(len);
        any = true;
    }
    out[used] = '\0';
    return any;
}

// 读出镜像值并解码；未设置返回 nullptr
const char* read_mirror_value(const char* key) {
    static __thread char joined[768];
    static __thread char value[PROP_VALUE_MAX];
    char name[64];

    mirror_name(key, name, sizeof(name));
    bool ok = read_chunks(name, joined, sizeof(joined));
    if (!ok) {
        const char* alias = mirror_alias(key);
        if (alias != nullptr) {
            mirror_name(alias, name, sizeof(name));
            ok = read_chunks(name, joined, sizeof(joined));
        }
    }
    if (!ok) return nullptr;

    uint8_t plain[768];
    int n = base64_decode(joined, plain, sizeof(plain) - 1);
    if (n < 0) {
        strncpy(value, joined, sizeof(value) - 1);  // 兼容未编码的旧值
        value[sizeof(value) - 1] = '\0';
        return value;
    }
    for (int i = 0; i < n; i++) {
        plain[i] ^= kObKey[i % sizeof(kObKey)];
    }
    plain[n] = '\0';
    // __system_property_get 的调用方缓冲为 PROP_VALUE_MAX，长值按 API 上限截断
    size_t copy = (static_cast<size_t>(n) < sizeof(value) - 1)
                          ? static_cast<size_t>(n) : sizeof(value) - 1;
    memcpy(value, plain, copy);
    value[copy] = '\0';
    return value;
}

}  // namespace

// 入口：由 libc 属性读取 API 调用，返回过滤后的值
extern "C" const char* prop_spoof_filter(const char* key, const char* real_value) {
    if (!is_spoofed_key(key)) return real_value;
    if (!is_app_domain()) return real_value;
    const char* overridden = read_mirror_value(key);
    return (overridden != nullptr) ? overridden : real_value;
}
