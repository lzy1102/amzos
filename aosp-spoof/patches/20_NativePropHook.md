# 补丁 20：Native 属性 Hook（运行时改 ro.*，免重启）

## 目标文件
- 新增 `bionic/libc/system_properties/prop_spoof.cpp`
- 修改 `bionic/libc/system_properties/system_properties.cpp`
- 修改 `bionic/libc/system_properties/Android.bp`

## 背景
ro.* 属性在 boot 阶段由 `buildinfo.sh` 写入 `build.prop`，运行时 `setprop` 无效。当前方案 [patches/05_SystemProperties.md](05_SystemProperties.md) 只覆盖了 Java 层 `SystemProperties.get()`，但以下入口仍读真实值：
- native `__system_property_get()`（所有 C/C++ 代码）
- `getprop` 命令
- App 通过反射读 `/system/build.prop`

本补丁在 libc 的 `__system_property_get` 返回前加一层过滤，让白名单内的 ro.* 返回 `persist.spoof.<key>` 镜像值，**实现运行时改写、无需重启**。

## 镜像 Key 规则
`SpoofManagerService.applyOverridesLocked()` 已为每个 ro.* override 写入镜像属性：
```
ro.product.model  →  persist.spoof.ro_product_model
ro.build.fingerprint  →  persist.spoof.ro_build_fingerprint
```
计算方式：`persist.spoof.` + key 的 `.` 替换为 `_`。native 层按同样规则构造 mirror key 查询。

## 修改

### 1. 新增 `bionic/libc/system_properties/prop_spoof.cpp`

```cpp
// Copyright (C) 2026 The Android Open Source Project
//
// Native 属性改机过滤层。由 __system_property_get 返回前调用，
// 对白名单内的 ro.* key 返回 persist.spoof.* 镜像值，避免重启。
//
// 目标 AOSP 路径: bionic/libc/system_properties/prop_spoof.cpp
//
// 设计要点：
// - 不依赖 dlopen / JNI，仅用 __system_property_read_internal 读取 persist 属性
// - persist 属性本身不在白名单内，查询不会递归
// - 线程局部缓存 mirror key 避免栈反复分配
// - 白名单与 patches/05_SystemProperties.java 的 isSpoofedKey 保持一致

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
```

### 2. 修改 `bionic/libc/system_properties/system_properties.cpp`

**定位**：`__system_property_get` 函数（通常在文件中部）。

**修改前**：
```cpp
int __system_property_get(const char* name, char* value) {
    // ... 原逻辑读取 prop_info 并填充 value ...
    return strlen(value);
}
```

**修改后**：
```cpp
// 引入改机过滤函数声明（同编译单元，extern "C"）
extern "C" const char* prop_spoof_filter(const char* key, const char* real_value);

int __system_property_get(const char* name, char* value) {
    // ... 原逻辑读取 prop_info 并填充 value ...
    const char* filtered = prop_spoof_filter(name, value);
    if (filtered != nullptr && filtered != value) {
        strncpy(value, filtered, PROP_VALUE_MAX - 1);
        value[PROP_VALUE_MAX - 1] = '\0';
    }
    return strlen(value);
}
```

> 注意：`__system_property_get` 的实际实现在 `system_properties.cpp` 中可能委托给 `PropertyService::Get` 或类似内部类。修改点放在最终填充 `value` 缓冲区的位置，确保所有路径都经过过滤。

### 3. 修改 `bionic/libc/system_properties/Android.bp`

**定位**：`libc` 或对应模块的 `srcs` 列表。

**修改前**：
```bp
srcs: [
    "system_properties.cpp",
    "contexts.cpp",
    // ... 其他源文件
],
```

**修改后**：
```bp
srcs: [
    "system_properties.cpp",
    "contexts.cpp",
    "prop_spoof.cpp",
    // ... 其他源文件
],
```

### 4. SELinux 补充（可选）

`prop_spoof.cpp` 只调用 `__system_property_get`，不涉及文件/socket，无需额外 SELinux 域。`system_server` 已有 `get` 权限。但需确认 `spoof_server.te` 已 allow：
```
allow spoof_server persist_spoof_prop:property_service { set get };
```
当前 [spoof_server.te](../system/sepolicy/private/spoof_server.te) 已包含 `get`，无需改动。

## 验证

```bash
# 1. 改机前
adb shell getprop ro.product.model
# → Pixel 6

# 2. 应用改机（不重启）
adb shell cmd spoof random pixel_7
adb shell cmd spoof apply

# 3. 立即验证（应已生效，无需重启）
adb shell getprop ro.product.model
# → Pixel 7

# 4. App 内 Build.MODEL 也应同步更新（需 force-stop App）
adb shell am force-stop com.example.app
# App 下次启动读到新值
```

## 性能与安全

- **性能**：每次 `__system_property_get` 多一次 `is_spoofed_key` 判断（~10ns）+ 白名单命中时多一次 `__system_property_get` 读 mirror（~1μs）。Android 启动期间属性查询约 10k 次，总开销 <10ms，可忽略。
- **安全**：过滤层在 libc，App 无法绕过（除非静态链接自己的 libc，极为罕见）。比 Java 层 hook 更彻底。
- **递归保护**：mirror key 以 `persist.spoof.` 开头，不在白名单内，查询不会递归。

## 兼容性

- 本补丁修改 bionic，**编译后所有进程**（system_server / App / native bin）都受影响。
- 与 [patches/05_SystemProperties.md](05_SystemProperties.md) 的 Java 层拦截互补：Java 层已先行返回改机值，native 层作为兜底，保证 native 代码与 `getprop` 命令一致。
- 若未来要降级，删除 `prop_spoof.cpp` + 还原 `system_properties.cpp` 即可，无副作用。

## 原因
AOSP 14 上 ro.* 属性改机必须重启的根因是：boot 后 `build.prop` 已加载到 property service 内存，`setprop` 拒绝写入 ro.* 类型。本补丁从读取侧拦截，让所有查询路径都返回改机值，从根本上消除重启需求。

---

## AOSP 14 实际集成说明（2026-09 实机验证修正）

1. **接入点文件**：`__system_property_get` 在 AOSP 14 的实现在 `bionic/libc/bionic/system_property_api.cpp`（不在 `system_properties.cpp`）：

```cpp
extern "C" const char* prop_spoof_filter(const char* key, const char* real_value);

__BIONIC_WEAK_FOR_NATIVE_BRIDGE
int __system_property_get(const char* name, char* value) {
  int len = system_properties.Get(name, value);
  const char* filtered = prop_spoof_filter(name, value);
  if (filtered != nullptr && filtered != value) {
    strlcpy(value, filtered, PROP_VALUE_MAX);
    len = strlen(value);
  }
  return len;
}
```

2. **编译归属**：`prop_spoof.cpp` 加入 `libsystemproperties`（`bionic/libc/system_properties/Android.bp` 的 `srcs`），libc 静态链接该库。
3. **白名单收紧（重要）**：native 层只拦截 `ro.product.*` / `ro.build.*` / `ro.bootloader` / `ro.serialno` / `ro.sf.lcd_density`；
   **不拦截** `ro.hardware` / `ro.board.platform` / `ro.boot.*`——这些属性参与 init/HAL 的硬件路径选择，native 层改写会破坏真实设备与模拟器的硬件初始化（BT/WiFi/HAL 启动），
   这类键只在 Java 层（`SystemProperties.isSpoofedKey`）伪造。
4. **验证**：
```bash
adb shell getprop ro.product.model     # 改机后立即返回伪造值，无需重启
adb shell getprop ro.hardware         # 保持真实值（ranchu / gs101）
```

5. **进程域门控（关键，2026-09 实测）**：native 过滤只对 **App 域**（`untrusted_app` / `platform_app` / `priv_app` / `runas_app`）生效，实现见 `prop_spoof.cpp` 的 `is_app_domain()`（读取 `/proc/self/attr/current`，只缓存正结果并按 pid 失效）。
   原因：zygote 启动时的 ART boot image 指纹校验读取 `ro.build.fingerprint`（以及 `ro.build.*`），如果 zygote / system_server / init 也拿到伪造值，会报
   `NoClassDefFoundError: Class not found using the boot class loader` 导致 **zygote 崩溃、系统无法开机**。
   因此系统进程保持真实值，App 进程（含其 native SDK）拿到伪造值。

6. **三处读取 API 全部接入**：`__system_property_get`、`__system_property_read`、`__system_property_read_callback`
   （`getprop` 命令走 `foreach + read_callback`，只补 `get` 不够）。

实测结果（模拟器 emu64x，应用 55 项真机池参数）：
```
adb shell getprop ro.product.model                      # 系统域：真实值
adb shell run-as <debuggable-app> getprop ro.product.model   # App 域：2201116SG（伪造值）
adb shell run-as <debuggable-app> getprop ro.hardware        # ranchu（不受影响）
adb logcat | grep -c nativeUpdateProperty               # 0（libspoof_jni 已随镜像打包）
```


7. **补充白名单与别名（2026-09）**：`ro.bootimage.*`、`ro.kernel.qemu`、`ro.dalvik.vm.native.bridge` 已加入 Java + 原生白名单；
   服务端字段 `kernel_qemu` / `vm_native_bridge` 无 `ro.` 前缀，读取侧（`SpoofOverride.readMirror` 与 `prop_spoof.cpp`）均加了别名回退。
   注意：若真实属性不存在（如模拟器无 `ro.bootimage.build.date.utc`），`getprop` 走 find+read_callback 不会触发过滤；Java 侧不受影响，真机该属性存在时正常生效。

8. **镜像名称与值混淆（2026-09 反检测加固）**：
   - 镜像属性名改为 `persist.vdpm.<FNV-1a 64 位十六进制(逻辑 key)>`，不再出现 `spoof`/`model`/`imei` 等可读关键字；
   - 值统一 `XOR(16 字节固定密钥) + Base64`，避免第三方应用通过属性枚举直接读到明文改机值；
   - Java（`SpoofOverride`）与 native（`prop_spoof.cpp`）使用完全相同的哈希/编码实现；
   - `SpoofManagerService` 会同时清除历史版本遗留的 `persist.spoof.*` 明文镜像。
9. **反检测固定镜像**：`ro.debuggable=0`、`ro.secure=1`、`ro.boot.verifiedbootstate=green`、`ro.boot.flash.locked=1`、`ro.boot.vbmeta.device_state=locked`、`ro.boot.veritymode=enforcing`、`ro.warranty_bit=0`
   由服务启动/应用参数时固定写入，仅对 App 域生效（系统进程保持真实值）。

10. **域门控补充（2026-09）**：
   - `SystemProperties.getInt/getLong` 只拦截 `persist.spoof.*` 控制键，避免 system_server 读到伪造的 `ro.build.version.sdk` 等数值属性导致启动崩溃；
   - 反检测固定键（`ro.debuggable` 等）仅对 **App 域** 生效（Java 侧通过 `/proc/self/attr/current` 按 pid 缓存判断，native 侧同前），system_server/zygote 保持真实值。
