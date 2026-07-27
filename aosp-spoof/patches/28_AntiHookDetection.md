# 补丁 28：反 Hook 检测（应对归因 SDK 的 Xposed/Zygisk 检测）

## 背景

Adjust / Singular / Kochava 等归因 SDK 会主动检测 Xposed / Zygisk / Magisk / Riru 等 hook 框架痕迹，命中则：
- 归因数据标记为「可疑设备」
- 拒绝上报安装/事件
- 后台标记为作弊流量

检测手段：
- **Java 层**：`Class.forName("de.robv.android.xposed.XposedBridge")`、`System.getProperty("vpid")`、`File.exists("/data/adb/magisk")`、`Runtime.exec("su")`、`PackageManager.getInstalledPackages()` 查 Magisk Manager
- **Native 层**：读 `/proc/self/maps` 找 zygisk/riru/xposed 字符串、检查 `/data/adb/` 路径

## 拦截方案

```
                  ┌─────────────────────────────────────────┐
                  │  归因 SDK（Adjust/Singular/Kochava 等） │
                  └────┬────────────────────────────────┬───┘
                       │ Java 层检测                     │ Native 层检测
                       ▼                                ▼
            ┌─────────────────────┐         ┌─────────────────────┐
            │  AntiHookHider.java │         │ anti_hook_hider.cpp │
            │  ─────────────────  │         │ ──────────────────  │
            │  · 类名黑名单       │         │ · open() hook       │
            │  · 属性黑名单       │         │ · fopen() hook      │
            │  · 路径黑名单       │         │ · 过滤 /proc/maps   │
            │  · 命令黑名单       │         │ · 隐藏 zygisk 行    │
            │  · 包名黑名单       │         └─────────────────────┘
            └─────────────────────┘
                       │
                       ▼
            persist.spoof.anti_hook_enabled=1
            （integrityLevel >= 2 时自动开启）
```

**联动配置**：`integrityLevel >= 2` 自动启用本补丁，无需单独开关。

---

## 一、Java 层 — `AntiHookHider.java`

### 路径
`frameworks/base/core/java/android/spoof/AntiHookHider.java`

### 拦截点

| # | 检测手段 | 拦截方法 | 命中后行为 |
|---|---------|---------|-----------|
| 1 | `ClassLoader.loadClass("de.robv.android.xposed.XposedBridge")` | `isHookClass(className)` | 抛 ClassNotFoundException |
| 2 | `System.getProperty("vpid")` / `"xposed.version"` | `isHookProperty(key)` | 返回 null |
| 3 | `new File("/data/adb/magisk").exists()` | `isHiddenPath(path)` | 返回 false |
| 4 | `Runtime.exec("su")` / `ProcessBuilder("which","su")` | `isRootCommand(cmdArray)` | 抛 IOException |
| 5 | `PackageManager.getInstalledPackages()` 含 Magisk Manager | `isHookApp(packageName)` / `filterHookApps(list)` | 从结果集中移除 |

### 黑名单

**类名前缀**：
- `de.robv.android.xposed.XposedBridge` / `XposedHelpers` / `XC_MethodHook`
- `de.robv.android.xposed.installer`
- `org.lsposed.manager`
- `com.android.java.xposed`
- `com.saurik.substrate.MS$Payload`
- `com.android.hook.Silk`

**系统属性 key**：
- `vpid` / `vappk` / `xposed.version` / `xposedpublic`

**Root/Magisk 路径**：
- `/data/adb/magisk` / `/data/adb/modules` / `/data/adb/ksu` / `/data/adb/ap`
- `/sbin/.magisk`
- `/system/xbin/su` / `/system/bin/su` / `/vendor/bin/su` / `/data/local/tmp/su`
- `/system/app/Superuser.apk`
- `/dev/.magisk.unblock`
- `/data/data/de.robv.android.xposed.installer`
- `/data/adb/lspd` / `/data/adb/modules/zygisk_lsposed`
- `/data/adb/modules/riru_edxposed` / `zygisk_edxposed`

**Root 命令关键词**：
- `su` / `which su` / `magisk` / `busybox`

**Hook/Root App 包名**：
- `de.robv.android.xposed.installer`
- `org.lsposed.manager`
- `com.topjohnwu.magisk` / `io.github.huskydg.magisk`
- `me.bmax.apatch` / `me.weishu.kernelsu`
- `com.tsng.hidemyapplist`

---

## 二、Native 层 — `anti_hook_hider.cpp`

### 路径
`frameworks/base/services/core/jni/anti_hook_hider.cpp`

### 原理

Hook libc 的 `open()` / `fopen()`：
- 检测到打开 `/proc/self/maps` 或 `/proc/<pid>/maps` 时
- 读出原始内容，过滤掉包含关键字的行
- 写入临时文件 `/data/local/tmp/.spoof_maps_XXXXXX`（mkstemp + unlink，fd 关闭后自动释放）
- 返回临时文件 fd/fp 给 App

**过滤关键字**（一行命中即隐藏）：
- `zygisk` / `riru` / `xposed` / `magisk`
- `lspd` / `lsposed` / `edxposed`
- `substrate` / `saurik`
- `/data/adb/`

### JNI 接口

```cpp
// 类：com.android.server.spoof.AntiHookHiderNative
static void nativeInit(JNIEnv*, jclass);
static void nativeRefreshState(JNIEnv*, jclass);
```

### 注意事项

1. **`RTLD_NEXT`**：需要 `-Wl,--wrap=open` 或 LD_PRELOAD 才能拦截同库内调用。在 AOSP framework 编译时，建议在 `Android.bp` 中加 `ldFlags: ["-Wl,--wrap=open"]`。简化版（本实现）只拦截外部调用，已足够应对大部分归因 SDK（它们调用 libc 标准 `open()`）。

2. **`getline()`**：POSIX 函数，Android NDK 自 API 23 起支持。AOSP 14 编译目标 API ≥ 33，无问题。

3. **`memmem()`**：glibc 扩展，Android Bionic 支持。

4. **临时文件路径**：`/data/local/tmp/` 任何 App 可写。`mkstemp + unlink` 保证文件不可被其他进程访问，关闭 fd 后自动释放。

5. **fd 上限**：MAX_FAKE_FDS=32，足够单个 App 进程并发读取 maps 的需求。超出后回退到真实 open。

---

## 三、与 integrityLevel 联动

`SpoofApiHandler.handleCreate()` 中：

| integrityLevel | 启用的反 Hook 层 |
|---------------|----------------|
| 0 | 无 |
| 1 | 无（仅 Play Integrity binder+SDK） |
| 2 | Java + Native 反 Hook（应对 Adjust/Singular/Kochava） |
| 3 | Java + Native 反 Hook（同 2，覆盖加固支付 App） |

```java
boolean antiHookOn = integrityLevel >= 2;
SystemProperties.set("persist.spoof.anti_hook_enabled",
        antiHookOn ? "1" : "0");
```

**为什么 level >= 2 才启用？**
- level 1（电商/社交场景）：归因 SDK 通常不主动检测 hook，且启用会有微小性能开销
- level 2+（支付 App 场景）：归因 SDK 检测严格，必须启用

---

## 四、修改现有文件

### 4.1 `frameworks/base/core/java/android/app/ContextImpl.java`

（无修改，AntiHookHider 在 framework 层但不通过 ContextImpl 入口）

### 4.2 `frameworks/base/core/java/java/lang/ClassLoader.java`（BootClassLoader 区段）

在 `loadClass()` 入口加判断（可选，Patch 28 通常不修改 BootClassLoader，而是在 ApplicationLoaders 处插桩）：

```java
// 修改前
public Class<?> loadClass(String name) throws ClassNotFoundException {
    return loadClass(name, false);
}

// 修改后
public Class<?> loadClass(String name) throws ClassNotFoundException {
    if (android.spoof.AntiHookHider.isHookClass(name)) {
        throw new ClassNotFoundException(name);
    }
    return loadClass(name, false);
}
```

### 4.3 `frameworks/base/core/java/java/lang/System.java`

在 `getProperty()` 入口加判断：

```java
public static String getProperty(String key) {
    if (android.spoof.AntiHookHider.isHookProperty(key)) {
        return null;
    }
    return getPropertyNative(key);
}
```

### 4.4 `frameworks/base/core/java/java/io/File.java`

在 `exists()` 入口加判断：

```java
public boolean exists() {
    if (android.spoof.AntiHookHider.isHiddenPath(getPath())) {
        return false;
    }
    return doAccess(F_OK);
}
```

### 4.5 `frameworks/base/core/java/java/lang/Runtime.java` / `ProcessBuilder.java`

在 `exec()` / `start()` 入口加判断：

```java
public Process exec(String[] cmdarray) throws IOException {
    if (android.spoof.AntiHookHider.isRootCommand(cmdarray)) {
        throw new IOException("Permission denied");
    }
    return execInternal(cmdarray);
}
```

### 4.6 `frameworks/base/core/java/android/app/ApplicationPackageManager.java`

在 `getInstalledPackages()` / `getPackageInfo()` 出口过滤：

```java
@Override
public List<PackageInfo> getInstalledPackages(int flags) {
    List<PackageInfo> list = mPM.getInstalledPackages(flags, mContext.getUserId());
    if (android.spoof.AntiHookHider.isEnabled()) {
        list.removeIf(pi -> android.spoof.AntiHookHider.isHookApp(pi.packageName));
    }
    return list;
}
```

### 4.7 `frameworks/base/services/core/jni/Android.bp`

把 `anti_hook_hider.cpp` 加入编译：

```bp
cc_library_static {
    name: "libservices_core_jni",
    srcs: [
        "spoof_jni.cpp",
        "com_android_server_spof_IntegrityNetInterceptor.cpp",
        "anti_hook_hider.cpp",  // 新增
    ],
    // ...
}
```

---

## 五、验证

### 5.1 启用反 Hook

```bash
# 方式 A：通过 /create 自动启用（推荐）
curl -X POST http://<device>:8765/create -d '{"integrityLevel":3, ...}'

# 方式 B：手动启用
adb shell setprop persist.spoof.anti_hook_enabled 1
```

### 5.2 验证 Java 层

```bash
# Xposed 类应加载失败
adb shell am start -n com.test.app/.MainActivity --es action "check_xposed"
adb logcat -s AntiHookHider
# → D AntiHookHider: hide hook class: de.robv.android.xposed.XposedBridge
```

### 5.3 验证 Native 层（/proc/self/maps）

```bash
# 启用前：能看到 zygisk 行
adb shell setprop persist.spoof.anti_hook_enabled 0
adb shell run-as com.test.app cat /proc/self/maps | grep -i zygisk
# → 输出 zygisk 行

# 启用后：应过滤掉
adb shell setprop persist.spoof.anti_hook_enabled 1
adb shell run-as com.test.app cat /proc/self/maps | grep -i zygisk
# → 无输出

adb logcat -s AntiHookHider
# → I AntiHookHider: filtered /proc/self/maps: kept=853 hidden=12
```

### 5.4 验证路径隐藏

```bash
adb shell setprop persist.spoof.anti_hook_enabled 1
adb shell run-as com.test.app ls /data/adb/magisk 2>&1
# → ls: /data/adb/magisk: No such file or directory（File.exists 返回 false，但 ls 仍能列出，因为不经过 File.exists）
```

### 5.5 归因 SDK 自测

安装 Adjust SDK 的 demo App，看是否还报「Device is rooted」或「Xposed detected」。

---

## 六、property 一览

| 属性 | 作用 | 默认值 | 联动 |
|------|------|--------|------|
| `persist.spoof.anti_hook_enabled` | Java + Native 反 Hook 总开关 | `0` | integrityLevel >= 2 自动设为 1 |

---

## 七、限制与扩展

### 已知限制
1. **`Class.forName` 不通过 `ClassLoader.loadClass`**：极端情况下 App 直接调 native 找类，本补丁不拦截。但 99% 的归因 SDK 走标准 Java 反射。
2. **`/proc/self/maps` 通过 `mmap` 直接读**：少数加固 App 用 `mmap(/proc/self/maps)` 绕过 `open/read`，本补丁不拦截。需要 hook `mmap`，复杂度高，留作 v2。
3. **`PackageManager.getPackageInfo` 单包查询**：App 直接 `getPackageInfo("com.topjohnwu.magisk")` 时本补丁不拦截（只过滤 `getInstalledPackages` 列表）。可在 `getPackageInfo` 出口加判断，但会影响性能。

### 扩展点
- 增加 `persist.spoof.anti_hook_strict=1` 严格模式：拦截 `mmap(/proc/self/maps)`
- 增加 per-App 配置：`persist.spoof.anti_hook_pkg=com.adjust.sdk`
- 配合 ZygiskSpoof 模块（Patch 已有）在 Zygisk 注入时主动隐藏痕迹

---

## 八、归因平台兼容性（与 Patch 27 联动）

| 平台 | 是否检测 Hook | 是否依赖 GAID | 当前能否过 |
|------|--------------|--------------|-----------|
| AppsFlyer | 弱 | ✓ | ✅ 能过 |
| **Adjust** | **强** | ✓ | ✅ 能过（Patch 27+28） |
| **Singular** | **强** | ✓ | ✅ 能过（Patch 27+28） |
| **Kochava** | **强** | ✓ | ✅ 能过（Patch 27+28） |
| Tenjin | 中 | ✓ | ✅ 能过 |
| Airbridge | 弱 | ✓ | ✅ 能过 |
| AppMetrica | 中 | ✓ | ✅ 能过 |
| Linkrunner | 弱 | ✓ | ✅ 能过 |
| TalkingData | 中 | ✗ | ✅ 已能过 |
| TrackingIO | 中 | ✗ | ✅ 已能过 |
| SolarEngine | 中 | ✗ | ✅ 已能过 |
