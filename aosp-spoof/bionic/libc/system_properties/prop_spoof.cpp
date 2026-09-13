// Copyright (C) 2026 The Android Open Source Project
//
// Native 属性改机过滤层。由 __system_property_get / __system_property_read /
// __system_property_read_callback 返回前调用，对白名单内的 ro.* key 返回
// persist.spoof.* 镜像值，避免重启。
//
// 目标 AOSP 路径: bionic/libc/system_properties/prop_spoof.cpp
//
// 设计要点：
// - 不依赖 dlopen / JNI，仅用 __system_property_get 读取 persist 属性
// - persist 属性本身不在白名单内，查询不会递归
// - 线程局部缓存 mirror key 避免栈反复分配
// - 只对 App 进程（untrusted_app / platform_app / priv_app）生效：
//   zygote / system_server / init / ART 必须看到真实 ro.build.*，否则
//   boot image 指纹校验失败会导致 zygote 崩溃
//
// 配套：
//   - 拦截点接入见 patches/20_NativePropHook.md
//   - 镜像属性由 SpoofManagerService.applyOverridesLocked() 写入
//   - 镜像 key 规则：persist.spoof. + key 的 '.' 替换为 '_'

#include <fcntl.h>
#include <sys/system_properties.h>
#include <string.h>
#include <stdlib.h>
#include <unistd.h>

// 判断当前进程 SELinux 上下文是否为 App 域。
// 只缓存正结果（上下文只能从 zygote 变为 App，不会反向变化）；
// 用 pid 校验避免 fork 后继承 zygote 期的负缓存。
static bool is_app_domain() {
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

// 白名单前缀/精确匹配。与 Java 层 SystemProperties.isSpoofedKey 基本对齐，
// 但 native 层不拦截 ro.hardware / ro.board.platform / ro.boot.*：
// 这些属性参与 init/HAL 的硬件路径选择（HAL 启动、BT/WiFi 栈、设备树匹配），
// native 侧改写会破坏真实设备与模拟器的硬件初始化，故仅在 Java 层伪造。
static bool is_spoofed_key(const char* key) {
    if (key == nullptr) return false;
    if (strstr(key, "ro.product.") == key) return true;
    if (strstr(key, "ro.build.") == key) return true;
    if (strstr(key, "ro.bootimage.") == key) return true;
    if (strcmp(key, "ro.bootloader") == 0) return true;
    if (strcmp(key, "ro.serialno") == 0) return true;
    if (strcmp(key, "ro.sf.lcd_density") == 0) return true;
    if (strcmp(key, "ro.kernel.qemu") == 0) return true;
    if (strcmp(key, "ro.dalvik.vm.native.bridge") == 0) return true;
    return false;
}

// 服务端部分字段名与系统属性不一致时的镜像别名
static const char* mirror_alias(const char* key) {
    if (strcmp(key, "ro.kernel.qemu") == 0) return "persist.spoof.kernel_qemu";
    if (strcmp(key, "ro.dalvik.vm.native.bridge") == 0) return "persist.spoof.vm_native_bridge";
    return nullptr;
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

    const char* alias = mirror_alias(key);
    if (alias != nullptr) {
        len = __system_property_get(alias, value);
        if (len > 0) return value;
    }
    return nullptr;
}

// 入口：由 libc 属性读取 API 调用，返回过滤后的值
// real_value 是原属性值，函数返回改机值或原值
extern "C" const char* prop_spoof_filter(const char* key, const char* real_value) {
    if (!is_spoofed_key(key)) return real_value;
    if (!is_app_domain()) return real_value;
    const char* overridden = read_mirror_value(key);
    return (overridden != nullptr) ? overridden : real_value;
}
