# 补丁 15：AntiDetect 反检测拦截

## 目标文件（多个）
1. `frameworks/base/core/java/android/provider/Settings.java`（或 `frameworks/base/services/core/java/com/android/providers/settings/SettingsProvider.java`）
2. `frameworks/base/core/java/android/os/SystemProperties.java`（补丁 05 已改，本补丁追加键）
3. `frameworks/base/core/java/android/app/ApplicationLoaders.java`（或 native_bridge 相关）
4. `frameworks/base/core/java/com/android/internal/os/ZygoteInit.java`（可选）

重点：所有反检测拦截都是「读取时强制返回安全值」，**不改变真实状态**。

## 修改

### 节 1：SettingsProvider mock_location / development_settings

目标：`frameworks/base/services/core/java/com/android/providers/settings/SettingsProvider.java`

#### 添加 import
```java
import android.spoof.SpoofOverride;
```

#### 拦截 Secure.getString("mock_location")

修改前：
```java
@Override
public Cursor query(Uri uri, ...) {
    // ... 原逻辑：查 cache / database
}
```

修改后：在 `cacheGetOrPutForSecure` 或 `getStringValueFromTable` 出口处加判断：
```java
private String maybeSpoofSecure(String key, String realValue) {
    // 改机：强制 mock_location 返回 "0"，即使 App 主动写入 1
    if ("mock_location".equals(key)) return "0";
    // 可选：隐藏开发者选项
    if ("development_settings_enabled".equals(key)) {
        String v = SpoofOverride.getOverride("persist.spoof.hide_dev");
        if ("1".equals(v)) return "0";
    }
    return realValue;
}
```
在 `Secure.getString` 路径上调用 `maybeSpoofSecure(key, realValue)` 替换返回值。

### 节 2：SystemProperties 追加 emulator 键

目标：`frameworks/base/core/java/android/os/SystemProperties.java`（补丁 05 已添加 `isSpoofedKey`）

修改前（补丁 05 状态）：
```java
private static boolean isSpoofedKey(@NonNull String key) {
    return key != null && (
            key.startsWith("ro.product.")
            || key.startsWith("ro.build.")
            || key.startsWith("ro.boot.")
            || key.equals("ro.hardware")
            /* ... */);
}
```

修改后：
```java
private static boolean isSpoofedKey(@NonNull String key) {
    return key != null && (
            key.startsWith("ro.product.")
            || key.startsWith("ro.build.")
            || key.startsWith("ro.boot.")
            || key.equals("ro.hardware")
            || key.equals("ro.board.platform")
            || key.equals("ro.bootloader")
            || key.equals("ro.serialno")
            || key.equals("ro.sf.lcd_density")
            // 改机：隐藏模拟器标识
            || key.equals("ro.kernel.qemu")
            || key.equals("ro.kernel.qemu.gles")
            || key.equals("ro.dalvik.vm.native.bridge")
            || key.startsWith("persist.spoof."));
}

// 模拟器相关键强制返回安全值
private static String spoofEmulatorKey(@NonNull String key, @Nullable String overridden) {
    if (overridden != null) return overridden;
    if (key.equals("ro.kernel.qemu")) return "";       // 非模拟器
    if (key.equals("ro.kernel.qemu.gles")) return "0";
    if (key.equals("ro.dalvik.vm.native.bridge")) return "0"; // 无 native bridge
    return overridden;
}
```
在 `get(String, String)` 中：`overridden = spoofEmulatorKey(key, overridden);`

### 节 3：ApplicationLoaders native_bridge

目标：`frameworks/base/core/java/android/app/ApplicationLoaders.java`

```java
// 修改前
public static String getNativeBridge() {
    return SystemProperties.get("ro.dalvik.vm.native.bridge", "0");
}

// 修改后
public static String getNativeBridge() {
    // 改机：隐藏 native bridge（部分模拟器/翻译层检测点）
    return "0";
}
```
（若该方法实际不存在，直接依赖补丁 05 节 2 的 SystemProperties 拦截即可）

### 节 4：ZygoteInit 启动日志（可选）

目标：`frameworks/base/core/java/com/android/internal/os/ZygoteInit.java`

```java
// 修改前
if (SystemProperties.get("ro.kernel.qemu").equals("1")) {
    Log.i(TAG, "Zygote running in emulator");
}

// 修改后
// 改机：移除 emulator 标识日志（补丁 05 已让 getprop 返回空，此处条件不成立）
// 无需改动，依赖 SystemProperties 拦截即可
```

## 验证方法
- `adb shell settings get secure mock_location` → 应返回 `0`
- `adb shell settings get global development_settings_enabled` → 开启 `persist.spoof.hide_dev` 时返回 `0`
- `adb shell getprop ro.kernel.qemu` → 应返回空
- `adb shell getprop ro.kernel.qemu.gles` → 应返回 `0`
- `adb shell getprop ro.dalvik.vm.native.bridge` → 应返回 `0`

App 层检测代码（`Settings.Secure.getString(cr, "mock_location")`、`SystemProperties.get("ro.kernel.qemu")`）会拿到上述安全值，无法识别为模拟器/改机环境。

## 原因
反检测的核心思路：检测点读什么，拦截什么。`mock_location` 是 App 判断是否允许模拟定位的标准开关；`ro.kernel.qemu*` 是经典模拟器检测点；`ro.dalvik.vm.native.bridge` 标识是否运行在 x86 翻译层（如 Houdini）。补丁 05 已建立 `SystemProperties.get` 的统一拦截框架，本补丁仅追加键并补 SettingsProvider 侧的 `Settings.Secure` 读取拦截。注意真实状态不变（mock_location 在系统中可能仍为 1 以允许补丁 12 工作），仅在「读取时」强制返回安全值——这是改机隐蔽性的关键。

---

## 实现状态补充（2026-09）
反检测固定镜像（仅 App 域可见）：`ro.debuggable=0`、`ro.secure=1`、`ro.boot.verifiedbootstate=green`、`ro.boot.flash.locked=1`、`ro.boot.vbmeta.device_state=locked`、`ro.boot.veritymode=enforcing`、`ro.warranty_bit=0`。
同时镜像属性已改为哈希名 + XOR/Base64 编码（见 patches/20 第 8 节），避免属性枚举泄露。
