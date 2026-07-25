// Copyright (C) 2026 The Android Open Source Project
//
// Native 属性改机过滤层。由 __system_property_get 返回前调用，
// 对白名单内的 ro.* key 返回 persist.spoof.* 镜像值，避免重启。
//
// 目标 AOSP 路径: bionic/libc/system_properties/prop_spoof.cpp
//
// 设计要点：
// - 不依赖 dlopen / JNI，仅用 __system_property_get 读取 persist 属性
// - persist 属性本身不在白名单内，查询不会递归
// - 线程局部缓存 mirror key 避免栈反复分配
// - 白名单与 patches/05_SystemProperties.java 的 isSpoofedKey 保持一致
//
// 配套：
//   - 拦截点接入见 patches/20_NativePropHook.md
//   - 镜像属性由 SpoofManagerService.applyOverridesLocked() 写入
//   - 镜像 key 规则：persist.spoof. + key 的 '.' 替换为 '_'

#include <sys/system_properties.h>
#include <string.h>
#include <stdlib.h>

// 白名单前缀/精确匹配。与 Java 层 SystemProperties.isSpoofedKey 对齐。
static bool is_spoofed_key(const char* key) {
    if (key == nullptr) return false;
    if (strstr(key, "ro.product.") == key) return true;
    if (strstr(key, "ro.build.") == key) return true;
    if (strstr(key, "ro.boot.") == key) return true;
    if (strcmp(key, "ro.hardware") == 0) return true;
    if (strcmp(key, "ro.board.platform") == 0) return true;
    if (strcmp(key, "ro.bootloader") == 0) return true;
    if (strcmp(key, "ro.serialno") == 0) return true;
    if (strcmp(key, "ro.sf.lcd_density") == 0) return true;
    return false;
}

// 把 ro.product.model 转成 persist.spoof.ro_product_model
// 使用线程局部缓冲避免反复分配
static const char* read_mirror_value(const char* key) {
    static __thread char mirror_key[96];
    static __thread char value[PROP_VALUE_MAX];

    // 构造 mirror key：persist.spoof. + key（'.' → '_'）
    const char* prefix = "persist.spoof.";
    size_t plen = strlen(prefix);
    if (plen + strlen(key) >= sizeof(mirror_key)) return nullptr;
    memcpy(mirror_key, prefix, plen);
    for (size_t i = 0; key[i] != '\0'; i++) {
        mirror_key[plen + i] = (key[i] == '.') ? '_' : key[i];
    }
    mirror_key[plen + strlen(key)] = '\0';

    // 读取 persist 属性（本身不在白名单内，不会递归）
    int len = __system_property_get(mirror_key, value);
    if (len > 0) return value;
    return nullptr;
}

// 入口：由 __system_property_get 调用，返回过滤后的值
// real_value 是原属性值，函数返回改机值或原值
extern "C" const char* prop_spoof_filter(const char* key, const char* real_value) {
    if (!is_spoofed_key(key)) return real_value;
    const char* overridden = read_mirror_value(key);
    return (overridden != nullptr) ? overridden : real_value;
}
