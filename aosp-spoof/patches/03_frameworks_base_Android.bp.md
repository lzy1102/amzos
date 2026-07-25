# 补丁 03：注册 AIDL 与 Manager 类到 framework 编译

## 目标文件
`frameworks/base/Android.bp`

## 定位
framework 模块（`java_library` 名为 `framework` 或 `framework-minus-apex`）的 `srcs` 列表，以及 AIDL 编译配置。

## 修改

### 1. 将 spoof 包的 Java 源码加入 framework srcs
在 `srcs` 的 `core/java/**/*.java` glob 已覆盖的情况下，新增的 `frameworks/base/core/java/android/spoof/` 下文件会自动被包含。若 Android.bp 使用显式列表，则手动添加：
```bp
"core/java/android/spoof/SpoofManager.java",
"core/java/android/spoof/SpoofConfig.java",
"core/java/android/spoof/SpoofOverride.java",
```

### 2. 注册 AIDL 文件
在 `aidl` 配置块（`aidl: { include: [...] }`）或 `srcs` 中加入：
```bp
"core/java/android/spoof/ISpoofManager.aidl",
```

若 framework 的 Android.bp 使用 `filegroup` 收集 AIDL，找到类似 `framework-aidl` 的 filegroup 添加该路径。

### 3. 确认 aidl 头文件导出
确保 `ISpoofManager.aidl` 生成的 Stub 对 `services` 模块可见（通常 framework AIDL 默认导出，无需额外配置）。

## 原因
- AIDL 需经编译系统生成 `ISpoofManager.java` Stub 与 Proxy，供 `SpoofManagerService`（extends Stub）和 `SpoofManager`（持有 Proxy）使用。
- `SpoofManager`/`SpoofConfig`/`SpoofOverride` 需进入 `framework.jar`，使系统 App 编译期（`platform_apis: true`）能引用这些 `@hide` 类。

## 验证
编译后检查 `out/.../framework.jar` 含 `android.spoof.SpoofManager` 类：
```bash
javap -classpath out/target/common/obj/JAVA_LIBRARIES/framework_intermediates/classes.jar android.spoof.SpoofManager
```
