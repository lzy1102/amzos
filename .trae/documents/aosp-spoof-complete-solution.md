# AOSP 改机系统 �?完整方案文档

> **目标**：基�?AOSP 源码定制，在真实 Pixel 手机上实现一套完整的「改�?+ 备份/还原环境」能力，提供系统 App（UI）与 ADB/Shell 工具两种触发方式�?>
> **本文档为唯一权威方案**，整合并替代此前分散的系统计划、剩余交付物计划、实施计划三份文档�?
---

## 目录

1. [项目概述](#一项目概述)
2. [系统架构](#二系统架�?
3. [改机参数范围](#三改机参数范�?5-�?
4. [参数详解�?App 检测重点](#四参数详解与-app-检测重�?
5. [源码修改方案](#五源码修改方�?
6. [备份/还原机制](#六备份还原机�?
7. [系统 App 设计](#七系�?app-设计spoofmanager)
8. [ADB/Shell 工具](#八adbshell-工具cmd-spoof)
9. [PC 端管理（HTTP API）](#九pc-端管理http-api)
10. [传感器数据模拟（反风控增强）](#十传感器数据模拟反风控增�?
11. [FLAG_SECURE 禁用（scrcpy 投屏支持）](#十一flag_secure-禁用scrcpy-投屏支持)
12. [SELinux 策略](#十二selinux-策略)
13. [编译与刷机](#十三编译与刷�?
14. [验证方案](#十四验证方案)
15. [风险与对策](#十五风险与对�?
16. [实施阶段规划](#十六实施阶段规划)
17. [假设与决策](#十七假设与决�?
18. [跨版本伪装能力与限制](#十八跨版本伪装能力与限制)
19. [交付物清单](#十九交付物清单)

---

## 一、项目概�?
### 1.1 核心能力

| 能力 | 说明 |
|------|------|
| 设备参数改机 | 覆盖 30 项设备标识（Build 属性、序列号、ANDROID_ID、IMEI/IMSI、WiFi MAC、硬件信息、屏幕参数） |
| 配置持久�?| 改机配置存于 `/persist/spoof/`，survive 重启与恢复出厂设�?|
| 环境备份 | 改机配置 + 指定 App 数据打包导出 `.spoofpkg` |
| 环境还原 | �?`.spoofpkg` 恢复改机配置�?App 数据（含 SELinux context 修复�?|
| 随机生成 | 内置 135 机型指纹库（36 品牌），一键生成自洽的改机参数 |
| 双入�?| 系统特权 App（UI 操作�? `cmd spoof`（ADB/脚本自动化） |

### 1.2 技术路�?
- **框架层拦�?*（非 setprop）：�?AOSP framework 层（Build.java、SystemProperties、SettingsProvider、PhoneInterfaceManager 等）统一拦截设备标识读取，保�?Java API、Native、`getprop`、App 读取结果一致�?- **持久化配�?*：改机参数存�?`/persist/spoof/spoof_config.json`，开机由 `SpoofManagerService` 读取并应用到内存覆盖层�?- **双入口共用底�?*：系�?App �?ADB 工具均通过 `SpoofManagerService` �?Binder 接口操作，避免逻辑重复�?
### 1.3 适用场景

- 设备测试/开发场景的设备身份隔离
- App 兼容性测试的多机型模�?- 不适用于绕�?SafetyNet / Play Integrity 硬件证书证明（需�?Keymaster HAL，列�?v2 范围�?
---

## 二、系统架�?
### 2.1 架构�?
```
┌──────────────────────────────────────────────────────────�?�? 用户�?                                                   �?�? ┌──────────────────�?       ┌────────────────────────�? �?�? �?SpoofManager App �?       �?cmd spoof (ADB/Shell)  �? �?�? �?(系统特权 App,UI) �?       �?set/get/random/backup  �? �?�? └────────┬─────────�?       └───────────┬────────────�? �?�?          �? Binder (ISpoofManager)       �?binder/shell   �?├───────────┼──────────────────────────────┼───────────────�?�? 系统服务�?�?                             �?              �?�?          �?                             �?              �?�? ┌────────────────────────────────────────────────────�? �?�? �?SpoofManagerService (运行�?system_server)         �? �?�? �? - 读取/写入 spoof_config.json                     �? �?�? �? - 应用参数�?framework (内存覆盖�?SpoofOverride)  �? �?�? �? - 随机生成�? - 备份/还原编排                      �? �?�? �? - native ro.* 更新 (libspoof_jni)                 �? �?�? └────────────┬───────────────────────────────────────�? �?�?              �?注入覆盖�?                                 �?├───────────────┼──────────────────────────────────────────�?�? Framework 拦截�?(AOSP 源码修改点，15 个补�?              �?�? ┌─────────────�?┌──────────────�?┌──────────────────�?  �?�? �?Build.java  �?│SystemProperties�?�?SettingsProvider �?  �?�? �?(Build/CPU/ �?�?get 拦截)     �?�?(ANDROID_ID)     �?  �?�? �? 序列�?设备ID)�?�?             �?�?                 �?  �?�? └─────────────�?└──────────────�?└──────────────────�?  �?�? ┌──────────────────�?┌──────────────�?┌──────────────�? �?�? │PhoneInterfaceMgr �?�?WifiInfo     �?│BluetoothAdapter�?�?�? �?IMEI/SIM/网络环境)�?�?MAC/SSID/BSSID)�?�?MAC/名称)   �? �?�? └──────────────────�?└──────────────�?└──────────────�? �?�? ┌──────────────────�?┌──────────────────────────────�?  �?�? │LocationManager   �?│BatteryManager/ActivityManager �?  �?�? �?GPS 经纬�?      �?│SensorManager/WindowManager    �?  �?�? └──────────────────�?└──────────────────────────────�?  �?├──────────────────────────────────────────────────────────�?�? 持久�?                                                   �?�? /persist/spoof/spoof_config.json  (改机配置)              �?�? /persist/spoof/spoof.log          (操作日志)              �?�? /persist/spoof/backups/           (备份�?                �?�? /system/etc/spoof/profiles.json   (机型指纹库，随镜像内�? �?└──────────────────────────────────────────────────────────�?```

### 2.2 核心组件

| 组件 | 位置 | 职责 |
|------|------|------|
| `ISpoofManager.aidl` | `frameworks/base/core/java/android/spoof/` | Binder 接口定义 |
| `SpoofManager.java` | 同上 | 对外 Manager 类，封装 Binder 调用与权限校�?|
| `SpoofConfig.java` | 同上 | Parcelable 配置数据�?|
| `SpoofOverride.java` | 同上 | 静态内存覆盖表，framework 拦截点查�?|
| `SpoofManagerService.java` | `frameworks/base/services/core/java/com/android/server/spoof/` | 核心系统服务 |
| `SpoofShellCommand.java` | 同上 | `cmd spoof` 命令路由 |
| `spoof_jni.cpp` | `frameworks/base/services/core/jni/` | native 属性更新（ro.* 等） |

### 2.3 工作流程

**开机应用流�?*�?1. SystemServer 启动 �?注册 `SpoofManagerService`
2. 服务读取 `/persist/spoof/spoof_config.json` �?加载�?`SpoofConfig`
3. 调用 `apply()` �?`SpoofOverride.setAll(overrides)` 注入内存覆盖�?4. native 调用 `__system_property_set` 更新可写属性（persist.* 镜像�?5. `buildinfo.sh` �?build.prop 生成期注�?ro.* 默认值（需重启生效�?
**运行时改机流�?*�?1. App/ADB 调用 `setOverride(key, value)` �?更新 `SpoofOverride` 内存�?2. 调用 `apply(true)` �?持久化到 `spoof_config.json` + native 更新
3. framework 拦截点（Build.java 等）下次读取时返回覆盖�?4. ro.* 属性需重启手机，buildinfo.sh 在启动期写入 build.prop

---

## 三、改机参数范围（75 项）

| 分类 | 项数 | 参数 | 拦截�?|
|------|------|------|--------|
| **Build 属�?* | 6 | ro.product.model / brand / manufacturer / device / name / board | Build.java + SystemProperties + buildinfo.sh |
| **构建信息** | 13 | ro.build.fingerprint / display.id / description / id / tags / type / product / user / host / date.utc / version.codename / version.incremental / version.release / version.sdk | Build.java + SystemProperties + buildinfo.sh |
| **bootimage** | 1 | ro.bootimage.build.date.utc | buildinfo.sh + SystemProperties |
| **硬件信息** | 4 | ro.boot.hardware / ro.hardware / ro.bootloader / ro.build.bootloader | Build.java + SystemProperties |
| **CPU 架构** | 7 | ro.product.cpu.abi / abilist / abilist32 / abilist64 / arm64_features / arm64_variant / arm_features / arm_variant | Build.java + SystemProperties |
| **序列�?* | 2 | ro.serialno / ro.boot.serialno | Build.java + SystemProperties |
| **设备 ID** | 1 | Build.getID() | Build.java |
| **屏幕参数** | 2 | ro.sf.lcd_density / screen_layout_size | buildinfo.sh + SystemProperties + ConfigurationManager |
| **SIM �?* | 6 | simcountryiso / simoperator / simoperatorname / simserialnumber / simstate / subscriberid(IMSI) | TelephonyManager �?PhoneInterfaceManager |
| **网络环境** | 10 | networkclass / networkcountryiso / networkoperator / networkoperatorname / networktype / networktypename / phonetype / cid / lac / mcc+mnc | TelephonyManager �?PhoneInterfaceManager + ServiceState |
| **电话标识** | 4 | imei / imei2 / meid / line1number | PhoneInterfaceManager |
| **WiFi** | 3 | macaddress / ssid / bssid | WifiInfo + WifiManager |
| **蓝牙** | 2 | btmacaddress / btname | BluetoothAdapter |
| **位置** | 2 | latitude / longitude | LocationManager + Location 对象 |
| **ANDROID_ID** | 1 | android_id | SettingsProvider |
| **广告标识** | 2 | gaid (Google Advertising ID) / adid (Amazon Advertising ID) | GoogleApiService + Amazon AdId SDK（需 Hook�?|
| **硬件特征/反检�?* | 9 | batteryInfo / memoryInfo / dataBlockInfo / bootTime / sensors / rotation / mock_location / kernel_qemu / vm_native_bridge / zygote | BatteryManager / ActivityManager / SensorManager / WindowManager / LocationManager / SystemProperties |

> 动态标识（SIM/网络/WiFi/蓝牙/位置/广告 ID/ANDROID_ID）通过 `persist.spoof.*` 属性镜像存储，运行时实时拦截返回�?> 硬件特征类参数通过对应 Manager �?getXxx() 拦截返回�?
### 3.1 机型指纹库（135 机型 / 36 品牌�?
机型指纹库位�?`system/etc/spoof/profiles.json`，随镜像内置。改机时�?`SpoofManagerService` 按机型加载，保证 model/brand/device/board/fingerprint/传感器等全套参数自洽，避免被 App 风控识别为改机�?
#### 3.1.1 数据来源

| 来源 | 适用机型 | 可靠�?| 说明 |
|------|---------|--------|------|
| AOSP 源码 + 真机采集 | 5 �?Pixel（pixel_6 / pixel_7 / pixel_7_pro / pixel_5 / pixel_4a�?| ⭐⭐⭐⭐�?| source 已迁移至 AOSP `android-14.0.0_r73`（migration target，build props pending re-collection from real device）；传感器等来自设备树与真机 `getprop` / `dumpsys sensorservice` 实测；build props（fingerprint/version_sdk/version_release）将在真机刷入 AOSP 14 后重新采集 |
| MongoDB 真机数据集（旗舰�?| Samsung S22（r0s）、Samsung S23（dm1q）、Xiaomi 13（fuxi）、OnePlus 11（OP594DL1�?| ⭐⭐⭐⭐�?| 来自 MongoDB `cloudmobile.newdi` �?59941 台真机采集数据集，含真实 fingerprint / build 属�?/ 传感器列�?/ 电池内存 / 屏幕规格 |
| MongoDB 真机数据集（主流�?| 77 个主流机型覆�?20 个品�?| ⭐⭐⭐⭐�?| 同上数据集，每品牌�?top 4 热门机型，含 Samsung/Xiaomi/Redmi/OnePlus/Motorola/OPPO/vivo/HUAWEI/HONOR/Google/realme/TECNO/Infinix/POCO/Nokia/Sony/LG/Asus/iQOO/Nothing |
| MongoDB 真机数据集（二线�?| 48 个二线机型覆�?16 个品�?| ⭐⭐⭐⭐�?| 同上数据集，每品牌�?top 3 热门机型，含 ZTE/itel/Cubot/TCL/nubia/Lenovo/BLU/UMIDIGI/Blackview/Doogee/Amazon/Ulefone/Oukitel/Black Shark/Wiko/Hisense，增�?改机指纹多样性，降低被识别为热门机型模板的概率 |
| 社区公开 build.prop | Xiaomi 14（houji�?| ⭐⭐�?| 来自开发者社区公开 build.prop dump，`source=community_collected` 标记，待真机校准 |

> ⚠️ 真机采集�?fingerprint / build.user / build.host / build.date.utc / sensors_info �?*真实�?*，可直接使用�?> ⚠️ `battery_info` 原�?MongoDB 仅含 level/scale/status/health 等运行时字段（�?3915 为采集脚本固定值，非真实容量�?*。**battery.capacity_mah 已全量校准**：87 个主流机型用知识库官方规格值；48 个二线机型�?7 个 WebSearch 确认（GSMArena/gsmchoice/官方/电商规格页）+ 31 个基于品牌规律的合理推测值，校准来源标记�?`battery.capacity_source` 字段（verified/estimated）�?screen.lcd_density 从 `display_info` 第 3 字段解析，为真实 DPI 值，无需校准�?> ⚠️ Xiaomi 14 数据库未采集到，仍为社区推测值，待真机校准后升级�?real_device_collected�?
#### 3.1.2 机型清单

135 个机型完整列表见 `profiles-database.json`。以下为品牌分布汇总（36 品牌）：

| 品牌 | 机型�?| 代表机型 |
|------|--------|---------|
| Google | 8 | Pixel 3/4/4 XL/4a/5/6/7/7 Pro |
| Samsung | 6 | S22 (r0s) / S23 (dm1q) / A21s / A32 / A51 / A71 |
| Xiaomi | 6 | 13 (fuxi) / 14 (houji) / Mi 9T / Mi A3 / Redmi Note 8 / Note 8T |
| OnePlus | 5 | 11 (OP594DL1) / Nord / IV2201 / DN2101 / DN2103 |
| Redmi | 4 | Note 8 Pro / Note 10 Pro (sweet) / Spes / Sweet |
| Motorola | 4 | moto g(20) / g22 / g(60) / g(9) play |
| OPPO | 4 | CPH2205 / CPH2239 / CPH2365 / CPH2333 |
| vivo | 4 | V2109 / V2110 / V2027 / V2050 |
| HUAWEI | 4 | STK-LX3 / JNY-LX1 / VOG-L29 / JNY-LX2 |
| HONOR | 4 | RMO-NX3 / TFY-LX3 / CMA-LX3 / RMO-NX1 |
| realme | 4 | RMX3085 / RMX3760 / RMX3363 / RMX2001 |
| TECNO | 4 | KI7 / KI5k / BG6 / KJ6 |
| Infinix | 4 | X6528 / X6525 / X6831 / X669 |
| POCO | 4 | M2102J20SG (vayu) / 2207117BPG (rosemary) / 2201116PG (veux) / M2007J20CG (surya) |
| Nokia | 4 | C32 / X100 / G310 5G / 5.3 |
| Sony | 4 | J9110 / XQ-AT51 / XQ-BC72 / XQ-BC52 |
| LG | 4 | LM-V600 / LM-G900 / LM-K510 / LM-G820 |
| Asus | 4 | ASUS_I005DA / I006D / Z01QD / X00TD |
| iQOO | 4 | I2011 / I2018 / I2202 / I1927 |
| ZTE | 3 | 8050 (P606F08) / Blade A54 (P963F64) / 7060 (P606F07) |
| itel | 3 | S665L / A665L / S666LN |
| Cubot | 3 | P80 / X70 / KINGKONG 9 |
| TCL | 3 | T612B (Ladybird_Pro) / 6125F (HONG_KONG) / T610E (Model_3) |
| nubia | 3 | Z2352N (P820F03) / NX709J / NX679J |
| Lenovo | 3 | TB-X306X / TB-X306F / TB128FU |
| BLU | 3 | G63 / BOLD K10 / B1550VL |
| UMIDIGI | 3 | BISON / BISON_R / A11 Pro Max |
| Blackview | 3 | BV9300 Pro / BV8800 / A52 Pro |
| Doogee | 3 | S100 (M22) / V20 / S110 (M22P) |
| Amazon | 3 | KFONWI (onyx) / KFTRWI (trona) / KFTUWI (tungsten) |
| Ulefone | 3 | Note 16 Pro / Armor 22 / Armor 21 |
| Oukitel | 3 | C35 / C36 / C32 |
| Black Shark | 3 | PRS-H0 (penrose) / KTUS-H0 (katyusha) / KSR-H0 (kaiser-os) |
| Wiko | 3 | W-V770 / T50 (W-P861) / T10 (W-V673) |
| Hisense | 3 | V40s / Infinity H50 / U50 |
| Nothing | 2 | A063 (Spacewar) / A065 (Pong) |

#### 3.1.3 每个机型条目包含的字�?
- `build`：model / brand / manufacturer / device / name / board�? �?Build 属性）
- `hardware`：boot_hardware / hardware / bootloader / bootloader_build�? 项硬件信息）
- `cpu`：abi / abilist / abilist32 / abilist64 / arm64_features / arm64_variant / arm_features / arm_variant�? �?CPU 架构�?- `build_info`：fingerprint / display_id / description / id / tags / type / product / user / host / date_utc / version_codename / version_incremental / version_release / version_sdk�?3+1 项构建信息）
- `screen`：lcd_density / layout_size�? 项屏幕参数）
- `hardware_features`：battery（电�?温度/技术）/ memory（总量�? data_block（存储大小）/ sensors�?5-16 个传感器，含加速度/陀螺仪/磁力/光线/距离/压力/方向/旋转矢量等）
- `wifi_oui`：WiFi MAC OUI 前缀（设备厂商识别）
- `tac_codes`：IMEI TAC 码（2 �?机型，用于生成合�?IMEI�?
#### 3.1.4 �?Pixel 机型校准建议

拿到目标机型真机后，执行以下命令采集真实参数并覆�?`profiles.json` 对应条目�?
```bash
# Build 属�?+ 硬件信息（一次性导出全�?ro.* 属性）
adb shell getprop > device_getprop.txt

# 传感器列表（�?vendor / name / type�?adb shell dumpsys sensorservice | grep -E "^[[:space:]]+0x" > device_sensors.txt

# 屏幕密度
adb shell wm density
adb shell getprop ro.sf.lcd_density

# 内存与存�?adb shell cat /proc/meminfo | head -1
adb shell df /data

# 电池信息
adb shell dumpsys battery
```

将采集结果填�?`profiles.json` 对应字段，并�?`source` 字段�?`community_collected` 改为 `real_device_verified`，校准后的条目可作为正式库使用�?
---

## 四、参数详解与 App 检测重�?
### 4.1 参数详解�?5 项分类说明）

#### 4.1.1 Build 属性（6 项）�?设备身份�?
| 参数 | 含义 | 示例 |
|------|------|------|
| ro.product.model | 机型型号 | Pixel 6 |
| ro.product.brand | 品牌 | google |
| ro.product.manufacturer | 制造商 | Google |
| ro.product.device | 设备代号 | oriole |
| ro.product.name | 产品�?| oriole |
| ro.product.board | 主板代号 | oriole |

App 通过 `Build.MODEL` 等读取，判断设备型号�? 项必�?*互相自洽**（Pixel 6 �?brand=google、device=oriole），否则被识别为改机�?
#### 4.1.2 构建信息�?3 项）�?系统版本指纹

| 参数 | 含义 | 示例 |
|------|------|------|
| ro.build.fingerprint | 系统指纹（最关键�?| google/oriole/oriole:13/TQ3A.230805.001/10316531:user/release-keys |
| ro.build.display.id | 显示版本�?| TQ3A.230805.001 |
| ro.build.description | 构建描述 | oriole-user 13 TQ3A.230805.001 10316531 release-keys |
| ro.build.id | 构建 ID | TQ3A.230805.001 |
| ro.build.tags | 构建标签 | release-keys（非此�?非正式版�?|
| ro.build.type | 构建类型 | user（userdebug 会被识别为开发版�?|
| ro.build.product | 构建产品 | oriole |
| ro.build.user | 构建用户 | android-build |
| ro.build.host | 构建主机 | abfarm-us-west1-c-0010 |
| ro.build.date.utc | 构建日期(UTC) | 1691491200 |
| ro.build.version.codename | 版本代号 | REL |
| ro.build.version.incremental | 版本增量 | 10316531 |
| ro.build.version.release | Android 版本 | 13 |
| ro.build.version.sdk | SDK 版本 | 33 |

`fingerprint` �?*最关键**的检测项，App 用它判断系统是否原版。`tags` 必须�?`release-keys`、`type` 必须�?`user`，否则被识别�?root/开发版�?
#### 4.1.3 bootimage�? 项）

| 参数 | 含义 |
|------|------|
| ro.bootimage.build.date.utc | 内核镜像构建日期 |

�?`ro.build.date.utc` 配合校验，不一�?改机�?
#### 4.1.4 硬件信息�? 项）

| 参数 | 含义 | 示例 |
|------|------|------|
| ro.boot.hardware | 启动硬件 | oriole |
| ro.hardware | 硬件�?| oriole |
| ro.bootloader | bootloader 版本 | avr2-0.2-8372156 |
| ro.build.bootloader | 构建 bootloader | 同上 |

硬件一致性校验，�?Build 属性匹配�?
#### 4.1.5 CPU 架构�? 项）

| 参数 | 含义 |
|------|------|
| ro.product.cpu.abi | 主架构（arm64-v8a�?|
| ro.product.cpu.abilist | 全部架构列表 |
| ro.product.cpu.abilist32 | 32 位架构列�?|
| ro.product.cpu.abilist64 | 64 位架构列�?|
| arm64_features | ARM64 CPU 特�?|
| arm64_variant | ARM64 变体（cortex-a76 等） |
| arm_features / arm_variant | 32 位对应项 |

检测模拟器（x86 模拟器跑 ARM 时露馅）�?
#### 4.1.6 序列号（2 项）

| 参数 | 含义 |
|------|------|
| ro.serialno | 设备序列�?|
| ro.boot.serialno | 启动序列号（应一致） |

设备唯一标识，App 用它做设备指纹�?
#### 4.1.7 设备 ID�? 项）

| 参数 | 含义 |
|------|------|
| device_id | Build.getID()，部�?App 用作设备标识 |

#### 4.1.8 屏幕�? 项）

| 参数 | 含义 |
|------|------|
| ro.sf.lcd_density | 屏幕密度（DPI�?|
| screen_layout_size | 屏幕尺寸等级 |

与机型匹配（Pixel 6 = 420dpi），不一�?改机�?
#### 4.1.9 SIM 卡（6 项）�?🔴 Temu/TikTok 重点

| 参数 | 含义 | 示例 |
|------|------|------|
| simcountryiso | SIM 国家�?| cn / us |
| simoperator | SIM 运营商号 | 46001（中国联通） |
| simoperatorname | SIM 运营商名 | 中国联�?/ Verizon Wireless |
| simserialnumber | SIM 序列�?ICCID) | 8931013506820527942 |
| simstate | SIM 状�?| 5（就绪） |
| subscriberid | IMSI（用户标识） | 310137355145801 |

判断用户所在国�?运营商�?*Temu/TikTok 严格检�?*，美区账号必须用美国运营商（Verizon/T-Mobile/AT&T）�?
#### 4.1.10 网络环境�?0 项）�?🔴 Temu/TikTok 重点

| 参数 | 含义 | 示例 |
|------|------|------|
| networkclass | 网络等级 | 4�?G�?|
| networkcountryiso | 网络国家�?| us |
| networkoperator | 网络运营�?| 31013（Verizon�?|
| networkoperatorname | 运营商名 | Verizon Wireless |
| networktype | 网络类型 | 13（LTE�?|
| networktypename | 网络类型�?| LTE |
| phonetype | 电话类型 | 1（GSM�?|
| cid | 小区 ID | 11427 |
| lac | 位置区码 | 5063 |
| mcc / mnc | 国家�?网络�?| 310 / 13 |

�?SIM 卡信息必�?*一�?*（SIM �?Verizon，网络也必须�?Verizon）。App 用此判断是否真机、是否在目标国家�?
#### 4.1.11 电话标识�? 项）

| 参数 | 含义 |
|------|------|
| imei | IMEI �?|
| imei2 | 双卡第二�?IMEI |
| meid | CDMA 设备�?|
| line1number | 本机号码 |

设备唯一标识，TikTok �?IMEI 做设备关联（同一 IMEI 登录多账�?封号）�?
#### 4.1.12 WiFi�? 项）�?🔴 设备指纹重点

| 参数 | 含义 |
|------|------|
| wifi_mac | WiFi MAC 地址 |
| wifi_ssid | WiFi 名称 |
| wifi_bssid | WiFi BSSID（路由器 MAC�?|

WiFi MAC �?*设备指纹核心**。BSSID 用于判断地理位置（同一 BSSID=同一物理位置），多账号用同一 WiFi 登录=关联封号�?
#### 4.1.13 蓝牙�? 项）

| 参数 | 含义 |
|------|------|
| btmacaddress | 蓝牙 MAC |
| btname | 蓝牙名称 |

辅助设备指纹�?
#### 4.1.14 位置�? 项）�?🔴 TikTok 重点

| 参数 | 含义 |
|------|------|
| latitude | 纬度 |
| longitude | 经度 |

TikTok 严格检测位置，位置�?SIM/网络国家不一�?封号�?
#### 4.1.15 ANDROID_ID�? 项）

| 参数 | 含义 |
|------|------|
| android_id | 64 位设备标�?|

App 最常用的设备标识，同一设备不同 App 看到�?ANDROID_ID 相同（Android 8+）�?
#### 4.1.16 广告标识�? 项）

| 参数 | 含义 |
|------|------|
| gaid | Google Advertising ID |
| adid | Amazon Advertising ID |

广告归因 + 设备关联。重�?GAID 可断开广告关联�?
#### 4.1.17 硬件特征�? 项）�?反检�?
| 参数 | 含义 |
|------|------|
| batteryInfo | 电池信息（电�?温度/技术） |
| memoryInfo | 内存信息（总量/可用�?|
| dataBlockInfo | 数据分区大小 |
| bootTime | 开机时间（uptime�?|
| sensors | 传感器列表（加速度/陀螺仪等） |
| rotation | 屏幕旋转角度 |

检测模拟器（模拟器通常无电�?传感器异�?内存整数）�?
#### 4.1.18 反检测（4 项）

| 参数 | 含义 |
|------|------|
| mock_location | 是否允许模拟位置 |
| kernel_qemu | 是否 QEMU 内核（模拟器�?|
| vm_native_bridge | 是否 Native Bridge（x86 �?ARM�?|
| zygote | Zygote 进程信息 |

检�?Root/模拟�?虚拟机�?
### 4.2 �?App 检测重�?
#### 4.2.1 🔴 Temu（最严格�?
| 类别 | 权重 | 说明 |
|------|------|------|
| SIM �?+ 网络环境 | ⭐⭐⭐⭐�?| 必须匹配目标国家（美�?美国运营商） |
| WiFi BSSID | ⭐⭐⭐⭐�?| 多账号同 WiFi=关联封号 |
| ANDROID_ID + IMEI | ⭐⭐⭐⭐�?| 设备唯一标识 |
| 位置 | ⭐⭐⭐⭐ | 位置�?SIM 国家必须一�?|
| build.fingerprint | ⭐⭐⭐⭐ | 检�?root/改机 |
| 广告 ID（gaid�?| ⭐⭐�?| 广告归因 + 设备关联 |
| 硬件特征 | ⭐⭐�?| 检测模拟器 |

**风控特点**：多账号关联检测极严，同一设备指纹登过多个账号=全封。改机必�?*全套参数都改**，不能只�?IMEI�?
#### 4.2.2 🔴 TikTok（最严格�?
| 类别 | 权重 | 说明 |
|------|------|------|
| 位置（GPS�?| ⭐⭐⭐⭐�?| 位置�?SIM/网络国家必须一致，否则限流 |
| SIM �?+ 网络环境 | ⭐⭐⭐⭐�?| 必须匹配目标国家 |
| WiFi BSSID | ⭐⭐⭐⭐ | 多账号关�?|
| ANDROID_ID + 设备指纹 | ⭐⭐⭐⭐ | 设备关联 |
| build.fingerprint | ⭐⭐⭐⭐ | root 检�?|
| 传感�?| ⭐⭐�?| 检测虚拟机 |
| 反检测（mock_location/qemu�?| ⭐⭐⭐⭐ | 检测模拟位�?模拟�?|

**风控特点**：位置权重极高，GPS �?SIM 国家不一致直接限�?封号。传感器检测用于识别云手机/模拟器�?
#### 4.2.3 🟡 Amazon（中等）

| 类别 | 权重 | 说明 |
|------|------|------|
| ANDROID_ID | ⭐⭐⭐⭐ | 设备标识 |
| build.fingerprint | ⭐⭐�?| root 检�?|
| IP 地址 | ⭐⭐⭐⭐ | �?SIM 更重要（Amazon �?IP�?|
| 广告 ID（adid�?| ⭐⭐�?| 亚马逊自研广�?ID |
| WiFi MAC | ⭐⭐�?| 设备指纹 |

**风控特点**：重 IP 和账号行为，设备指纹权重相对较低。但多账号同设备仍会关联�?
#### 4.2.4 🟡 Google（账号体系）

| 类别 | 权重 | 说明 |
|------|------|------|
| ANDROID_ID | ⭐⭐⭐⭐ | 设备关联 |
| build.fingerprint | ⭐⭐⭐⭐ | Play Integrity 检�?|
| SafetyNet/Play Integrity | ⭐⭐⭐⭐�?| 硬件证明（AOSP 无法绕过�?|
| gaid | ⭐⭐�?| 广告关联 |

**风控特点**：Play Integrity 是硬件级证明，AOSP 改机**无法绕过**（需�?Keymaster HAL，v2 范围）。多账号�?Google 需每次恢复出厂后重新登录�?
### 4.3 改机策略建议

#### 4.3.1 多账号隔离原�?
| 原则 | 说明 |
|------|------|
| **全套参数同步�?* | 不能只改 IMEI，必�?75 项全改且自洽 |
| **SIM + 网络 + 位置 三位一�?* | 国家码必须一致（美区=美国 SIM+美国网络+美国 GPS�?|
| **WiFi BSSID 隔离** | 不同账号用不�?BSSID（改机时随机生成�?|
| **一机一号一环境** | 每个账号绑定一套完整环境，备份还原切换 |
| **恢复出厂再切�?* | 切换环境必须恢复出厂，避免残�?|

#### 4.3.2 �?App 推荐改机组合

| App | 必改�?| 推荐补改�?|
|-----|--------|-----------|
| Temu | SIM+网络+WiFi+ANDROID_ID+IMEI+位置+fingerprint | 广告 ID+硬件特征 |
| TikTok | 位置+SIM+网络+WiFi+ANDROID_ID+fingerprint+传感�?| 反检�?硬件特征 |
| Amazon | ANDROID_ID+fingerprint+IP(代理) | WiFi MAC+广告 ID |
| Google | ANDROID_ID+fingerprint | （Play Integrity 无法绕过，建议每号独�?Google 账号�?|

### 4.4 关键风险提醒

1. **SafetyNet/Play Integrity**：Google 硬件证明无法绕过，部�?App（如 Google 服务）会检测。需�?Keymaster HAL（v2）�?
2. **IP 地址**：改机不�?IP 等于白改。必须配合代理（住宅 IP 最佳），且 IP 国家�?SIM/GPS 一致�?
3. **行为指纹**：除了设备参数，App 还检测使用习惯（打字速度/滑动模式/使用时间），纯改机无法覆盖�?
4. **关联检�?*：同一 WiFi/同一 IP/同一支付方式/同一收货地址都会关联。改机只是其中一环�?
---

## 五、源码修改方�?
### 5.1 新增文件清单（直接复制到 AOSP 树）

| 文件 | AOSP 目标路径 | 说明 |
|------|--------------|------|
| `ISpoofManager.aidl` | `frameworks/base/core/java/android/spoof/` | AIDL 接口：getConfig/setConfig/setOverride/clearOverride/apply/randomGenerate/reset/backup/restore/listProfiles/getRealValue |
| `SpoofManager.java` | 同上 | Manager 类，`@SystemService` 注解，`@RequiresPermission(MANAGE_SPOOF)` |
| `SpoofConfig.java` | 同上 | Parcelable：version/profileName/overrides/realSnapshot/createdAt/appliedAt |
| `SpoofOverride.java` | 同上 | 静态内存覆盖表 `ArrayMap<String,String>`，线程安�?|
| `SpoofManagerService.java` | `frameworks/base/services/core/java/com/android/server/spoof/` | 核心服务�?0 �?SPOOFED_KEYS 白名单，三层应用机制 |
| `SpoofShellCommand.java` | 同上 | `cmd spoof` 9 个子命令路由 |
| `spoof_jni.cpp` | `frameworks/base/services/core/jni/` | native �?`libspoof_jni`，`__system_property_set` |
| `profiles.json` | `system/etc/spoof/` | 135 机型指纹库（36 品牌�?|
| `spoof_server.te` | `system/sepolicy/private/` | SELinux 策略 |
| `spoof_file_contexts` | 追加�?`system/sepolicy/private/file_contexts` | 文件上下�?|
| `spoof_property_contexts` | 追加�?`system/sepolicy/private/property_contexts` | 属性上下文 |
| `spoof_property.te` | 追加�?`system/sepolicy/public/property.te` | 属性类�?|
| `privapp-permissions-com.android.spoofmanager.xml` | `system/sepolicy/private/` | priv-app 权限白名�?|
| `SpoofManager/**` | `packages/apps/SpoofManager/` | 系统 App�?5 个文件） |

### 5.2 需修改的现有文件（15 个补丁）

每个补丁�?`.md` 文档形式提供，含「目标文件路径」「定位」「修改前/后代码片段」「原因」，用户 `repo sync` 后手动应用�?
| 顺序 | 补丁文档 | 目标 AOSP 文件 | 修改要点 |
|------|---------|---------------|---------|
| 1 | `01_SystemServer.md` | `frameworks/base/services/java/com/android/server/SystemServer.java` | `startOtherServices()` 末尾注册 `SpoofManagerService` |
| 2 | `02_Context.md` | `frameworks/base/core/java/android/content/Context.java` | 添加 `SPOOF_SERVICE = "spoof"` 常量 |
| 3 | `03_frameworks_base_Android.bp.md` | `frameworks/base/Android.bp` | AIDL 编译注册 + Manager 类进 framework.jar |
| 4 | `04_Build.md` | `frameworks/base/core/java/android/os/Build.java` | Build 属�?6 �?+ 构建信息 13 �?+ 设备 ID + CPU 架构 7 �?+ getSerial() 拦截 |
| 5 | `05_SystemProperties.md` | `frameworks/base/core/java/android/os/SystemProperties.java` | `isSpoofedKey()` 白名单（含全�?75 �?key�? `get()` 拦截 |
| 6 | `06_SettingsProvider.md` | `frameworks/base/services/core/java/com/android/server/providers/SettingsProvider.java` | ANDROID_ID 拦截（`call()` 方法入口�?|
| 7 | `07_PhoneInterfaceManager.md` | `frameworks/opt/telephony/src/java/com/android/internal/telephony/PhoneInterfaceManager.java` | IMEI/IMEI2/MEID/IMSI/ICCID/Line1 + SIM �?6 �?+ 网络环境 10 �?+ 双卡处理 |
| 8 | `08_WifiInfo.md` | `frameworks/opt/net/wifi/service/java/com/android/server/wifi/WifiInfo.java` + `WifiManager.java` | WiFi MAC/SSID/BSSID 拦截 |
| 9 | `09_buildinfo_sh.md` | `build/make/tools/buildinfo.sh` | sed/grep 提取 JSON 注入全部 ro.* 默认值（Build 属�?+ 构建信息 + CPU + 屏幕 + bootimage�?|
| 10 | `10_services_core_Android.bp.md` | `frameworks/base/services/core/jni/Android.bp` + `services/core/Android.bp` | `libspoof_jni` 编译注册 |
| 11 | `11_BluetoothAdapter.md` | `frameworks/base/core/java/android/bluetooth/BluetoothAdapter.java` | 蓝牙 MAC/名称拦截（`getAddress()` / `getName()`�?|
| 12 | `12_LocationManager.md` | `frameworks/base/services/core/java/com/android/server/location/LocationManagerService.java` + `frameworks/base/core/java/android/location/Location.java` | 位置拦截（`getLastLocation()` / `Location` 对象 getLatitude/getLongitude�?|
| 13 | `13_TelephonyManager.md` | `frameworks/base/telephony/java/android/telephony/TelephonyManager.java` | 网络环境 10 项补充拦截（networktype/networkoperator/phonetype/cid/lac/mcc/mnc�?|
| 14 | `14_HardwareFeatures.md` | BatteryManager / ActivityManager / SensorManager / WindowManager | 硬件特征 9 项拦截（batteryInfo/memoryInfo/sensors/rotation/bootTime/dataBlockInfo�?|
| 15 | `15_AntiDetect.md` | SystemProperties + `ro.kernel.qemu` / `ro.native_bridge` / `ro.zygote` | 反检测参数（mock_location / kernel_qemu / vm_native_bridge / zygote�?|

**建议应用顺序**�?1 �?02 �?03 �?10 �?04 �?05 �?06 �?07 �?13 �?08 �?11 �?12 �?14 �?15 �?09

**关于广告 ID（gaid/adid�?*：Google Advertising ID �?GMS（Google Mobile Services）提供，Amazon AdID �?Amazon SDK 提供，均不在 AOSP 源码内。这两项无法通过 AOSP framework 修改拦截，需通过以下方式处理�?- 方式 A（推荐）：改机后手动在「设�?�?Google �?广告」重置广�?ID
- 方式 B：在备份/还原 App 数据时一并处理（广告 ID 通常存在 GMS �?shared_prefs 中，�?App 数据还原�?- 方式 C：安�?Xposed/LSPosed 模块 Hook GMS（超�?AOSP 范围，列�?v2�?
### 5.3 关键技术机�?
#### 5.3.1 三层应用机制

`SpoofManagerService.apply()` 执行三层更新�?
1. **SpoofOverride 内存覆盖�?*：`SpoofOverride.setAll(overrides)` 更新进程内静态表，framework 拦截点（Build.java 等）立即生效
2. **persist.spoof.* 属性镜�?*：通过 `__system_property_set` 写入 `persist.spoof.<key>`，供其他进程读取
3. **native ro.* 更新**：通过 `libspoof_jni` �?`nativeUpdateProperty` 尝试更新 ro.* 属性（部分 ro.* 运行时不可改，需依赖 buildinfo.sh 在下次重启时生效�?
#### 5.3.2 ro.* 只读属性处�?
AOSP 默认 ro.* 属性不可通过 `setprop` 修改。处理策略：

- **运行�?*：`SpoofOverride` 内存覆盖层拦�?Java �?`SystemProperties.get()` �?`Build.*` 字段读取
- **持久�?*：`buildinfo.sh` �?build.prop 生成期（开机时）从 `/persist/spoof/spoof_config.json` 读取配置，写入对�?ro.* 默认�?- **生效时机**：改机后需重启手机，ro.* 属性在重启后通过 buildinfo.sh 写入 build.prop 完全生效

#### 5.3.3 SpoofOverride 覆盖�?
- 静态内存表 `ArrayMap<String, String> sOverrides`，位�?`frameworks/base/core/java/android/spoof/`
- system_server �?App 进程通过 SystemProperties（persist.spoof.* 镜像�? binder 查询共享状�?- 所�?framework 拦截点先查此表，命中返回覆盖值，否则走原逻辑

---

## 六、备�?还原机制

> **关键约束**：设备会执行恢复出厂操作，方案必须支持「恢复出厂后还原」。恢复出厂会清空 `/data` 分区（App 卸载、数据清除、Keystore 重置、accounts.db 失效），�?`/persist` 分区保留。因此备份策略围绕这一约束设计�?
### 6.1 备份内容（App 数据快照�?
为保证恢复出厂后仍可还原 App 登录态与数据，每�?App 的备份范围如下（APK 由用户手动安装，不纳入备份）�?
| 内容 | 来源路径 | 恢复出厂�?| 说明 |
|------|---------|-----------|------|
| 改机配置 | `/persist/spoof/spoof_config.json` | �?保留（在 /persist 分区�?| 完整一套参�?+ 生成时间 + profile �?|
| App 内部数据 | `/data/data/<pkg>/` | �?被清�?�?必须备份 | databases、shared_prefs（存 token/登录态）、files、cache |
| App 多用户数�?| `/data/user/<user_id>/<pkg>/` | �?被清�?�?必须备份 | 多用户场景下的同名数�?|
| App 外部存储数据 | `/sdcard/Android/data/<pkg>/` | �?被清�?�?必须备份 | 图片、视频缓存、部分配置文�?|
| App 元信�?| PackageManager | �?| versionCode、versionName（用于还原前校验，仅记录不备�?APK�?|
| App Keystore | `/data/misc/keystore/` | �?失效（硬件密钥变化） | **智能跳过**：恢复出厂后必然失效 |
| 系统级账�?| `accounts_db.*` + `accounts.db` | �?失效（token 绑定设备状态） | **智能跳过**：恢复出厂后 token 失效 |

### 6.2 `.spoofpkg` 容器结构

```
backup_<timestamp>.spoofpkg (zip)
├── manifest.json              # 备份元信息（时间、机型、App 列表、版本）
├── config.json                # 改机配置�?0 项参数）
└── apps/
    └── <pkg>/
        ├── meta.json          # versionCode / versionName（仅记录，便于用户确认是否需重装同版本）
        ├── internal.tar.gz    # /data/data/<pkg>/ 全量
        ├── external.tar.gz    # /sdcard/Android/data/<pkg>/ 全量
        └── multiuser.tar.gz   # /data/user/<�? user_id>/<pkg>/（仅多用户场景）
```

> APK 不纳入备份，由用户手动安装。还原前需用户先手动安装对�?App（建议与备份�?versionCode 一致）�?> Keystore �?accounts.db 在恢复出厂场景下必然失效，不再纳入备份包�?
### 6.3 备份流程

1. �?`PackageManager` 校验目标包已安装，记�?versionCode/versionName（仅记录，不备份 APK�?2. `am force-stop <pkg>` 停止目标 App，避免备份时文件被改�?3. **内部数据**：`tar -czpf apps/<pkg>/internal.tar.gz -C /data/data <pkg>`（root 权限�?4. **外部存储**：`tar -czpf apps/<pkg>/external.tar.gz -C /sdcard/Android/data <pkg>`（若目录存在�?5. **多用户数�?*：遍�?`/data/user/` 下非 0 �?user_id，逐个打包（若存在�?6. 生成 `manifest.json` + `config.json`，打包成 `.spoofpkg`
7. 输出�?`/persist/spoof/backups/<timestamp>.spoofpkg`�?*默认，survive factory reset**）或 `/sdcard/`（供 ADB pull 到电脑）
8. 记录日志�?`/persist/spoof/spoof.log`

### 6.4 还原流程（支持恢复出厂场景）

1. 校验 `.spoofpkg` 完整性与 `manifest.json`
2. **预检所有目�?App 是否已安�?*：遍�?`manifest.json` 中的 App 列表，任一未安装则**立即报错终止**，返回未安装的包名列表（提示用户先手动安装全�?App 再还原），不进行任何还原操作
3. 写回 `config.json` �?`/persist/spoof/spoof_config.json` �?`apply()`（框架覆盖层更新，改机参数立即生效）
4. **�?App 还原**�?   1. 校验 versionCode �?`meta.json` 一致（不一致则警告，仍允许继续�?   2. `am force-stop <pkg>` 停止 App
   3. 清旧数据：`rm -rf /data/data/<pkg>/*` + `rm -rf /sdcard/Android/data/<pkg>/*`
   4. 解压 `internal.tar.gz` �?`/data/data/<pkg>/`
   5. 解压 `external.tar.gz` �?`/sdcard/Android/data/<pkg>/`（若存在�?   6. 解压 `multiuser.tar.gz` �?`/data/user/<user_id>/<pkg>/`（若存在�?   7. **修复权限**：按 `PackageManager.getApplicationInfo(pkg).uid/gid` 执行 `chown -R uid:gid /data/data/<pkg>` 与外部存储对应属�?   8. **修复 SELinux context**：`restorecon -R /data/data/<pkg>` + `restorecon -R /sdcard/Android/data/<pkg>`
5. 记录日志，返回结果（含成�?失败 App 列表�?
### 6.5 备份策略

- 支持命名备份（`--name <tag>`�?- 默认保留最�?5 份，滚动覆盖
- 备份包默认存 `/persist/spoof/backups/`（survive factory reset）；也可输出�?`/sdcard/` �?ADB pull 到电脑长期保�?- 可�?`--no-external` 跳过外部存储数据（减小体积，但会丢失图片/视频缓存�?
### 6.6 恢复出厂场景工作�?
这是最常用的完整工作流�?
```
环境A�?  �?改机参数A（UI �?cmd spoof random + apply�?  �?手动安装 App + 登录账号A（Temu/TikTok/Google/Amazon...�?  �?备份：cmd spoof backup -o /persist/spoof/backups/envA.spoofpkg -p <包名列表>
  �?(可�? adb pull /persist/spoof/backups/envA.spoofpkg ~/电脑/  # 额外保险

切换环境B�?  �?恢复出厂（设�?�?系统 �?重置选项 �?清除所有数据）
     �?/data 清空，App 卸载，但 /persist 保留 �?envA.spoofpkg 仍在
  �?开机后改机参数A仍在�?persist 配置自动加载），需改为参数B�?     cmd spoof random <profileB> + cmd spoof apply --persist
  �?手动安装 App + 登录账号B
  �?备份：cmd spoof backup -o /persist/spoof/backups/envB.spoofpkg -p <包名列表>

还原环境A�?  �?恢复出厂
  �?手动安装 App（Temu/TikTok/Google/Amazon...，建议与备份时同版本�?  �?还原：cmd spoof restore /persist/spoof/backups/envA.spoofpkg
     �?自动：改机参数A写回 + App 内部/外部数据还原
  �?打开 Temu/TikTok/Google/Amazon �?账号A仍登录（token �?shared_prefs 中，可继续使用）
```

**还原后可能需要重新登录的情况**�?- Google 账号：accounts.db 在恢复出厂时失效，需重新登录 Google（其�?App 不受影响�?- 部分依赖硬件 Keystore �?App（如银行类）：密钥失效，需重新登录
- Temu/TikTok/Amazon：token 存在 shared_prefs，通常无需重新登录

### 6.7 风险与注意事�?
| �?| 风险 | 对策 |
|----|------|------|
| 还原前未手动安装 App | 预检阶段即报错终止，整个还原操作不会执行 | 还原前手动安装全部目�?App；建议与备份�?versionCode 一�?|
| App 版本不一�?| 备份�?versionCode 与还原时不一致，数据库结构可能不兼容 | 还原前比�?versionCode，不一致时警告；建议安装与备份时相同版�?|
| 备份包体�?| 含外部存储后体积较大 | tar.gz 压缩；可�?`--no-external` 减小体积 |
| 还原�?App 正在运行 | 数据被覆盖导致崩�?| 还原前强�?`am force-stop` 全部目标 App |
| 恢复出厂�?App 依赖 Google 服务 | Google 账号需重新登录，部�?App 可能要求重新登录 | 还原后先重新登录 Google 账号，再打开其他 App |
| 恢复出厂�?/persist 配置仍在 | 开机后自动应用上次改机参数，可能与目标环境冲突 | 还原流程第一步会写回目标配置，覆�?/persist 中的旧配�?|
| 外部存储路径变化 | Android 11+ 分区存储限制 | system_server �?+ platform 签名可绕过分区存�?|
| 备份包在 /persist 损坏 | 多次恢复出厂�?/persist 可能损坏 | 建议同时 adb pull 到电脑备份；restore 前校验完整�?|

---

## 七、系�?App 设计（SpoofManager�?
### 7.1 基本信息

| �?| �?|
|----|-----|
| 包名 | `com.android.spoofmanager` |
| 位置 | `packages/apps/SpoofManager/` |
| 签名 | `platform` 证书 |
| sharedUserId | `android.uid.system`（系�?UID�?|
| privileged | `true`（priv-app�?|
| platform_apis | `true`（使�?`@hide` API�?|
| 语言 | Java（不依赖 androidx�?|
 UI 框架 | 原生 `Theme.Material.Light` + `ScrollView`/`LinearLayout` |

### 7.2 UI 配色（浅色清新）

| 用�?| 颜色 | 说明 |
|------|------|------|
| 背景 | `#FAFAFA` | 米白，非纯白减刺�?|
| 主色 | `#00897B` | 青绿（teal），清新 |
| 主色�?| `#00695C` | 状态栏/Toolbar |
| 强调 | `#26A69A` | 按钮 |
| 差异高亮 | `#FF9800` | 改机值与真实值不同时橙色标记 |
| 主文�?| `#212121` | 深灰 |
| 次文�?| `#757575` | 真实�?说明 |

### 7.3 界面布局

```
┌─ Toolbar (改机管理 / overflow菜单) ──────────────�?├─ 状态卡�?(当前机型 profile · 覆盖项数 · 上次应用) �?├─ ScrollView > LinearLayout (动态生�?30 行参�? ──�?�? 每行 item_param.xml:                            �?�?  [中文显示名]                    [差异标记●]     �?�?  真实: xxxx                                      �?�?  [EditText: 改机值]                              �?├─ 底部操作�?(横向5按钮) ──────────────────────────�?�? [应用] [随机] [备份] [还原] [重置]               �?└──────────────────────────────────────────────────�?```

### 7.4 功能清单

| 功能 | 操作 | 实现 |
|------|------|------|
| 参数总览 | 显示 75 项参数，真实值与改机值对照，已覆盖项标橙色圆�?| `refresh()` 遍历 `SpoofKeys.listInGroupOrder()`，动态生成行 |
| 手动编辑 | 直接在每�?EditText 输入改机�?| EditText 编辑 |
| 应用 | 遍历收集 edits，调 setOverride/clearOverride/apply(true) | `doApply()` 后台执行 |
| 随机生成 | �?AlertDialog 单�?listProfiles()，选中�?randomGenerate | `onRandomClicked()` |
| 备份 | 弹对话框�?App 包名 + 输出路径 + 开关（含外部存储），导�?`.spoofpkg` 环境快照（不�?APK，需用户手动安装 App�?| `onBackupClicked()` 多�?+ 路径输入 + 1 个开关（默认开�?|
| 还原 | 输入 `.spoofpkg` 路径，预检所�?App 已安装（任一未安装则报错终止，不执行任何还原），通过后还原改机配�?+ App 内部/外部数据 | `onRestoreClicked()` 路径输入 |
| 重置 | 二次确认 �?reset() �?refresh() | `onResetClicked()` |

### 7.5 75 �?Key 分组

| 分组 | 项数 | Key 列表 |
|------|------|---------|
| Build 属�?| 6 | ro.product.model / brand / manufacturer / device / name / board |
| 构建信息 | 13 | ro.build.fingerprint / display.id / description / id / tags / type / product / user / host / date.utc / version.codename / version.incremental / version.release / version.sdk |
| bootimage | 1 | ro.bootimage.build.date.utc |
| 硬件 | 4 | ro.boot.hardware / ro.hardware / ro.bootloader / ro.build.bootloader |
| CPU 架构 | 7 | ro.product.cpu.abi / abilist / abilist32 / abilist64 / arm64_features / arm64_variant / arm_features / arm_variant |
| 序列�?| 2 | ro.serialno / ro.boot.serialno |
| 设备 ID | 1 | device_id (Build.getID) |
| 屏幕 | 2 | ro.sf.lcd_density / screen_layout_size |
| SIM �?| 6 | simcountryiso / simoperator / simoperatorname / simserialnumber / simstate / subscriberid |
| 网络环境 | 10 | networkclass / networkcountryiso / networkoperator / networkoperatorname / networktype / networktypename / phonetype / cid / lac / mcc / mnc |
| 电话标识 | 4 | imei / imei2 / meid / line1number |
| WiFi | 3 | wifi_mac / wifi_ssid / wifi_bssid |
| 蓝牙 | 2 | btmacaddress / btname |
| 位置 | 2 | latitude / longitude |
| ANDROID_ID | 1 | android_id |
| 广告标识 | 2 | gaid / adid |
| 硬件特征 | 6 | batteryInfo / memoryInfo / dataBlockInfo / bootTime / sensors / rotation |
| 反检�?| 4 | mock_location / kernel_qemu / vm_native_bridge / zygote |

> App 端硬编码 `SpoofKeys.LIST`（与服务�?`SPOOFED_KEYS` 完全一致），避免改�?AIDL 接口�?> 广告 ID（gaid/adid）在 App UI 中展示但标注「需手动处理」，不在 AOSP framework 拦截范围�?
---

## 八、ADB/Shell 工具（cmd spoof�?
通过 AOSP `cmd` 框架注册�?`cmd spoof` 子命令，�?`SpoofShellCommand.onShellCommand` 路由�?`SpoofManagerService`�?
```bash
adb shell cmd spoof get [key]                          # 查看当前改机值（不带 key 查全部）
adb shell cmd spoof set <key> <value>                  # 设置单项
adb shell cmd spoof random [profile]                   # 随机生成
adb shell cmd spoof apply [--persist]                  # 应用�?-persist 持久化）
adb shell cmd spoof reset                              # 重置为真实参�?adb shell cmd spoof list-profiles                      # 列出机型指纹
adb shell cmd spoof backup -o <path> -p <pkg1,pkg2> \
    [--no-external]                                    # 备份环境快照（不�?APK，需用户手动安装 App�?adb shell cmd spoof restore <path>                     # 还原（预检所�?App 已安装，任一未安装则报错终止；通过后还原改机配�?+ App 数据�?adb shell cmd spoof status                             # 服务状�?```

---

## 九、PC 端管理（HTTP API�?
### 9.1 设计目标

支持 PC 端批量管理多台手机：改机、备份、还原、状态查询。无需 USB 连接，通过局域网 HTTP 调用�?
### 9.2 架构

```
┌──────────────────────────────────────────────�?�? PC �?                                       �?�? ┌──────────────�? ┌──────────────────────�? �?�? �?Web 管理后台  �? �?Python/Node 批量脚本 �? �?�? �?(浏览器访�?  �? �?(多设备并�?         �? �?�? └──────┬───────�? └──────────┬───────────�? �?�?        �?HTTP + Token 鉴权    �?             �?└─────────┼──────────────────────┼──────────────�?          �?                     �?     ┌────┴──────────────────────┴────�?     �? 局域网（WiFi�?                 �?     └────┬──────────┬──────────┬──────�?          �?         �?         �?     ┌────┴───�?┌────┴───�?┌────┴───�?     │手�?A   �?│手�?B   �?│手�?C   �?     �?8765   �?�?8765   �?�?8765   �?     │HTTP服务�?│HTTP服务�?│HTTP服务�?     └────┬───�?└────┬───�?└────┬───�?          �?         �?         �?     ┌────┴──────────┴──────────┴────�?     �? SpoofManagerService (Binder)  �?     �? (system_server 进程)           �?     └────────────────────────────────�?```

### 9.3 手机�?HTTP 服务

**实现方式**：在 `SpoofManagerService` 中内�?HTTP 服务（基�?`com.sun.net.httpserver` �?NanoHTTPD），监听端口 `8765`�?
**服务位置**：集成在 `SpoofManagerService` 内（不新建独�?APK），�?SystemServer 启动�?
**鉴权**：请求头携带 `X-Spoof-Token: <token>`，token 存于 `/persist/spoof/api_token`，首次启动随机生成，可通过 `cmd spoof set-token <new>` 修改�?
### 9.4 API 接口

所有请�?响应均为 JSON 格式�?
#### 9.4.1 设备管理

| 方法 | 路径 | 说明 | 请求�?|
|------|------|------|--------|
| GET | `/api/status` | 设备状态（服务版本、当�?profile、覆盖项数、上次应用时间） | �?|
| GET | `/api/profiles` | 列出内置机型指纹 | �?|

**响应示例（`/api/status`�?*�?```json
{
  "code": 0,
  "data": {
    "version": "1.0",
    "service": "running",
    "profile": "pixel_6",
    "overrideCount": 75,
    "appliedAt": "2026-07-23T10:30:00Z",
    "deviceIp": "192.168.1.100",
    "battery": 85
  }
}
```

#### 9.4.2 改机操作

| 方法 | 路径 | 说明 | 请求�?|
|------|------|------|--------|
| GET | `/api/config` | 获取当前改机配置�?5 项参�?+ 真实值快照） | �?|
| POST | `/api/config` | 批量更新改机参数（传 JSON，部分更新） | `{"overrides": {"ro.product.model": "Pixel 6", "imei": "..."}}` |
| POST | `/api/random` | 随机生成指定机型参数 | `{"profile": "pixel_6"}` |
| POST | `/api/apply` | 应用当前配置到系统（持久化） | `{"persist": true}` |
| POST | `/api/reset` | 重置为真实参�?| �?|

**请求示例（`POST /api/config`�?*�?```json
{
  "overrides": {
    "ro.product.model": "Pixel 6",
    "ro.product.brand": "google",
    "imei": "860170027465285",
    "android_id": "c5b5541fee4e6669",
    "wifi_mac": "04:be:1d:45:e3:32"
  }
}
```

**响应示例**�?```json
{
  "code": 0,
  "message": "5 项参数已更新，调�?/api/apply 生效"
}
```

#### 9.4.3 备份/还原

| 方法 | 路径 | 说明 | 请求�?|
|------|------|------|--------|
| GET | `/api/backups` | 列出设备上所有备�?| �?|
| POST | `/api/backup` | 执行备份 | `{"packages": ["com.temu.app"], "path": "/persist/spoof/backups/envA.spoofpkg", "external": true}` |
| POST | `/api/restore` | 执行还原 | `{"path": "/persist/spoof/backups/envA.spoofpkg"}` |
| DELETE | `/api/backups/{name}` | 删除指定备份 | �?|
| GET | `/api/backups/{name}/download` | 下载备份包到 PC（大文件流式传输�?| �?|
| POST | `/api/backups/upload` | 上传备份包到手机（multipart/form-data�?| file 字段 |

**请求示例（`POST /api/backup`�?*�?```json
{
  "packages": ["com.temu.app", "com.zhiliaoapp.musically", "com.amazon.mShop.android.shopping"],
  "path": "/persist/spoof/backups/envA.spoofpkg",
  "external": true
}
```

**响应示例**�?```json
{
  "code": 0,
  "data": {
    "path": "/persist/spoof/backups/envA.spoofpkg",
    "size": 524288000,
    "sizeMB": 500,
    "apps": [
      {"package": "com.temu.app", "success": true, "sizeMB": 120},
      {"package": "com.zhiliaoapp.musically", "success": true, "sizeMB": 280},
      {"package": "com.amazon.mShop.android.shopping", "success": true, "sizeMB": 100}
    ]
  }
}
```

#### 9.4.4 设备发现（用于批量管理）

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/discover` | 返回设备标识（设备名、IP、MAC、序列号），�?PC 端扫描识�?|

**响应示例**�?```json
{
  "code": 0,
  "data": {
    "deviceName": "Pixel 6",
    "ip": "192.168.1.100",
    "mac": "04:be:1d:45:e3:32",
    "serial": "860170027465285",
    "version": "1.0"
  }
}
```

### 9.5 PC 端管理工�?
提供两种工具（按需选择）：

#### 9.5.1 Web 管理后台（推荐）

- **技�?*：HTML + JavaScript（纯前端，无需后端�?- **部署**：静态文件，浏览器直接打开
- **功能**�?  - 设备扫描（输�?IP 范围，批量扫�?8765 端口�?  - 设备列表（显示所有在线设备状态）
  - 单设备操作（改机、备份、还原）
  - 批量操作（选中多设备，一键改�?备份�?  - 备份管理（下载到 PC、从 PC 上传到设备）

#### 9.5.2 Python 批量脚本

- **用�?*：自动化批量操作（如批量初始�?50 台手机）
- **示例**�?```python
import requests

devices = ["192.168.1.100", "192.168.1.101", "192.168.1.102"]
token = "your-api-token"
headers = {"X-Spoof-Token": token}

for ip in devices:
    base = f"http://{ip}:8765"
    # 1. 随机生成 Pixel 6 参数
    requests.post(f"{base}/api/random", json={"profile": "pixel_6"}, headers=headers)
    # 2. 应用
    requests.post(f"{base}/api/apply", json={"persist": True}, headers=headers)
    # 3. 备份
    requests.post(f"{base}/api/backup", json={
        "packages": ["com.temu.app", "com.zhiliaoapp.musically"],
        "path": f"/persist/spoof/backups/env_{ip}.spoofpkg",
        "external": True
    }, headers=headers)
    print(f"{ip} 完成")
```

### 9.6 安全�?
| �?| 措施 |
|----|------|
| 鉴权 | 所有请求必须携�?`X-Spoof-Token`，token �?`/persist/spoof/api_token` |
| 网络 | 仅监听局域网 IP，不暴露公网；可选绑定指定网�?|
| HTTPS | 可选启用自签证书（性能开销，默�?HTTP�?|
| 操作日志 | 所�?API 调用记录�?`/persist/spoof/spoof.log`（含来源 IP、操作类型、时间） |
| 危险操作确认 | 还原/重置操作需请求体带 `"confirm": true` 二次确认 |

### 9.7 新增源码修改

需在原有基础上新增：

| 文件 | 路径 | 说明 |
|------|------|------|
| `SpoofHttpServer.java` | `frameworks/base/services/core/java/com/android/server/spoof/` | HTTP 服务实现（NanoHTTPD �?HttpServer�?|
| `SpoofApiHandler.java` | 同上 | API 路由与请求处�?|
| `16_SpoofHttpServer.md` | `patches/` | 补丁文档：在 `SpoofManagerService` 中启�?HTTP 服务 |

补丁应用顺序更新为：01 �?02 �?03 �?10 �?04 �?05 �?06 �?07 �?13 �?08 �?11 �?12 �?14 �?15 �?09 �?**16 �?17 �?18**

### 9.8 PC 端工具交付物

| 文件 | 说明 |
|------|------|
| `tools/web/index.html` | Web 管理后台（单文件，含 JS/CSS�?|
| `tools/python/batch_manager.py` | Python 批量管理脚本 |
| `tools/python/requirements.txt` | Python 依赖（requests�?|

---

## 十、传感器数据模拟（反风控增强�?
### 10.1 背景与威�?
App 风控（尤�?TikTok）通过读取传感器数据判断是否真人操作：

| 检测点 | 真机特征 | 模拟�?脚本特征 |
|--------|---------|---------------|
| 传感器数�?| 10-20 �?| 0-2 �?|
| 加速度计静止�?| z�?.8 + 噪声σ�?.1 | �?0 或固定�?|
| 陀螺仪静止�?| �? + 噪声σ�?.005 | �?0 |
| 手持抖动 | 5-12Hz, 0.1-0.5 m/s² | 无抖�?|
| 触摸联动 | 触摸瞬间有冲�?| 触摸与传感器无关 |
| 多传感器一致�?| 满足物理关系 | 各传感器不相�?|

**当前方案�?`sensors` 字段只伪造传感器列表，不伪造数�?*，能通过数量检测但无法通过数据真实性检测。本章新增完整传感器数据模拟�?
### 10.2 方案：Java �?+ HAL 层双重模�?
```
┌─────────────────────────────────────────────────�?�? App（Java/Kotlin�?                             �?�?   �?SensorManager.registerListener()           �?�? SystemSensorManager.java �?补丁 17（方�?A�?  �?�?   �?注入模拟数据（高斯噪�?+ 手持抖动 + 触摸联动）│
├─────────────────────────────────────────────────�?�? App（NDK/native�?                              �?�?   �?ASensorManager_getDefaultSensor()          �?�? sensors HAL �?�?补丁 18（方�?B�?             �?�?   �?注入模拟数据�?/dev/input 设备节点          �?├─────────────────────────────────────────────────�?�? /dev/input/eventN（物理传感器节点�?            �?└─────────────────────────────────────────────────�?```

**双层覆盖**�?- 方案 A（Java �?Hook SystemSensorManager）：覆盖所�?Java App�?5% 场景�?- 方案 B（HAL 层虚拟传感器）：覆盖 NDK 直接�?/dev/input �?App（剩�?5%�?
### 10.3 SensorSpoofer 服务（数据生成器�?
新增独立服务，持续生成符合人类特征的传感器模拟数据�?
#### 10.3.1 服务职责

- 运行�?`system_server` 进程内（作为 `SpoofManagerService` 的子组件�?- 持续生成 6 类核心传感器的模拟数据：
  - 加速度计（TYPE_ACCELEROMETER�?  - 陀螺仪（TYPE_GYROSCOPE�?  - 磁力计（TYPE_MAGNETIC_FIELD�?  - 重力传感器（TYPE_GRAVITY�?  - 线性加速度（TYPE_LINEAR_ACCELERATION�?  - 旋转向量（TYPE_ROTATION_VECTOR�?- 数据更新频率�?0Hz（每 20ms 一帧，与真机采样率一致）
- 触摸事件联动：监�?InputManagerService，触摸时注入冲击

#### 10.3.2 数据模型

```java
public class SensorFrame {
    public long timestamp;      // 纳秒时间�?    public int type;            // 传感器类�?    public float[] values;      // 三轴数据 [x, y, z]
    public float accuracy;      // 精度等级
}
```

#### 10.3.3 数据生成算法

**加速度计（静止状态）**�?```java
// 基线：重�?9.8 m/s² �?z �?float baselineZ = 9.81f;
// 高斯白噪�?σ=0.1
float noiseX = gaussianRandom(0, 0.08f);
float noiseY = gaussianRandom(0, 0.08f);
float noiseZ = gaussianRandom(0, 0.12f);
// 手持抖动�?-12Hz 正弦波叠加，幅度 0.1-0.3 m/s²
float tremorX = 0.15f * Math.sin(2 * Math.PI * 8 * t) + 0.08f * Math.sin(2 * Math.PI * 11 * t);
float tremorY = 0.12f * Math.sin(2 * Math.PI * 7 * t) + 0.10f * Math.sin(2 * Math.PI * 10 * t);
float tremorZ = 0.20f * Math.sin(2 * Math.PI * 9 * t);

values[0] = noiseX + tremorX;           // x �?values[1] = noiseY + tremorY;           // y �?values[2] = baselineZ + noiseZ + tremorZ; // z �?```

**陀螺仪（静止状态）**�?```java
// 基线�?
// 高斯白噪�?σ=0.005
// 手持抖动：微小旋�?values[0] = gaussianRandom(0, 0.005f) + 0.003f * Math.sin(2 * Math.PI * 8 * t);
values[1] = gaussianRandom(0, 0.005f) + 0.002f * Math.sin(2 * Math.PI * 7 * t);
values[2] = gaussianRandom(0, 0.005f) + 0.004f * Math.sin(2 * Math.PI * 9 * t);
```

**磁力计（静止状态）**�?```java
// 地磁场参考值（按纬度调整）
// 北美地区典型值：x�?5, y�?15, z�?5（μT�?float baselineX = 25.0f, baselineY = -15.0f, baselineZ = 45.0f;
// 高斯白噪�?σ=0.3
values[0] = baselineX + gaussianRandom(0, 0.3f);
values[1] = baselineY + gaussianRandom(0, 0.3f);
values[2] = baselineZ + gaussianRandom(0, 0.3f);
```

**触摸联动（触摸瞬间）**�?```java
// 触摸事件触发时，加速度计注入冲�?// 冲击模型：高斯衰减脉�?float impact = 1.5f * Math.exp(-elapsedTime / 0.05f); // 50ms 衰减
values[0] += impact * touchDirectionX;
values[1] += impact * touchDirectionY;
// 陀螺仪同步注入旋转
gyroValues[2] += 0.1f * Math.exp(-elapsedTime / 0.05f);
```

**多传感器一致�?*（物理关系约束）�?```java
// 重力 = 加速度计低通滤�?gravity = lowPassFilter(accelerometer, alpha=0.8);
// 线性加速度 = 加速度�?- 重力
linearAccel = accelerometer - gravity;
// 旋转向量 = 加速度�?+ 陀螺仪 + 磁力�?融合
rotationVector = sensorFusion(accelerometer, gyroscope, magnetometer);
```

#### 10.3.4 活动模式（模拟不同状态）

支持切换不同活动模式，避免数据过于规律：

| 模式 | 特征 | 触发条件 |
|------|------|---------|
| `STILL` | 静止，微小抖�?| 默认 |
| `WALKING` | 步行，加速度周期性波�?1.5-2.5Hz | 定时切换�?API 触发 |
| `HANDHELD` | 手持，持续抖�?| 默认 |
| `TILTING` | 倾斜，重力轴变化 | API 触发 |
| `POCKET` | 口袋，距离传感器近，光线�?| API 触发 |

### 10.4 方案 A：Java �?Hook（补�?17�?
#### 10.4.1 修改文件

`frameworks/base/core/java/android/hardware/SystemSensorManager.java`

#### 10.4.2 Hook �?
```java
// 1. SensorEventQueue.dispatchSensorEvent（数据分发入口）
//    拦截所有传感器事件，替换为 SensorSpoofer 生成的数�?
// 2. SystemSensorManager.registerListenerImpl
//    记录 App 订阅的传感器类型，通知 SensorSpoofer 开始生成对应数�?```

#### 10.4.3 核心逻辑

```java
// SystemSensorManager.java
@Override
protected void onSensorChanged(SensorEvent event) {
    if (SpoofOverride.isSensorSpoofEnabled()) {
        SensorFrame spoofed = SensorSpoofer.getFrame(event.sensor.getType());
        if (spoofed != null) {
            System.arraycopy(spoofed.values, 0, event.values, 0, event.values.length);
            event.timestamp = spoofed.timestamp;
            event.accuracy = spoofed.accuracy;
        }
    }
    // 分发�?App �?listener
    for (SensorEventListener listener : listeners) {
        listener.onSensorChanged(event);
    }
}
```

#### 10.4.4 覆盖范围

- 所�?Java/Kotlin App 调用 `SensorManager.registerListener()`
- 所有使�?`SensorManager.getDefaultSensor()` �?App
- 不覆�?NDK 直接调用 ASensorManager �?native App

### 10.5 方案 B：HAL 层虚拟传感器（补�?18�?
#### 10.5.1 修改位置

`hardware/libhardware/modules/sensors/`（新增虚拟传感器 HAL 模块�?
或修改现有传感器 HAL：`device/google/redfin/sensors/`（按机型目录�?
#### 10.5.2 实现方式

新建虚拟传感�?HAL 共享�?`sensors.spoof.so`，替代真�?HAL�?
```cpp
// sensors_spoof.cpp
// 实现 sensors_module_t 接口
// open_sensors() 返回虚拟设备
// poll() 返回 SensorSpoofer 生成的数�?
static int poll__poll(struct sensors_poll_device_t *dev,
                      sensors_event_t* data, int count) {
    // �?SensorSpoofer（通过 binder 或共享内存）获取模拟数据
    // 转换�?sensors_event_t 返回
    int n = SensorSpooferClient::poll(data, count);
    return n;
}
```

#### 10.5.3 /dev/input 注入

对于直接�?`/dev/input/eventN` �?App（少数高风控 App），需额外处理�?
```cpp
// 方式 1：修�?input HAL，注入伪造事�?// 方式 2：修�?EventHub.java，拦�?/dev/input 读取
// 方式 3：创建虚�?/dev/input 设备节点
```

#### 10.5.4 SELinux 策略

新增 `spoof_sensor.te`�?```
# 允许 system_server 注入传感器数�?allow system_server sensorservice_service:service_manager find;
allow system_server input_device:chr_file rw_file_perms;

# 允许 SensorSpoofer 访问 /dev/input
allow spoof_sensor_t input_device:dir r_dir_perms;
allow spoof_sensor_t input_device:chr_file rw_file_perms;
```

#### 10.5.5 覆盖范围

- 所�?NDK native App 调用 `ASensorManager_getDefaultSensor()`
- 直接�?`/dev/input/eventN` �?App
- 覆盖�?100%

### 10.6 新增 API

#### 10.6.1 控制传感器模�?
```
POST /api/sensor
```

**请求�?*�?```json
{
  "enabled": true,
  "mode": "HANDHELD",
  "sensors": ["accelerometer", "gyroscope", "magnetometer"]
}
```

**响应**�?```json
{
  "code": 0,
  "data": {
    "enabled": true,
    "mode": "HANDHELD",
    "activeSensors": 6,
    "updateRate": 50
  }
}
```

#### 10.6.2 获取当前状�?
```
GET /api/sensor
```

**响应**�?```json
{
  "code": 0,
  "data": {
    "enabled": true,
    "mode": "HANDHELD",
    "activeSensors": ["accelerometer", "gyroscope", "magnetometer", "gravity", "linear_acceleration", "rotation_vector"],
    "updateRate": 50,
    "uptime": 3600
  }
}
```

### 10.7 新增源码文件

| 文件 | 路径 | 说明 |
|------|------|------|
| `SensorSpoofer.java` | `frameworks/base/services/core/java/com/android/server/spoof/` | 传感器数据生成服�?|
| `SensorFrame.java` | `frameworks/base/core/java/android/spoof/` | 数据帧模型（Parcelable�?|
| `sensors_spoof.cpp` | `hardware/libhardware/modules/sensors/` | 虚拟传感�?HAL |
| `spoof_sensor.te` | `system/sepolicy/private/` | SELinux 策略 |
| `17_SensorManager.md` | `patches/` | 补丁文档：Java �?Hook |
| `18_SensorHAL.md` | `patches/` | 补丁文档：HAL 层虚拟传感器 |

### 10.8 性能影响

| �?| 影响 |
|----|------|
| CPU 占用 | +1-3%�?0Hz 数据生成 + 高斯噪声计算�?|
| 内存占用 | +2-5MB（数据缓冲区�?|
| 电池续航 | -2-5%（持续运行数据生成） |
| 传感器响应延�?| <5ms（可接受�?|

**优化**�?- �?App 订阅传感器时，SensorSpoofer 休眠
- 高斯噪声预生成池（避免实时计算）
- 数据生成线程优先级低�?UI 线程

### 10.9 验证方法

| 验证�?| 方法 |
|--------|------|
| 传感器数�?| 安装「Device Info HW」App，查看传感器列表 |
| 加速度计静止�?| 静置 30 秒，z 轴应 �?.8 ± 噪声 |
| 手持抖动 | 用「Sensor Box」App 查看实时波形，应�?5-12Hz 抖动 |
| 触摸联动 | 触摸屏幕时，加速度计应有冲击响�?|
| 多传感器一致�?| 对比加速度计与重力传感器，应满足低通滤波关�?|
| TikTok 检�?| 录制视频上传，观察是否限流（无传感器模拟 vs 有） |

---

## 十一、FLAG_SECURE 禁用（scrcpy 投屏支持�?
### 11.1 背景与问�?
App 通过设置 `FLAG_SECURE` 标志禁止截屏/录屏，导�?scrcpy 投屏时这些页面黑屏：

| App | 是否黑屏 | 黑屏页面 |
|-----|---------|---------|
| TikTok | �?黑屏 | 视频播放页、登录页 |
| Temu | �?黑屏 | 支付页、部分页�?|
| Amazon | �?黑屏 | 支付�?|
| 银行�?| �?黑屏 | 全程 |
| Netflix | �?黑屏 | DRM 内容 |
| 桌面/设置 | �?正常 | 系统页面不设 |

**scrcpy 工作原理**�?```
scrcpy �?adb �?手机�?scrcpy-server �?SurfaceFlinger.captureScreen()
                                    �?编码 H.264 �?传回 PC
```
scrcpy �?SurfaceFlinger 的截�?API，当 surface 被标记为 `secure` 时，截屏返回黑屏�?
### 11.2 方案：SurfaceFlinger 层全局禁用 secure 标志

�?SurfaceFlinger 合成阶段，强制把所�?surface 当作�?secure 处理。最彻底，覆盖所有情况（�?native 层直接创建的 secure surface）�?
### 11.3 修改点（补丁 19�?
#### 11.3.1 主修改：SurfaceFlinger

**文件**：`frameworks/native/services/surfaceflinger/SurfaceFlinger.cpp`

**修改逻辑**�?```cpp
// 原逻辑：判�?layer 是否�?secure
bool SurfaceFlinger::isSecureLayer(const sp<Layer>& layer) const {
    return layer->isSecure();
}

// 修改为：永远返回 false，所�?surface 都当作非 secure
bool SurfaceFlinger::isSecureLayer(const sp<Layer>& layer) const {
    return false;
}
```

#### 11.3.2 辅助修改：WindowManagerService（可选）

**文件**：`frameworks/base/services/core/java/com/android/server/wm/WindowManagerService.java`

**修改逻辑**�?```java
// 在处理窗口属性时，过滤掉 FLAG_SECURE 标志
// 防止某些路径绕过 SurfaceFlinger 直接标记 surface
public void setSecureFlag(...) {
    // 直接 return，不做任何处�?    return;
}
```

#### 11.3.3 源头拦截：Window.java（可选，最保险�?
**文件**：`frameworks/base/core/java/android/view/Window.java`

**修改逻辑**�?```java
public void setFlags(int flags, int mask) {
    // 过滤�?FLAG_SECURE
    flags &= ~WindowManager.LayoutParams.FLAG_SECURE;
    mask &= ~WindowManager.LayoutParams.FLAG_SECURE;
    // 原逻辑继续
    ...
}
```

**三层修改的必要�?*�?- SurfaceFlinger 层是**必改**（核心）
- WindowManagerService �?Window.java �?*保险措施**（防止特殊路径绕过）
- 建议三层都改，确保彻�?
### 11.4 验证方法

| 验证�?| 方法 | 期望 |
|--------|------|------|
| TikTok 视频 | scrcpy 投屏，打开 TikTok 播放视频 | 正常显示，不黑屏 |
| Temu 支付�?| scrcpy 投屏，进�?Temu 支付�?| 正常显示 |
| 截屏测试 | `adb shell screencap /sdcard/test.png` | 截图正常，非黑屏 |
| 系统稳定�?| 长时间使�?scrcpy | 无崩�?ANR |

### 11.5 安全提示

禁用 FLAG_SECURE 后，所�?App 的敏感页面（支付、密码、视频）都能被截屏�?*仅在你自己的改机设备上使�?*，不要刷到日常用的手机上�?
### 11.6 新增源码文件

| 文件 | 路径 | 说明 |
|------|------|------|
| `19_SurfaceFlinger_FLAG_SECURE.md` | `patches/` | 补丁文档：SurfaceFlinger + WindowManagerService + Window.java 三层修改 |

补丁应用顺序更新为：01 �?02 �?03 �?10 �?04 �?05 �?06 �?07 �?13 �?08 �?11 �?12 �?14 �?15 �?09 �?16 �?17 �?18 �?**19**

---

## 十二、SELinux 策略

### 12.1 文件清单

| 文件 | 类型 | 作用 |
|------|------|------|
| `spoof_server.te` | 新增 | system_server �?spoof 持久目录的访问规�?|
| `spoof_file_contexts` | 追加 | `/persist/spoof/` 路径标签 |
| `spoof_property_contexts` | 追加 | `persist.spoof.*` 属性标�?|
| `spoof_property.te` | 追加 | `persist_spoof_prop` 类型声明 |
| `privapp-permissions-com.android.spoofmanager.xml` | 新增 | App priv-app 权限白名�?|

### 12.2 关键规则

- `SpoofManagerService` 运行�?system_server 进程（system_server 域），不新建独立�?- 定义 `persist_spoof_data_file` 类型，允�?system_server 读写 `/persist/spoof/`
- 定义 `persist_spoof_prop` 属性类型，允许 system_server `set_prop`
- 允许 system_server 执行 `tar`/`restorecon`（用�?App 数据备份还原�?
---

## 十三、编译与刷机

### 13.1 前置条件

| �?| 要求 |
|----|------|
| 编译�?| Linux（推�?Ubuntu 20.04+），�?2GB RAM（推�?64GB），�?50GB 磁盘 |
| AOSP 版本 | `android-14.0.0_r73`（Android 14 UpsideDownCake，Build AP2A.240905.003.F1） |
| 目标机型 | Pixel 系列（默�?Pixel 6 / oriole�?|
| 编译类型 | `userdebug` |
| Pixel 驱动 | �?https://developers.google.com/android/drivers 下载对应版本 |

### 13.2 部署步骤

**Step 1：同�?AOSP 源码 + 下载驱动**
```bash
mkdir -p ~/aosp && cd ~/aosp
repo init -u https://android.googlesource.com/platform/manifest -b android-14.0.0_r73
repo sync -c -j8 --no-tags --no-clone-bundle
# 下载 Pixel 6 驱动并运�?extract 脚本
```

**Step 2：复制新增文�?+ 合并 SELinux**
```bash
cd ~/amzos/aosp-spoof
chmod +x scripts/deploy.sh
./scripts/deploy.sh ~/aosp
```
> `deploy.sh` 自动完成文件复制�?SELinux 追加内容合并�?
**Step 3：手动应�?10 个补�?*
�?`patches/*.md` 文档，在 AOSP 源码对应文件中手动应用修改�?建议顺序�?1 �?02 �?03 �?10 �?04 �?05 �?06 �?07 �?08 �?09

**Step 4：增量编译验�?*
```bash
cd ~/aosp
source build/envsetup.sh
lunch aosp_oriole-userdebug
make -j$(nproc) libspoof_jni        # 验证 JNI
make -j$(nproc) SpoofManager        # 验证 App
make -j$(nproc) framework           # 验证 framework
```

**Step 5：全量编�?*
```bash
make -j$(nproc)                     # �?1-2 小时
```

**Step 6：刷入真�?*
```bash
adb reboot bootloader
fastboot flashing unlock             # 首次需解锁
fastboot flashall -W                 # -W �?userdata（首次）
# 后续增量：fastboot flashall
```

---

## 十四、验证方�?
### 14.1 自动化验�?
```bash
cd ~/amzos/aosp-spoof
chmod +x scripts/verify.sh
./scripts/verify.sh
```
> `verify.sh` 自动执行 8 类验证（服务/App/改机效果/SELinux/持久�?日志）并输出通过/失败汇总�?
### 14.2 验证清单

| 验证�?| 方法 | 期望 |
|--------|------|------|
| 服务启动 | `adb shell cmd spoof status` | 返回正常状�?|
| 机型指纹�?| `adb shell cmd spoof list-profiles` | 返回 135 机型 |
| 随机生成 | `adb shell cmd spoof random pixel_6` + `apply` | 一套自洽合法参�?|
| Build 属性改�?| `adb shell getprop ro.product.model` | 返回改机�?|
| 序列�?| `adb shell getprop ro.serialno` | 返回改机�?|
| ANDROID_ID | `adb shell settings get secure android_id` | 返回改机�?|
| IMEI | App `TelephonyManager.getImei()` | 返回改机�?|
| WiFi MAC | `adb shell ip link show wlan0` | 改机固定值（需重启�?|
| 重启持久 | 改机�?reboot 再查 | 改机值保�?|
| 恢复出厂持久 | factory reset 后查 | persist 配置仍生�?|
| 备份 | `cmd spoof backup -o /sdcard/b.spoofpkg -p com.x` | 生成文件�?config + App 数据 |
| 还原 | factory reset �?`cmd spoof restore /sdcard/b.spoofpkg` | 改机配置 + App 数据恢复 |
| App 数据完整�?| 还原后打开 App | 登录�?数据保留 |
| SELinux 无拒�?| `adb logcat \| grep avc` | �?denied |
| 系统 App UI | 手动操作各按�?| 7 项功能正�?|

---

## 十五、风险与对策

| 风险 | 概率 | 影响 | 对策 |
|------|------|------|------|
| ro.* 运行时不可改 | 高（预期�?| 改机值需重启生效 | buildinfo.sh �?build.prop 生成期注入；文档说明需重启 |
| AOSP 13 补丁语法过时 | �?| 编译失败 | �?AOSP 13 实际语法调整，参考已有同类文�?|
| `__system_property_update` 非公开 API | �?| JNI 编译失败 | 已注释该调用，仅�?`__system_property_set` |
| `privapp-permissions` 白名单遗�?| �?| App 启动被拒 | 编译期报错，按报错补�?|
| `buildinfo.sh` 路径变化 | �?| 补丁 09 无法应用 | �?`find build/ -name "*buildinfo*"` 确认 |
| Pixel persist 分区行为异常 | �?| 恢复出厂后配置丢�?| 改用 `/data/vendor/spoof/`，更�?SELinux 路径 |
| SafetyNet 硬件证明失败 | 高（预期�?| 部分 App 检测改�?| v1 范围外，需�?Keymaster HAL（v2�?|
| 编译机内存不�?| �?| 编译 OOM | swap 或加内存，至�?64GB RAM |
| OTA 更新覆盖改机 | �?| framework 修改被覆�?| persist 不受影响；建议关闭自�?OTA |
| 驱动版本不匹�?| �?| 刷机后无基带/WiFi | 严格�?`android-14.0.0_r73` 对应驱动�?|

---

## 十六、实施阶段规�?
| 阶段 | 目标 | 验证标准 |
|------|------|---------|
| **Phase A：环境准�?* | repo sync AOSP + 下载 Pixel 驱动 | `ls vendor/google_devices/oriole` 存在 |
| **Phase B：应用源码补�?* | 复制文件 + 合并 SELinux + 应用 10 个补�?| `grep -r "spoof" frameworks/base/ \| wc -l` �?20 |
| **Phase C：增量编译验�?* | 编译 JNI / App / framework | 产物 `.so` / `.apk` / `framework.jar` 生成 |
| **Phase D：全量编�?* | 生成 system.img | `out/target/product/oriole/system.img` 存在 |
| **Phase E：真机刷�?* | 刷入 Pixel | `adb devices` 识别设备 |
| **Phase F：功能验�?* | 执行验证清单 | 10 项验证全部通过 |
| **Phase G：问题排�?* | 修复编译/运行问题 | 稳定运行 |

---

## 十七、假设与决策

| �?| 决策 | 理由 |
|----|------|------|
| AOSP 版本 | Android 14 (`android-14.0.0_r73`) | 主流稳定，Pixel 6 系列最后支持版本；社区生态完善 |
| 目标机型 | Pixel 6 (oriole) 为默认基�?| 用户拥有哪个 Pixel 就用对应 codename |
| 编译类型 | `userdebug` | 需 root/ADB 调试 |
| 配置存储 | `/persist/spoof/spoof_config.json` | survive factory reset |
| App 数据备份 | root `tar` 打包 `/data/data/<pkg>` | �?`adb backup` 可靠且无确认弹窗 |
| App 语言 | Java | 与服务代码一致；Kotlin 需 stdlib 进镜�?|
| App UI 框架 | 原生 `Theme.Material.Light` | 系统 App 不能依赖 androidx |
| 可编�?key 来源 | App 端硬编码 `SpoofKeys` | 不改�?AIDL；key 集合稳定 |
| 补丁格式 | `.md` 文档�?before/after | �?unified diff 易读，不依赖行号 |
| 异步方式 | `Executor` + `Handler` | 系统 App 简单可�?|
| SafetyNet | v1 不处理硬件证�?| 需�?Keymaster HAL，列�?v2 |
| Bootloader | 需 `fastboot flashing unlock` | Pixel 可官方解�?|

---

## 十八、跨版本伪装能力与限制

改机系统天生支持跨版本伪装：在 AOSP 14 编译的设备上，可伪装成 Android 12/13/14 任意机型，反过来（升级伪装）则不可用。本章说明能力边界与检测盲区。

### 18.1 当前指纹库的版本覆盖

`profiles-database.json` 已包含跨版本机型：

| Android 版本 | SDK | 机型数 | 代表机型 |
|------|------|------|------|
| Android 14 | 34 | 1 | pixel_8 |
| Android 13 | 33 | 5 | pixel_6 / pixel_7 / pixel_7_pro / pixel_5 / pixel_4a |
| Android 12 | 31-32 | 80+ | samsung_s22 / xiaomi_13 / oneplus_11 等 |
| Android 11 | 30 | 少量 | 部分老旧二线品牌 |

### 18.2 技术原理

改机核心是 [SpoofOverride](file:///d:/project/android/amzos/aosp-spoof/frameworks/base/core/java/android/spoof/SpoofOverride.java) 进程内 key-value 覆盖层。所有版本相关属性均可覆盖：

```java
// App 调用 Build.VERSION.SDK_INT 时
// 拦截点先查 SpoofOverride.get("ro.build.version.sdk")
// 命中则返回覆盖值（如 31 表示 Android 12），未命中返回真实值（34）
```

| 属性 | 作用 | 示例覆盖值（伪装 Android 12） |
|------|------|------|
| `ro.build.version.release` | Build.VERSION.RELEASE | `"12"` |
| `ro.build.version.sdk` | Build.VERSION.SDK_INT | `31` |
| `ro.build.fingerprint` | 完整指纹 | `google/oriole/oriole:12/...` |
| `ro.build.id` | Build.ID | `SP1A.210812.016` |
| `ro.build.version.security_patch` | 安全补丁日期 | `2022-01-05` |
| `ro.build.description` | 描述 | `...user/release-keys` |

App 层读取的所有版本信息都会命中拦截点返回覆盖值。

### 18.3 伪装方向可用性分级

| 伪装方向 | App 检测难度 | 实际可用性 | 建议 |
|---------|------|------|------|
| **同版本伪装**（AOSP 14 → 假装 Android 14 机型） | 几乎无法检测 | ✅ 完美 | 首选 |
| **降级伪装**（AOSP 14 → 假装 Android 13） | 仅 Play Integrity 可检测 | ✅ 多数 App 通过 | 推荐 |
| **降级伪装**（AOSP 14 → 假装 Android 12） | 同上 | ✅ 多数 App 通过 | 可用 |
| **降级到 Android 11 及以下** | 部分 App 行为异常 | ⚠️ 谨慎 | 不推荐 |
| **升级伪装**（AOSP 14 → 假装 Android 15） | App 调用 15 的 API 会崩溃 | ❌ 不可用 | 禁止 |

### 18.4 降级伪装的检测盲区

虽然 App 层看到的版本是伪装的，但底层行为仍是真实 AOSP 14。以下是改机无法掩盖的差异：

| 检测维度 | 真实情况 | App 能否检测 | 风险等级 |
|---------|---------|------|------|
| **Build 属性**（SDK_INT/fingerprint） | ✅ 已覆盖，App 看到伪装版本 | ❌ 无法直接检测 | 低 |
| **SafetyNet/Play Integrity 硬件证明** | Keymaster HAL 返回真实 Android 14 证书 | ✅ 可检测 | **高** |
| **Native API 行为** | Camera2/Sensor HAL 2.0 是 Android 14 实现 | ⚠️ 高级 App 可推断 | 中 |
| **Kernel 版本** | `uname -r` 返回 AOSP 14 内核 | ⚠️ 需 root 才能读 | 低 |
| **SELinux 策略版本** | Android 14 策略比 12 严格 | ⚠️ 极少数 App 检测 | 低 |
| **新 API 行为** | Android 14 才有的 API（如 Photo Picker）实际可用 | ✅ App 以为没有但实测可用 | 中 |

### 18.5 为什么不能升级伪装

AOSP 14 设备伪装成 Android 15 会出现致命问题：
- App 检测到 `SDK_INT=35`，会尝试调用 Android 15 才有的 API
- 但系统实际是 Android 14，这些 API 不存在 → `NoSuchMethodError` 崩溃

**降级伪装则相对安全**：App 检测到 `SDK_INT=31`，只会走 fallback 路径，不会调用高版本 API。

### 18.6 实践建议

| 场景 | 推荐策略 | 理由 |
|------|---------|------|
| **主流量产场景**（电商/社交/工具） | AOSP 14 + 伪装 Android 13 机型（如 Pixel 7 on Android 13） | 兼容性最好，多数 App 不检查 Play Integrity |
| **高风控场景**（银行/支付） | AOSP 14 + 伪装 Android 14 机型（如 Pixel 8） | 避免版本不一致被检测 |
| **需要兼容老 App** | AOSP 14 + 伪装 Android 12 机型 | 老 App 仅支持低版本，降级后可正常运行 |
| **避免升级伪装** | ❌ 不要伪装成比真实系统更高的版本 | 会导致 App 崩溃 |

### 18.7 关键结论

1. **能用**：AOSP 14 编译的改机系统可伪装成 Android 12/13/14 任意机型，指纹库已支持
2. **降级优于升级**：从 AOSP 14 降到 12/13 是安全的，反过来不行
3. **首选同版本**：如果目标 App 没有特殊版本要求，优先伪装成 Android 14 机型（如 pixel_8），检测面最小
4. **Play Integrity 是天花板**：硬件证书证明会暴露真实版本，但绝大多数普通 App 不检查此项

---

## 十九、交付物清单

### 19.1 代码与配置文件（41 个）

| 类别 | 数量 | 路径 |
|------|------|------|
| Framework AIDL/Manager | 4 | `frameworks/base/core/java/android/spoof/` |
| 系统服务 | 2 | `frameworks/base/services/core/java/com/android/server/spoof/` |
| JNI | 1 | `frameworks/base/services/core/jni/` |
| SELinux 策略 | 5 | `system/sepolicy/{private,public}/` |
| 机型指纹�?| 1 | `system/etc/spoof/profiles.json`�?0 机型�?|
| 系统 App | 15 | `packages/apps/SpoofManager/` |
| 部署脚本 | 2 | `scripts/deploy.sh` + `scripts/verify.sh` |

### 19.2 文档（21 个）

| 类别 | 数量 | 说明 |
|------|------|------|
| 补丁参考文�?| 19 | `patches/01-19_*.md` |
| 部署说明 | 1 | `README.md` |
| 方案文档 | 1 | 本文�?|

### 19.3 PC 端工具（3 个）

| 文件 | 说明 |
|------|------|
| `tools/web/index.html` | Web 管理后台（浏览器打开即可用） |
| `tools/python/batch_manager.py` | Python 批量管理脚本 |
| `tools/python/requirements.txt` | Python 依赖清单 |

### 19.4 最终交付
1. AOSP 定制源码（含新增/修改文件），可独立编译出 `aosp_oriole-userdebug` 镜像
2. `SpoofManager` 系统 App（APK 内置�?system image�?3. `cmd spoof` ADB 工具
4. `profiles.json` 机型指纹库（135 机型 / 36 品牌�?5. 部署脚本（`deploy.sh` + `verify.sh`�?6. 完整文档（方案文�?+ 10 个补丁文�?+ README�?7. `/persist/spoof/spoof.log` 落地日志

---

## 附录：关键路径速查

```
aosp-spoof/
├── frameworks/base/
�?  ├── core/java/android/spoof/          # AIDL + Manager + Config + Override
�?  └── services/core/
�?      ├── java/com/android/server/spoof/ # Service + ShellCommand
�?      └── jni/                           # spoof_jni.cpp
├── packages/apps/SpoofManager/            # 系统 App�?5 个文件）
├── patches/                               # 10 �?AOSP 修改补丁文档
├── scripts/
�?  ├── deploy.sh                          # 部署脚本（Phase B 自动化）
�?  └── verify.sh                          # 验证脚本（Phase F 自动化）
├── system/
�?  ├── etc/spoof/profiles.json            # 135 机型指纹�?�?  └── sepolicy/                          # 5 �?SELinux 策略文件
└── README.md                              # 部署说明
```
