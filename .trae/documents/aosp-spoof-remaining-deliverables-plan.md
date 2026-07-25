# AOSP 改机系统 — 剩余交付物实施计划

> 本计划承接已批准的总计划 `aosp-spoof-system-plan.md`，聚焦尚未完成的 3 个交付物。
> 已完成的 11 个文件（AIDL/Manager/Config/Override/Service/ShellCommand/JNI/profiles.json/5 个 SELinux 文件）无需改动，本计划在其基础上扩展。

---

## 一、现状盘点

### 已完成（11 个文件，位于 `aosp-spoof/`）
| 层 | 文件 | 状态 |
|----|------|------|
| API | `frameworks/base/core/java/android/spoof/ISpoofManager.aidl` | ✅ |
| API | `frameworks/base/core/java/android/spoof/SpoofManager.java` | ✅ |
| API | `frameworks/base/core/java/android/spoof/SpoofConfig.java` | ✅ |
| API | `frameworks/base/core/java/android/spoof/SpoofOverride.java` | ✅ |
| 服务 | `frameworks/base/services/core/java/com/android/server/spoof/SpoofManagerService.java` | ✅ |
| 服务 | `frameworks/base/services/core/java/com/android/server/spoof/SpoofShellCommand.java` | ✅ |
| Native | `frameworks/base/services/core/jni/spoof_jni.cpp` | ✅ |
| 数据 | `system/etc/spoof/profiles.json`（12 机型） | ✅ |
| SELinux | `spoof_server.te` / `spoof_file_contexts` / `spoof_property_contexts` / `spoof_property.te` / `privapp-permissions-com.android.spoofmanager.xml` | ✅ |

### 待完成（本计划范围）
1. **SpoofManager 系统 App**（`packages/apps/SpoofManager/`）— 7 项 UI 功能
2. **AOSP 现有文件修改补丁参考**（`patches/`）— 9 个修改点
3. **部署说明 README**（`aosp-spoof/README.md`）

### 关键约束（来自既有代码与用户偏好）
- App 通过 `SpoofManager.getInstance()` 获取服务（`ServiceManager.getService("spoof")`）。
- 可编辑 key 列表 = 服务端 `SPOOFED_KEYS`（30 项），App 端硬编码同一份列表（含中文显示名），避免改动已批准的 AIDL。
- App 是 AOSP 系统内置 App，**不能依赖 androidx/外部库**；用框架原生 `Theme.Material.Light` + `ListView`/`LinearLayout` 实现。
- 用户偏好：UI **明快简洁、浅色清新**（非深色）；日志必须落地（服务端已落地 `/persist/spoof/spoof.log`）。
- 代码语言：**Java**（与既有服务代码一致，Kotlin 需额外 stdlib 进镜像）。

---

## 二、交付物 1：SpoofManager 系统 App

### 2.1 目录结构
全部新建于 `aosp-spoof/packages/apps/SpoofManager/`：
```
packages/apps/SpoofManager/
├── Android.bp
├── AndroidManifest.xml
├── res/
│   ├── drawable/
│   │   ├── ic_launcher.xml          (vector, 简单盾牌图标)
│   │   └── ic_action_shuffle.xml    (随机图标 vector)
│   ├── layout/
│   │   ├── activity_main.xml        (Toolbar + ScrollView 参数列表 + 底部操作栏)
│   │   ├── item_param.xml           (单行：key名 + 真实值 + EditText改机值)
│   │   └── dialog_packages.xml      (备份时选包列表)
│   ├── menu/
│   │   └── main.xml                 (overflow: 状态/机型列表/关于)
│   └── values/
│       ├── strings.xml
│       ├── colors.xml               (浅色清新配色)
│       └── themes.xml               (Theme.Material.Light 派生)
└── src/
    └── com/android/spoofmanager/
        ├── MainActivity.java        (主界面 + 所有交互逻辑)
        ├── SpoofKeys.java           (30 项 key 定义 + 中文显示名)
        ├── SpoofHelper.java         (SpoofManager 包装 + 异步执行 + Toast)
        └── PackagePickerAdapter.java(已安装包列表适配器)
```

### 2.2 Android.bp
- `android_app`，`name: "SpoofManager"`
- `platform_apis: true`（用 `@hide` API `SpoofManager`）
- `privileged: true`（priv-app，配合 privapp-permissions）
- `certificate: "platform"`（platform 签名 → 获得 `MANAGE_SPOOF` 签名级权限 + `android.uid.system` sharedUserId）
- `srcs` = `src/**/*.java`
- `resource_dirs` = `res`
- `static_libs`：仅框架自带，无外部依赖

### 2.3 AndroidManifest.xml
- `package="com.android.spoofmanager"`
- `android:sharedUserId="android.uid.system"`（系统 UID，获得 system 身份）
- `android:process="system"`（与 system_server 同 UID 但独立进程，避免崩溃影响系统）
  - 实际上 `sharedUserId=android.uid.system` 已足够；不强制 `process="system"`，保持默认进程即可
- `android:theme="@style/Theme.Spoof"`（浅色）
- MainActivity：`android:label` = "改机管理"，`MAIN`/`LAUNCHER` intent-filter
- 权限声明：`MANAGE_SPOOF`、`READ_PRIVILEGED_PHONE_STATE`、`QUERY_ALL_PACKAGES`、`FOREGROUND_SERVICE`
  - 注意：privapp-permissions xml 已在 `system/sepolicy/private/` 声明白名单，Manifest 里只需 `<uses-permission>`

### 2.4 配色（colors.xml，浅色清新）
| 用途 | 颜色 | 说明 |
|------|------|------|
| 背景 | `#FAFAFA` | 米白，非纯白减刺眼 |
| 主色 | `#00897B` | 青绿（teal），清新 |
| 主色深 | `#00695C` | 状态栏/Toolbar |
| 强调 | `#26A69A` | 按钮 |
| 差异高亮 | `#FF9800` | 改机值与真实值不同时橙色标记 |
| 主文本 | `#212121` | 深灰 |
| 次文本 | `#757575` | 真实值/说明 |

### 2.5 themes.xml
```xml
<style name="Theme.Spoof" parent="@android:style/Theme.Material.Light.DarkActionBar">
    <item name="android:colorPrimary">@color/colorPrimary</item>
    <item name="android:colorPrimaryDark">@color/colorPrimaryDark</item>
    <item name="android:colorAccent">@color/colorAccent</item>
    <item name="android:windowBackground">@color/windowBackground</item>
</style>
```

### 2.6 activity_main.xml 布局
```
┌─ Toolbar (改机管理 / overflow菜单) ──────────────┐
├─ 状态卡片 (当前机型 profile · 覆盖项数 · 上次应用) ┤
├─ ScrollView > LinearLayout (动态生成 30 行参数) ──┤
│  每行 item_param.xml:                            │
│   [中文显示名]                    [差异标记●]     │
│   真实: xxxx                                      │
│   [EditText: 改机值]                              │
├─ 底部操作栏 (横向5按钮) ──────────────────────────┤
│  [应用] [随机] [备份] [还原] [重置]               │
└──────────────────────────────────────────────────┘
```

### 2.7 item_param.xml
- 垂直 LinearLayout：显示名 TextView（粗体）+ 真实值 TextView（灰色小字）+ EditText（改机值）
- EditText 预填：有覆盖填覆盖值，无覆盖填真实值（提示用户可编辑）
- 差异标记：当该 key 已有覆盖时，显示名右侧加橙色小圆点

### 2.8 SpoofKeys.java（30 项 key + 显示名）
硬编码与服务端 `SPOOFED_KEYS` 完全一致的列表，每项含：
- `key`（system property 名，如 `ro.product.model`）
- `label`（中文显示名，如 "型号"）
- `category`（分组：Build属性/序列号/标识符/网络/硬件/屏幕）

分组顺序：
1. **Build 属性**：ro.product.model(型号)、brand(品牌)、manufacturer(厂商)、device(设备代号)、name(产品名)
2. **构建信息**：ro.build.fingerprint(指纹)、display.id(显示ID)、description(描述)、id(构建ID)、tags(标签)、type(类型)、product(产品)
3. **硬件**：ro.boot.hardware、ro.hardware、ro.board.platform(平台)、ro.bootloader、ro.build.bootloader、ro.product.cpu.abi、ro.product.cpu.abilist
4. **序列号**：ro.serialno、ro.boot.serialno
5. **屏幕**：ro.sf.lcd_density(密度)
6. **动态标识**：persist.spoof.android_id(ANDROID_ID)、persist.spoof.imei(IMEI)、persist.spoof.imei2(IMEI2)、persist.spoof.meid(MEID)、persist.spoof.imsi(IMSI)、persist.spoof.iccid(ICCID)、persist.spoof.line1(本机号码)、persist.spoof.wifi_mac(WiFi MAC)

### 2.9 MainActivity.java 交互逻辑
- `onCreate`：`SpoofHelper.get()` 获取 SpoofManager（null 则显示"服务未运行"并禁用按钮）；`refresh()` 加载配置渲染参数行。
- `refresh()`：调 `getConfig()` 拿 `SpoofConfig`；遍历 `SpoofKeys.LIST`，对每行：真实值 = `getRealValue(key)`（空则显示从 `realSnapshot` 或 `SystemProperties.get`）；改机值 = `config.overrides.get(key)`。动态生成 `item_param.xml` 填入 ScrollView 的 LinearLayout。
- **应用**：遍历所有行读 EditText 值，与真实值对比，不同的调 `setOverride(key, value)`，相同的调 `clearOverride(key)`，最后 `apply(true)`。Toast 提示"已应用，部分属性需重启完全生效"。
- **随机**：弹 AlertDialog 单选 `listProfiles()`，选中后 `randomGenerate(profile)` → `refresh()` 刷新界面。Toast"已生成，点应用生效"。
- **备份**：弹自定义 dialog（dialog_packages.xml）含已安装包 `ListView`（多选 CheckBox）+ 输出路径 EditText（默认 `/sdcard/spoof_backup_<ts>.spoofpkg`）。确认后 `AsyncTask` 调 `backup(path, selectedPkgs)`，进度对话框，完成 Toast 大小。
- **还原**：用 `EditText` 输入 `.spoofpkg` 路径（系统 App 有权限直接读路径，不用 SAF）。确认后 `AsyncTask` 调 `restore(path)`，完成 Toast 结果 + `refresh()`。
- **重置**：`AlertDialog` 二次确认 → `reset()` → `refresh()`。Toast"已恢复真实参数"。
- overflow **状态**：AlertDialog 显示 profile/覆盖数/创建时间/应用时间（取自 getConfig）。
- overflow **机型列表**：AlertDialog 列出 `listProfiles()`。
- 所有耗时操作（apply/backup/restore/random）放后台线程（`AsyncTask` 或 `Executor`），避免 ANR；UI 操作回主线程。

### 2.10 SpoofHelper.java
- 单例持有 `SpoofManager` 实例（`getInstance()`）。
- `get()` 返回实例或 null。
- `applyAsync(Map edits, Callback)` 等异步封装。
- `toast(Context, String)` 工具。

### 2.11 PackagePickerAdapter.java
- 基于 `ArrayAdapter<PackageInfo>`，`getView` 显示 app icon + label + packageName + CheckBox。
- 维护 `Set<String> mSelected` 选中集合。
- `getSelected()` 返回选中包名列表。

---

## 三、交付物 2：AOSP 修改补丁参考

新建于 `aosp-spoof/patches/`，每个文件是一个 `.md` 文档，含「目标文件路径」「定位」「修改前/后代码片段」「原因」。用户 `repo sync` 后按文档手动应用。

### 3.1 `patches/01_SystemServer.md` — 注册服务（必须，最先）
- 目标：`frameworks/base/services/java/com/android/server/SystemServer.java`
- 定位：`startOtherServices()` 末尾（其他 `startService` 之后）
- 插入：`mSystemServiceManager.startService(SpoofManagerService.class);`
- 加 import：`import com.android.server.spoof.SpoofManagerService;`
- 原因：服务必须在 SystemServer 启动阶段注册到 ServiceManager，App/ADB 才能 `getService("spoof")`

### 3.2 `patches/02_Context.md` — SPOOF_SERVICE 常量
- 目标：`frameworks/base/core/java/android/content/Context.java`
- 插入：`public static final String SPOOF_SERVICE = "spoof";`（与其他 SERVICE 常量并列）
- 原因：`SpoofManager` 用 `@SystemService(Context.SPOOF_SERVICE)` 注解，需常量存在

### 3.3 `patches/03_frameworks_base_Android.bp.md` — AIDL 编译注册
- 目标：`frameworks/base/Android.bp`
- 在 `aidl: { include: [...] }` 或 `srcs` 的 AIDL 列表中加入 `core/java/android/spoof/ISpoofManager.aidl`
- 确保 `SpoofConfig.java`、`SpoofManager.java`、`SpoofOverride.java` 进入 `framework.jar`
- 原因：AIDL 需编译生成 Stub，Manager 类需进 framework 供 App 编译期可见

### 3.4 `patches/04_Build.md` — Build 属性拦截（核心）
- 目标：`frameworks/base/core/java/android/os/Build.java`
- 修改：静态字段初始化处（`MODEL = SystemProperties.get("ro.product.model")` 等），改为先查 `SpoofOverride.get("ro.product.model", original)`
- `getSerial()` 方法：返回 `SpoofOverride.get("ro.serialno", realSerial)`
- 涉及字段：MODEL/BRAND/MANUFACTURER/DEVICE/PRODUCT/HARDWARE/BOARD/BOOTLOADER/DISPLAY/ID/FINGERPRINT/TYPE/TAGS/CPU_ABI/CPU_ABI2/ABI_LIST
- 原因：App 读 `Build.MODEL` 是改机最核心入口

### 3.5 `patches/05_SystemProperties.md` — getprop 拦截
- 目标：`frameworks/base/core/java/android/os/SystemProperties.java`
- 修改：`get(String key, String def)` 系列方法，对白名单 key（ro.product.*/ro.build.*/ro.serialno/ro.hardware 等）先查 `SpoofOverride.get(key, null)`，命中返回
- 原因：覆盖 Java 层 getprop 调用（native getprop 由 buildinfo.sh + native update 保证）

### 3.6 `patches/06_SettingsProvider.md` — ANDROID_ID 拦截
- 目标：`frameworks/base/services/core/java/com/android/server/providers/SettingsProvider.java`
- 修改：`Secure` 表读取路径，对 `Settings.Secure.ANDROID_ID` 拦截，查 `SpoofOverride.get("persist.spoof.android_id", null)`，命中返回
- 原因：ANDROID_ID 是 App 识别设备最常用 ID

### 3.7 `patches/07_PhoneInterfaceManager.md` — IMEI/IMSI 拦截
- 目标：`frameworks/opt/telephony/src/java/com/android/internal/telephony/PhoneInterfaceManager.java`
- 修改：`getDeviceId`/`getImei`/`getMeid`/`getSubscriberId`/`getLine1Number`/`getIccSerialNumber` 方法入口查 SpoofOverride
- 原因：App 通过 TelephonyManager 读 IMEI

### 3.8 `patches/08_WifiInfo.md` — MAC 拦截
- 目标：`frameworks/opt/net/wifi/service/java/com/android/server/wifi/WifiInfo.java`
- 修改：`getMacAddress` 返回 `SpoofOverride.get("persist.spoof.wifi_mac", real)`
- 原因：WiFi MAC 改机

### 3.9 `patches/09_buildinfo_sh.md` — build.prop 生成期写入
- 目标：`build/make/tools/buildinfo.sh`
- 修改：脚本开头检测 `/persist/spoof/spoof_config.json` 存在则用 `grep`/`sed` 提取 overrides，对匹配的 ro.* key `echo` 覆盖默认值
- 原因：让首次 boot 的 build.prop 即带改机值，ro.* 只读属性无需运行时重写
- 注意：shell 解析 JSON 用简易 `grep -o '"ro.product.model": "[^"]*"'` 方式，不依赖 jq

### 3.10 `patches/10_services_core_Android.bp.md` — JNI 库编译
- 目标：`frameworks/base/services/core/jni/Android.bp`
- 注册 `cc_library_shared { name: "libspoof_jni", srcs: ["spoof_jni.cpp"], ... }`
- 并在 `services.core` 的 `jni_libs` 加入 `libspoof_jni`
- 原因：`SpoofManagerService` `System.loadLibrary("spoof_jni")` 需编译产物

---

## 四、交付物 3：部署说明 README

新建 `aosp-spoof/README.md`，内容：

1. **前置条件**：Linux 编译机（≥64GB RAM）、AOSP `android-14.0.0_r73` 已 `repo sync`、Pixel 驱动已解压
2. **目录映射表**：`aosp-spoof/<path>` → AOSP 源码根 `<path>` 一一对应（列全部新增文件的目标路径）
3. **部署步骤**：
   - Step 1：复制新增文件到 AOSP 树（`cp -r aosp-spoof/frameworks <aosp>/` 等）
   - Step 2：按 `patches/*.md` 手动修改 9 个现有文件
   - Step 3：SELinux 策略合并（`spoof_file_contexts` 内容追加到 `system/sepolicy/private/file_contexts`，`spoof_property_contexts` 追加到 `property_contexts`，`spoof_property.te` 追加到 `public/property.te`）
   - Step 4：`source build/envsetup.sh && lunch aosp_oriole-userdebug && make -j$(nproc)`
   - Step 5：`fastboot flashall -W` 刷机
4. **验证命令**：`adb shell getprop ro.product.model` / `adb shell cmd spoof status` / `adb shell cmd spoof random pixel_6`
5. **App 使用**：桌面"改机管理"图标 → 编辑/随机/应用/备份/还原/重置
6. **ADB 速查**：`cmd spoof get|set|random|apply|reset|backup|restore|list-profiles|status`
7. **日志**：`adb shell cat /persist/spoof/spoof.log`
8. **常见问题**：ro.* 不生效→重启；SELinux denied→查 logcat avc；App 闪退→检查 platform 签名与 sharedUserId

---

## 五、假设与决策
| 项 | 决策 | 理由 |
|----|------|------|
| App 语言 | Java | 与服务代码一致；Kotlin 需 stdlib 进镜像增加体积 |
| App UI 框架 | 原生 `Theme.Material.Light` + `ScrollView`/`LinearLayout` | 系统内置 App 不能依赖 androidx；30 行参数用非回收布局避免 EditText 焦点问题 |
| 可编辑 key 来源 | App 端硬编码 `SpoofKeys` 列表 | 不改动已批准的 AIDL；key 集合稳定 |
| App 进程 | 默认进程（不设 `process="system"`） | `sharedUserId=android.uid.system` 已提供足够权限；独立进程避免崩溃影响系统 |
| 补丁格式 | `.md` 文档含 before/after 片段 | 用户 `repo sync` 后手动应用，比 unified diff 更易读且不依赖具体行号 |
| 备份包路径选择 | 直接输入路径（非 SAF） | 系统 App 有直接文件读权限；SAF 在系统 App 中配置复杂 |
| 异步方式 | `AsyncTask`（Android 13 仍可用，系统 App 无限制） | 简单；无需引入 kotlinx |

---

## 六、验证步骤
1. **App 编译**：`make SpoofManager` 成功产出 APK 并内置 system image
2. **App 启动**：刷机后桌面有"改机管理"，打开显示 30 行参数（真实值正确显示）
3. **手动改机**：编辑 ro.product.model → 应用 → `adb shell getprop ro.product.model` 返回新值
4. **随机生成**：选 pixel_6 profile → 应用 → `cmd spoof status` 显示 profile=pixel_6
5. **备份/还原**：备份含某 App → factory reset → 还原 → App 数据与改机配置恢复
6. **重置**：点重置 → `cmd spoof get` 显示 no overrides
7. **浅色主题**：界面白底青绿主色，无深色块（符合用户偏好）
8. **补丁有效性**：按 patches/*.md 修改后全量编译通过，无 Java 编译错误

---

## 七、实施顺序
1. 先建 `packages/apps/SpoofManager/` 全部文件（交付物 1）
2. 再写 `patches/*.md` 10 个补丁文档（交付物 2）
3. 最后写 `README.md`（交付物 3）
4. 全部完成后汇总交付清单给用户
