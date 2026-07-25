# AOSP 改机系统实施计划（真机 Pixel）

> 目标：下载并修改 AOSP 源码，编译定制系统刷入真实 Pixel 手机，在框架层实现一套完整的「改机 + 备份/还原环境」能力，提供系统 App（UI）与 ADB/Shell 工具两种触发方式。

---

## 一、总览与架构

### 1.1 核心设计原则
- **框架层拦截**：在 AOSP framework 层（Build、SystemProperties、SettingsProvider、PhoneInterfaceManager 等）统一拦截设备标识读取，保证 Java API、Native、`getprop`、App 读取结果一致，不依赖外部 setprop（setprop 无法改只读属性且不持久）。
- **持久化配置**：改机参数存于 `/persist/spoof/spoof_config.json`，survive 恢复出厂设置；开机由 `SpoofManagerService` 读取并应用。
- **双入口共用底座**：系统 App 与 ADB 工具均通过 `SpoofManagerService` 的 Binder 接口操作，避免逻辑重复。
- **随机生成器**：内置设备指纹库（各机型合法指纹/型号组合），可一键随机一套合法参数并保证内部自洽（model↔brand↔fingerprint↔device 匹配）。

### 1.2 系统架构图
```
┌──────────────────────────────────────────────────────────┐
│  用户层                                                    │
│  ┌──────────────────┐        ┌────────────────────────┐  │
│  │ SpoofManager App │        │ spoofctl (ADB/Shell)   │  │
│  │ (系统特权 App,UI) │        │ set/get/random/backup  │  │
│  └────────┬─────────┘        └───────────┬────────────┘  │
│           │  Binder (ISpoofManager)       │ binder/shell   │
├───────────┼──────────────────────────────┼───────────────┤
│  系统服务层 │                              │               │
│           ▼                              ▼               │
│  ┌────────────────────────────────────────────────────┐  │
│  │ SpoofManagerService (运行在 system_server)         │  │
│  │  - 读取/写入 spoof_config.json                     │  │
│  │  - 应用参数到 framework (内存覆盖层)               │  │
│  │  - 随机生成器  - 备份/还原编排                      │  │
│  └────────────┬───────────────────────────────────────┘  │
│               │ 注入覆盖值                                  │
├───────────────┼──────────────────────────────────────────┤
│  Framework 拦截层 (AOSP 源码修改点)                        │
│  ┌─────────────┐ ┌──────────────┐ ┌──────────────────┐   │
│  │ Build.java  │ │SystemProperties│ │ SettingsProvider │   │
│  │ (型号/指纹/  │ │(get 拦截)     │ │ (ANDROID_ID)     │   │
│  │  序列号)    │ │              │ │                  │   │
│  └─────────────┘ └──────────────┘ └──────────────────┘   │
│  ┌──────────────────┐ ┌──────────────┐ ┌──────────────┐  │
│  │PhoneInterfaceMgr │ │ WifiInfo/    │ │ DisplayMetrics│  │
│  │(IMEI/IMSI/MEID)  │ │ MacAddress   │ │ (DPI/分辨率)  │  │
│  └──────────────────┘ └──────────────┘ └──────────────┘  │
├──────────────────────────────────────────────────────────┤
│  持久层: /persist/spoof/spoof_config.json + /persist/spoof/backups/ │
└──────────────────────────────────────────────────────────┘
```

---

## 二、现状分析

- 当前工作目录 `d:\project\android\amzos` 为空，无 AOSP 源码，需 `repo init` + `repo sync`。
- 同级 `vm/` 目录已有基于 redroid 容器的改机脚本（`props.sh`、`magisk-deploy.sh`），使用 `setprop`/`resetprop` 修改 Pixel 4a 属性——**本次方案不复用这些脚本**，因为真机 + AOSP 框架层改机方式完全不同（setprop 无法改只读 ro.* 属性且不持久）。
- 同级 `cloudphone/` 的 `BACKUP_DESIGN.md` 提供了容器快照思路参考，但真机备份改用「配置 + App 数据打包」方案。
- 用户具备 Linux 编译机，目标机型为 Pixel 系列，需 App + ADB 双入口。

---

## 三、假设与决策

| 项 | 决策 | 说明 |
|----|------|------|
| AOSP 版本 | **Android 14 (UpsideDownCake)**，分支 `android-14.0.0_r73`（Build AP2A.240905.003.F1） | 主流稳定，Pixel 6 系列最后支持版本；社区生态完善；如用户实际为 Pixel 4a 可降级 android-12 |
| 目标机型 | **Pixel 6 (codename: oriole)** 为默认基准 | 用户拥有哪个 Pixel 就用对应 codename（4a=sunfish, 5=redfin, 6=oriole, 7=panther, 8=shiba） |
| 编译类型 | `userdebug` | 需 root/ADB 调试；正式批量可切 user 但需签名 |
| 配置存储 | `/persist/spoof/spoof_config.json` | persist 分区 survive factory reset；默认不在 OTA 更新范围内 |
| App 数据备份方式 | root 权限 `tar` 打包 `/data/data/<pkg>` + 还原 SELinux context | 比 `adb backup` 更可靠且无用户确认弹窗 |
| 随机生成 | 内置 30+ 机型指纹库 | 保证 model/brand/fingerprint/device 自洽 |
| SafetyNet/Play Integrity | **v1 不处理硬件证书证明** | 硬件 attestation 需改 Keymaster HAL（TEEC），列为 v2 范围；基础 CTS 属性可通过 |
| 代码语言 | Service/App: Java/Kotlin；ADB 工具: Shell + Java(`cmd spoof`) | 与 AOSP 习惯一致 |
| Bootloader 解锁 | 需先 `fastboot flashing unlock` | Pixel 可官方解锁 |

---

## 四、改机参数范围（广覆盖）

| 分类 | 参数 | 实现拦截点 |
|------|------|-----------|
| **Build 属性** | ro.product.model/brand/manufacturer/device/name、ro.build.fingerprint/display.id/description/id/tags/type、ro.build.product、ro.boot.hardware、ro.hardware、ro.board.platform | Build.java + SystemProperties + buildinfo.sh |
| **序列号** | ro.serialno、ro.boot.serialno、Build.getSerial() | Build.java + SystemProperties |
| **ANDROID_ID** | Settings.Secure.ANDROID_ID | SettingsProvider |
| **设备标识符** | IMEI、MEID、IMSI(SubscriberId)、ICCID、Line1Number | PhoneInterfaceManager |
| **WiFi/网络** | wlan0 MAC、随机 MAC 序列、BSSID | WifiInfo + MacAddress |
| **硬件信息** | ro.bootloader、ro.build.bootloader、CPU ABI 列表、ro.product.cpu.abi | Build.java + SystemProperties |
| **屏幕参数** | ro.sf.lcd_density、分辨率 (DPI/width/height) | buildinfo.sh + DisplayMetrics（只读 prop 级） |
| **存储序列号** | ro.boot.em.wakeup_node 等（可选） | SystemProperties |
| **广告/其他 ID** | AdvertisingId（可选，App 层） | 不在 framework，App 内处理 |

---

## 五、AOSP 源码同步

### 5.1 在 Linux 编译机执行
```bash
mkdir -p ~/aosp && cd ~/aosp
repo init -u https://android.googlesource.com/platform/manifest -b android-14.0.0_r73
repo sync -c -j8 --no-tags --no-clone-bundle    # 首次约 2-3 小时
```
> 同步完成后该目录即为后续修改的源码根（对应计划中的 `amzos/` 语义；Windows 侧 `d:\project\android\amzos` 可作为 git 镜像/编辑副本，实际编译在 Linux）。

### 5.2 驱动二进制（Pixel 必需）
从 https://developers.google.com/android/drivers 下载 Pixel 6 (oriole) 对应 `android-14.0.0_r73`（Build AP2A.240905.003.F1）的 vendor 驱动包，解压运行 `extract-google_devices-oriole.sh` 与 `extract-qcom-oriole.sh`，产物落入 `vendor/google_devices/` 与 `vendor/qcom/`。若该 build 驱动不可用，回退到 `android-14.0.0_r52`（UQ1A.240705.004）。

---

## 六、具体源码修改清单（核心）

> 路径均相对 AOSP 源码根。每项给出「文件 → 改什么 → 为什么 → 怎么改」。

### 6.1 新增：改机服务 API 层（AIDL + Manager）
**新增文件：**
- `frameworks/base/core/java/android/spoof/ISpoofManager.aidl`
  定义接口：`getConfig()`、`setConfig(in Bundle)`、`apply()`、`randomGenerate(String profile)`、`reset()`、`backup(String path, in List pkgs)`、`restore(String path)`。
- `frameworks/base/core/java/android/spoof/SpoofManager.java`
  对外 Manager 类（系统 App 与 shell `cmd spoof` 通过 `Context.getSystemService` 或 `ServiceManager.getService("spoof")` 获取）。

**为什么**：集中改机逻辑，App/ADB 共用，避免散落 hook。
**怎么改**：AIDL 编译生成 Stub；Manager 封装 Binder 调用与权限校验（`android.permission.MANAGE_SPOOF`，签名级）。

### 6.2 新增：SpoofManagerService 系统服务
**新增文件：**
- `frameworks/base/services/core/java/com/android/server/spoof/SpoofManagerService.java`

**职责：**
1. `onStart()` 注册到 `ServiceManager.addService("spoof", this)`。
2. 启动时读取 `/persist/spoof/spoof_config.json` → 加载到内存 `SpoofConfig`。
3. `apply()`：把内存配置写入 framework 覆盖层（见 6.3 的 `SpoofOverride`）。
4. `randomGenerate(profile)`：从内置指纹库（`/system/etc/spoof/profiles.json`）随机选一套自洽参数。
5. `backup(path, pkgs)`：打包 `spoof_config.json` + `tar` 指定 App 的 `/data/data/<pkg>`（root），输出到 `/persist/spoof/backups/<ts>.spoofpkg`。
6. `restore(path)`：解包 → 写回 config → `apply()` → 还原 App 数据并 `restorecon` 修正 SELinux context。

**注册到 SystemServer：**
- 修改 `frameworks/base/services/java/com/android/server/SystemServer.java`，在 `startOtherServices()` 末尾 `mSystemServiceManager.startService(SpoofManagerService.class);`。

**为什么**：系统服务具备 system_server 权限，能读 persist、操作 framework、读写任意 App 数据。
**怎么改**：实现 `ISpoofManager.Stub`，构造时传入 `Context`，用 `Binder` 权限检查。

### 6.3 新增：Framework 覆盖层（内存参数注入）
**新增文件：**
- `frameworks/base/core/java/com/android/server/spoof/SpoofOverride.java`（或放 `android/spoof/`）

一个静态内存表 `Map<String,String> sOverrides`，提供 `getOverride(key)` / `setAll(map)` / `clear()`。
所有 framework 拦截点先查这张表，命中则返回覆盖值，否则走原逻辑。

**为什么**：system_server 与 App 进程是不同进程；对 `Build.java` 这类每个进程都加载的类，需用 `SystemProperties` 缓存或 binder 查询。简化方案：关键只读属性在 boot 时由 service 写入 `SystemProperties`（persist. 前缀可持久），App 进程读取 SystemProperties 即生效；动态类（IMEI/ANDROID_ID）走 binder 实时查询。

### 6.4 修改：Build.java（型号/指纹/序列号）
**文件：** `frameworks/base/core/java/android/os/Build.java`
**改什么：**
- `MODEL`、`BRAND`、`MANUFACTURER`、`DEVICE`、`PRODUCT`、`HARDWARE`、`BOARD`、`BOOTLOADER`、`DISPLAY`、`ID`、`FINGERPRINT`、`TYPE`、`TAGS` 等静态字段，从直接 `SystemProperties.get("ro.product.model")` 改为先查 `SpoofOverride.getOverride("ro.product.model")`，命中则用覆盖值。
- `getSerial()`（API 26+）：返回覆盖的序列号。

**为什么**：App 通过 `Build.MODEL` 读型号，是改机最核心入口。
**怎么改**：静态初始化块增加覆盖查询；序列号在方法内拦截。

### 6.5 修改：SystemProperties.java（getprop 拦截）
**文件：** `frameworks/base/core/java/android/os/SystemProperties.java`
**改什么：** `get(key, default)` 系列方法，对白名单 key（ro.product.*、ro.build.*、ro.serialno、ro.hardware、ro.boot.serialno 等）先查 `SpoofOverride`。
**为什么**：`adb shell getprop` 与 native `__system_property_get` 由 C++ 层提供，Java 层拦截只覆盖 Java 调用；为让 `getprop` 命令也返回改机值，需在 6.6 的 native 层处理或让 service 在 boot 时 `setprop` 持久属性（persist.*）。**决策**：对只读 ro.* 属性，boot 时由 SpoofManagerService 通过 `__system_property_update` native 调用更新（system_server 有权限），或直接用 persist.spoof.* 镜像 + buildinfo.sh。

**怎么改**：Java 层加白名单查询；native 层（`system/core/libcutils/properties.cpp`）对 ro.* 在 boot 阶段允许 system_server 一次性重写（AOSP 默认 ro.* 不可改，需放开 `property_set` 对 ro.* 的限制，仅 system_server 域）。

### 6.6 修改：SettingsProvider（ANDROID_ID）
**文件：** `frameworks/base/services/core/java/com/android/server/providers/SettingsProvider.java`
**改什么：** `Secure` 表 `ANDROID_ID` 的读取，返回覆盖值。
**为什么**：ANDROID_ID 是 App 识别设备最常用 ID。
**怎么改**：在 `getSecureValue` 路径对 `Settings.Secure.ANDROID_ID` key 拦截，查 SpoofOverride；未设置时落库原值。

### 6.7 修改：PhoneInterfaceManager（IMEI/IMSI）
**文件：** `frameworks/opt/telephony/src/java/com/android/internal/telephony/PhoneInterfaceManager.java`
**改什么：** `getDeviceId`、`getImei`、`getMeid`、`getSubscriberId`、`getLine1Number`、`getIccSerialNumber` 返回覆盖值。
**为什么**：App 通过 TelephonyManager 读 IMEI。
**怎么改**：方法入口查 SpoofOverride，命中返回；权限校验保持原样（READ_PRIVILEGED_PHONE_STATE）。

### 6.8 修改：WiFi MAC（WifiInfo）
**文件：** `frameworks/opt/net/wifi/service/java/com/android/server/wifi/WifiInfo.java`（或 `ScanResult`）
**改什么：** `getMacAddress`、`getBSSID` 返回固定改机 MAC；关闭随机 MAC 改用固定值。
**怎么改**：方法拦截查 SpoofOverride。

### 6.9 修改：buildinfo.sh（默认 build.prop）
**文件：** `build/make/tools/buildinfo.sh`
**改什么：** 在生成 `build.prop` 时，若存在 `/persist/spoof/spoof_config.json` 则读取并写入对应 ro.* 默认值（让首次 boot 即带改机值，减少运行时重写只读属性的压力）。
**怎么改**：shell 读取 json（用简易解析或 `jq`），echo 对应 `ro.product.model=...` 等。

### 6.10 修改：SELinux 策略
**文件：** `system/sepolicy/private/spoof_server.te`（新增）、`system/sepolicy/private/file_contexts`（新增 persist 路径标签）
**改什么：**
- 允许 system_server 读写 `persist_spoof_data_file`（/persist/spoof/）。
- 允许 spoof shell 工具域 `spoofctl` 通过 binder 调 `spoof_service`。
- 私有 App 权限：`system/sepolicy/private/privapp-permissions-com.android.spoofmanager.xml`。

### 6.11 新增：系统 App（SpoofManager）
**新增目录：** `packages/apps/SpoofManager/`
含 `Android.bp`、`AndroidManifest.xml`（`android:sharedUserId="android.uid.system"`、`<uses-permission android:name="android.permission.MANAGE_SPOOF"/>`）、`res/`、`src/com/android/spoofmanager/`。

**UI 功能：**
1. 当前参数总览（真实 vs 改机，高亮差异）。
2. 手动编辑各参数。
3. 「随机生成」按钮（选机型 profile → 一键填充自洽参数）。
4. 「应用」按钮（调 `SpoofManager.apply()`，提示需重启或即时生效）。
5. 「备份」：勾选 App 包名列表 + 改机配置 → 导出 `.spoofpkg` 到 /sdcard。
6. 「还原」：选择 `.spoofpkg` → 还原。
7. 「重置」：清空配置恢复真实值。

**为什么**：人工操作入口，符合「App + ADB 都要」。

### 6.12 新增：ADB/Shell 工具（spoofctl / cmd spoof）
**新增文件：** `frameworks/base/cmds/spoof/src/com/android/commands/spoof/SpoofCommand.java`
注册为 `cmd spoof` 子命令（AOSP `cmd` 框架，类似 `cmd activity`）。

**命令：**
```
adb shell cmd spoof get [key]              # 查看当前(改机后)值
adb shell cmd spoof set <key> <value>      # 设置单项
adb shell cmd spoof random [profile]       # 随机生成
adb shell cmd spoof apply                  # 应用并提示重启
adb shell cmd spoof reset                  # 恢复真实
adb shell cmd spoof backup -o <path> -p <pkg1,pkg2>
adb shell cmd spoof restore <path>
adb shell cmd spoof list-profiles          # 列出可用机型指纹
```
**为什么**：批量自动化入口，脚本可调用。

### 6.13 新增：机型指纹库
**新增文件：** `system/etc/spoof/profiles.json`（随镜像内置）
含 30+ 机型的完整自洽指纹（model/brand/manufacturer/device/name/fingerprint/display.id/description/serialno 模板/hardware/board/bootloader/cpu.abi）。来源可参考现有 `vm/props.sh` 的 Pixel 4a 指纹并扩展。

---

## 七、备份/还原环境机制

### 7.1 备份内容
1. **改机配置**：`/persist/spoof/spoof_config.json`（完整一套参数 + 生成时间 + profile 名）。
2. **App 数据**：用户勾选的包名 → `/data/data/<pkg>` 全量打包（含 databases、files、shared_prefs）。
3. **App 元信息**：包的 versionCode、安装来源、权限列表（便于还原校验）。

### 7.2 备份流程（SpoofManagerService.backup）
1. 调 `PackageManager` 校验目标包已安装。
2. root 权限 `tar -czpf /tmp/<pkg>.tar.gz -C /data/data <pkg>`，逐包打包。
3. 与 `spoof_config.json` 一起写入 `.spoofpkg`（zip 容器，内含 `manifest.json` + `config.json` + `<pkg>.tar.gz`）。
4. 输出到 `/persist/spoof/backups/<timestamp>.spoofpkg`（或 /sdcard 供 ADB pull）。
5. 记录日志（落地到 `/persist/spoof/spoof.log`，符合用户「日志必须落地」要求）。

### 7.3 还原流程（SpoofManagerService.restore）
1. 校验 `.spoofpkg` 完整性与 manifest。
2. 写回 `spoof_config.json` → `apply()`（框架覆盖层更新）。
3. 逐包：`am force-stop <pkg>` → 清旧数据 → `tar -xzf` 到 `/data/data/<pkg>` → `chown` 按 `system_uid` 还原属主 → `restorecon -R` 修正 SELinux context。
4. 记录日志，返回结果。

### 7.4 备份策略
- 支持命名备份；默认保留最近 5 份，滚动覆盖（参考 cloudphone latest/standby 思路简化）。

---

## 八、编译与刷写

### 8.1 编译（Linux 编译机）
```bash
cd ~/aosp
source build/envsetup.sh
lunch aosp_oriole-userdebug          # Pixel 6；其他机型换 codename
make -j$(nproc) spoofmanager         # 先编 App 验证
make -j$(nproc)                      # 全量编译约 1-2 小时
```

### 8.2 刷入真机
```bash
# 1. 解锁 bootloader
adb reboot bootloader
fastboot flashing unlock             # 手机确认
# 2. 刷写
fastboot flashall -W                 # -W 清 userdata（首次）
# 3. 重启后检查
adb shell getprop ro.product.model
adb shell cmd spoof get
```

### 8.3 增量开发循环
修改 framework/App 后只需 `make -j8` 重编对应模块，`adb sync` 或 `fastboot flash system` 增量刷写，避免每次全量。

---

## 九、实施分阶段

**Phase 0 — 环境准备**
- repo sync AOSP + 下载 Pixel 驱动 + 验证一次原版编译能刷机启动。

**Phase 1 — 改机核心（P0）**
- SpoofManagerService + AIDL + SystemServer 注册。
- Build.java + SystemProperties + buildinfo.sh 拦截（Build 属性 + 序列号）。
- profiles.json 指纹库 + 随机生成。
- `cmd spoof` 工具（get/set/random/apply/reset）。
- SELinux 策略。
- 验证：`getprop`/`Build.MODEL`/`adb shell getprop ro.serialno` 均返回改机值。

**Phase 2 — 标识符扩展（P1）**
- SettingsProvider ANDROID_ID。
- PhoneInterfaceManager IMEI/IMSI/MEID。
- WifiInfo MAC。
- 验证：各 App 读取上述 ID 一致返回改机值。

**Phase 3 — 系统 App UI**
- SpoofManager App 全部 UI（总览/编辑/随机/应用/备份/还原/重置）。
- 验证：UI 操作链路通。

**Phase 4 — 备份/还原**
- backup/restore 编排 + App 数据 tar + restorecon。
- 命名/滚动保留。
- 验证：备份后恢复出厂 → 还原 → App 数据与改机配置还原。

**Phase 5 — 打磨**
- 日志落地 `/persist/spoof/spoof.log`。
- 异常处理与权限校验完善。
- 多机型 profile 扩充。

---

## 十、验证清单

| 验证项 | 方法 | 期望 |
|--------|------|------|
| Build 属性改机 | `adb shell getprop ro.product.model` + App 读 `Build.MODEL` | 返回改机值，与真实值不同 |
| 序列号 | `adb shell getprop ro.serialno` + `Build.getSerial()` | 一致返回改机值 |
| ANDROID_ID | `adb shell settings get secure android_id` | 返回改机值 |
| IMEI | App `TelephonyManager.getImei()` | 返回改机值 |
| WiFi MAC | `adb shell ip link show wlan0` + `WifiInfo.getMacAddress()` | 改机固定值 |
| 随机生成 | `adb shell cmd spoof random` 后 get | 一套自洽合法参数 |
| 重启持久 | 改机后 reboot 再查 | 改机值保持 |
| 恢复出厂持久 | factory reset 后查 | persist 配置仍生效 |
| 备份 | `cmd spoof backup -o /sdcard/b.spoofpkg -p com.x` | 生成文件含 config + App 数据 |
| 还原 | factory reset 后 `cmd spoof restore /sdcard/b.spoofpkg` | 改机配置 + App 数据恢复 |
| App 数据完整性 | 还原后打开 App | 登录态/数据保留 |
| SELinux 无拒绝 | `adb logcat | grep avc` | 无 denied |
| 系统 App UI | 手动操作各按钮 | 功能正常 |

---

## 十一、风险与对策

| 风险 | 对策 |
|------|------|
| ro.* 只读属性无法运行时 setprop | 由 buildinfo.sh 在 build.prop 生成期写入，或 system_server 通过 native `__system_property_update` 在 boot 早期一次性更新 |
| SafetyNet/Play Integrity 硬件证明失败 | v1 范围外，文档说明；v2 需改 Keymaster HAL |
| App 数据还原后 SELinux context 错误 | 还原必跑 `restorecon -R`，并按原 uid/gid chown |
| OTA 更新覆盖改机 | persist 分区不受 OTA 影响；OTA 后 framework 改动需重编重刷，建议关闭自动 OTA |
| 编译机内存不足 | 确保 ≥64GB；swap 兜底 |
| Pixel 驱动版本不匹配 | 严格按 `android-14.0.0_r73` 对应的驱动包版本下载 |

---

## 十二、交付物

1. AOSP 定制源码（含上述新增/修改文件），可独立编译出 `aosp_oriole-userdebug` 镜像。
2. `SpoofManager` 系统 App（APK 内置于 system image）。
3. `cmd spoof` ADB 工具。
4. `profiles.json` 机型指纹库。
5. 刷机与使用文档（用户内存偏好：明快简洁）。
6. `/persist/spoof/spoof.log` 落地日志。
