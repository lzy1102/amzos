# AOSP 改机系统 — 部署说明

> 本目录 `aosp-spoof/` 按 AOSP 真实路径组织所有新增/修改文件。在 Linux 编译机上 `repo sync` 后，将本目录内容复制到 AOSP 源码树对应位置，按 `patches/` 手动修改现有文件，即可编译刷入真机。

---

## 一、前置条件

| 项 | 要求 |
|----|------|
| 编译机 | Linux（推荐 Ubuntu 22.04+），≥64GB RAM，≥500GB 磁盘 |
| AOSP 版本 | `android-14.0.0_r73`（Android 14 UpsideDownCake，Build AP2A.240905.003.F1） |
| 目标机型 | Pixel 系列（默认 Pixel 6 / oriole；Pixel 6 系列最后支持到 r73） |
| 编译类型 | `userdebug` |
| Java | OpenJDK 17（AOSP 14 强制要求） |
| Python | 3.8+（AOSP 14 要求） |
| Pixel 驱动 | 从 https://developers.google.com/android/drivers 下载对应版本 |

### 1.1 同步 AOSP 源码
```bash
mkdir -p ~/aosp && cd ~/aosp
repo init -u https://android.googlesource.com/platform/manifest -b android-14.0.0_r73
repo sync -c -j8 --no-tags --no-clone-bundle
```

### 1.2 下载 Pixel 6 驱动
下载 oriole 对应 `android-14.0.0_r73`（Build AP2A.240905.003.F1）的 vendor 驱动包，解压运行：
```bash
./extract-google_devices-oriole.sh
./extract-qcom-oriole.sh
# 产物落入 vendor/google_devices/ 与 vendor/qcom/
```

> **驱动可用性提示**：Pixel 6 系列在 AOSP 14 的最后一版驱动对应 `AP2A.240905.003.F1`（2024-09-05）。若 Google Drivers 页面未列出该 build，可回退到 `android-14.0.0_r52`（UQ1A.240705.004，2024-07-05）—— 该版本的 Pixel 6 驱动包确认可用。

### 1.3 可刷机型支持表（AOSP 14 `android-14.0.0_r73`）

按 Google 官方驱动支持情况，Pixel 机型在 AOSP 14 上的可刷性：

| 机型 | codename | 支持 | 最后一版驱动 Build | lunch 目标 |
|------|----------|------|---------------------|-----------|
| Pixel 8 Pro | husky | ✅ 完整 | AP2A.240905.003.D1 | `aosp_husky-userdebug` |
| Pixel 8 | shiba | ✅ 完整 | AP2A.240905.003.D1 | `aosp_shiba-userdebug` |
| Pixel 8a | akita | ✅ 完整 | AP2A.240905.003.E1 | `aosp_akita-userdebug` |
| **Pixel 7 Pro** | cheetah | ✅ 完整 | AP2A.240905.003 | `aosp_cheetah-userdebug` |
| **Pixel 7** | panther | ✅ 完整 | AP2A.240905.003 | `aosp_panther-userdebug` |
| Pixel 7a | lynx | ✅ 完整 | AP2A.240905.003 | `aosp_lynx-userdebug` |
| Pixel Fold | felix | ✅ 完整 | AP2A.240905.003 | `aosp_felix-userdebug` |
| Pixel Tablet | tangorpro | ✅ 完整 | AP2A.240905.003 | `aosp_tangorpro-userdebug` |
| **Pixel 6** | oriole | ✅ 完整 | AP2A.240905.003.F1 | `aosp_oriole-userdebug` |
| Pixel 6 Pro | raven | ✅ 完整 | AP2A.240905.003.F1 | `aosp_raven-userdebug` |
| Pixel 6a | bluejay | ✅ 完整 | AP2A.240905.003 | `aosp_bluejay-userdebug` |
| Pixel 5a 5G | barbet | ⚠️ 仅早期版本 | ~AP1A.240305.019 | `aosp_barbet-userdebug` |
| Pixel 5 | redfin | ⚠️ 仅早期版本 | ~AP1A.240305.019 | `aosp_redfin-userdebug` |
| Pixel 4a (5G) | bramble | ⚠️ 仅早期版本 | ~AP1A.240305.019 | `aosp_bramble-userdebug` |
| **Pixel 4a** | sunfish | ❌ 不支持 | 无 AOSP 14 驱动 | 需降到 AOSP 13 |

**机型选择建议**：

| 场景 | 推荐机型 | 理由 |
|------|---------|------|
| **首选** | Pixel 7 / 7 Pro | AOSP 14 驱动支持到 2024-09，Google 官方更新到 2025-10，社区 ROM 资源丰富 |
| **性价比** | Pixel 6 / 6 Pro | 二手价低（~¥800-1200），AOSP 14 r73 完整驱动 |
| **长期维护** | Pixel 8 系列 | 官方更新到 2030，但二手价高（~¥2500+） |

> **项目指纹库现状**：`profiles-database.json` 中已有 5 款 Pixel（pixel_6 / pixel_7 / pixel_7_pro / pixel_5 / pixel_4a）。
> - pixel_6 / pixel_7 / pixel_7_pro：可直接刷 AOSP 14 r73
> - **pixel_5**：AOSP 14 仅早期版本（r1~r29）有驱动，建议保留在 AOSP 13 或更换为 Pixel 7a
> - **pixel_4a**：AOSP 14 无驱动，必须降到 AOSP 13 或从指纹库移除

### 1.4 编译服务器配置

#### 1.4.1 配置要求

| 项 | 最低（能编完，慢） | 推荐（流畅） | 高配（多机型并行） |
|----|------|------|------|
| CPU | 8 核 x86_64 | **16 核** | 32+ 核 |
| 内存 | 32 GB（会频繁 swap） | **64 GB** | 128 GB |
| 磁盘 | 250 GB SSD | **500 GB NVMe SSD** | 1 TB NVMe |
| OS | Ubuntu 20.04 | **Ubuntu 22.04 LTS** | Ubuntu 22.04/24.04 |
| Java | OpenJDK 17 | OpenJDK 17 | OpenJDK 17 |
| Python | 3.8+ | 3.10+ | 3.10+ |
| 首次编译 | ~3-4 小时 | **~1-2 小时** | ~30-60 分钟 |
| 增量编译 | ~20 分钟 | **~5-10 分钟** | ~2-3 分钟 |

#### 1.4.2 云服务器方案（无需自购物理机）

| 云厂商 | 推荐规格 | 配置 | 月费（按需） | 备注 |
|--------|---------|------|------|------|
| 阿里云 | ecs.g7.4xlarge | 16 vCPU / 64 GB / 500 GB ESSD | ~¥1500-2000 | 国内访问 googlesource 需代理 |
| 腾讯云 | SA5.4XLARGE32 | 16 vCPU / 64 GB / 500 GB SSD | ~¥1400-1800 | 同上 |
| AWS | c5.4xlarge | 16 vCPU / 32 GB（加 swap 到 64） | ~$300/月 | us-east-1 访问 googlesource 快 |
| **AWS** | **m5.8xlarge** | 32 vCPU / 128 GB / 500 GB gp3 | ~$600/月 | 推荐，编译最快 |
| GCP | n2-standard-16 | 16 vCPU / 64 GB / 500 GB SSD | ~$400/月 | 同区域访问 googlesource 最快 |
| **Hetzner**（德国） | **AX41-NVMe** | 物理机 Ryzen 5950X / 64GB / 2TB NVMe | **~€60/月** | **性价比之王** |

#### 1.4.3 自建物理机方案（长期用更划算）

| 部件 | 推荐配置 | 预算 |
|------|---------|------|
| CPU | AMD Ryzen 9 5950X（16C32T）或 Intel i9-13900K | ¥3000-4000 |
| 主板 | X570 / Z790 | ¥1500 |
| 内存 | **64GB DDR4**（2×32GB）或 128GB | ¥1500-3000 |
| 系统盘 | 500GB NVMe SSD（三星 980 Pro） | ¥500 |
| 数据盘 | 1TB NVMe SSD（存放 AOSP 源码 + out/） | ¥800 |
| 电源 | 750W 金牌 | ¥600 |
| 机箱+散热 | 中塔 + 240 水冷 | ¥600 |
| **整机** | | **¥8000-10000** |

#### 1.4.4 环境初始化脚本

```bash
# 1. 安装依赖（Ubuntu 22.04）
sudo apt update
sudo apt install -y git-core gnupg flex bison gperf build-essential \
  zip curl zlib1g-dev gcc-multilib g++-multilib libc6-dev-i386 \
  lib32ncurses5-dev x11proto-core-dev libx11-dev lib32z1-dev libgl1-mesa-dev \
  libxml2-utils xsltproc unzip fontconfig ccache openjdk-17-jdk python3

# 2. 配置 ccache（大幅加速增量编译）
export USE_CCACHE=1
export CCACHE_EXEC=/usr/bin/ccache
export CCACHE_DIR=~/.ccache
ccache -M 50G    # 分配 50GB ccache

# 3. 配置 swap（内存不足时兜底，64GB 内存可跳过）
sudo fallocate -l 32G /swapfile
sudo chmod 600 /swapfile && sudo mkswap /swapfile && sudo swapon /swapfile

# 4. 调高文件描述符上限（AOSP 编译需要）
ulimit -n 4096
```

#### 1.4.5 方案选择建议

| 场景 | 推荐方案 | 理由 |
|------|---------|------|
| **短期试水**（编译 1-2 次验证） | AWS m5.8xlarge 按小时计费 | ~$0.9/小时，编译一次 2 小时约 $1.8，用完即释放 |
| **短期高性价比** | Hetzner AX41-NVMe | €60/月物理机 16 核 64GB，性价比无敌 |
| **长期使用**（6 个月+） | 自建物理机 | ¥8000-10000 一次投入，6 个月回本 |

> **不推荐**：8 核 16GB 的小机器 —— AOSP 14 编译会 OOM 或频繁 swap，1 次编译 6+ 小时。

#### 1.4.6 不同机型编译资源对比（16 核 64GB 基准）

| 机型 | 首次编译 | 增量编译 | 磁盘占用 |
|------|---------|---------|---------|
| Pixel 6 (oriole) | ~90 分钟 | ~8 分钟 | ~120 GB |
| Pixel 7 (panther) | ~100 分钟 | ~10 分钟 | ~130 GB |
| Pixel 8 (shiba) | ~110 分钟 | ~10 分钟 | ~140 GB |

> 多机型同时编译需按比例加内存（每机型约 +32GB）。

---

## 二、目录映射表

本目录 `aosp-spoof/<path>` 对应 AOSP 源码根 `<path>`。复制时保持相对路径不变。

### 新增文件（直接复制到 AOSP 树）

| 本目录路径 | AOSP 目标路径 | 说明 |
|-----------|--------------|------|
| `frameworks/base/core/java/android/spoof/ISpoofManager.aidl` | 同名 | AIDL 接口 |
| `frameworks/base/core/java/android/spoof/SpoofManager.java` | 同名 | 对外 Manager |
| `frameworks/base/core/java/android/spoof/SpoofConfig.java` | 同名 | 配置数据类 |
| `frameworks/base/core/java/android/spoof/SpoofOverride.java` | 同名 | 覆盖层 |
| `frameworks/base/services/core/java/com/android/server/spoof/SpoofManagerService.java` | 同名 | 系统服务 |
| `frameworks/base/services/core/java/com/android/server/spoof/PlayIntegritySpoofHook.java` | 同名 | Play Integrity binder 拦截 |
| `frameworks/base/services/core/java/com/android/server/spoof/PlayIntegrityClassHook.java` | 同名 | Play Integrity SDK 类 Hook |
| `frameworks/base/services/core/java/com/android/server/spoof/IntegrityNetInterceptor.java` | 同名 | Play Integrity 网络层拦截 + per-App 模板 |
| `frameworks/base/services/core/jni/com_android_server_spof_IntegrityNetInterceptor.cpp` | 同名 | native socket 层拦截（应对加固 App） |
| `frameworks/base/services/core/java/com/android/server/spoof/SpoofShellCommand.java` | 同名 | cmd spoof 工具 |
| `frameworks/base/services/core/jni/spoof_jni.cpp` | 同名 | JNI native 库 |
| `system/etc/spoof/profiles.json` | 同名 | 机型指纹库（12 机型） |
| `system/sepolicy/private/spoof_server.te` | 同名 | SELinux 策略 |
| `system/sepolicy/private/spoof_file_contexts` | 追加到 `file_contexts` | 文件上下文 |
| `system/sepolicy/private/spoof_property_contexts` | 追加到 `property_contexts` | 属性上下文 |
| `system/sepolicy/public/spoof_property.te` | 追加到 `property.te` | 属性类型 |
| `system/sepolicy/private/privapp-permissions-com.android.spoofmanager.xml` | 同名 | priv-app 权限白名单 |
| `packages/apps/SpoofManager/**` | 同名 | 改机管理 App |

### 需修改的现有文件（按 patches/ 文档手动改）

| 补丁文档 | 目标 AOSP 文件 |
|---------|---------------|
| `patches/01_SystemServer.md` | `frameworks/base/services/java/com/android/server/SystemServer.java` |
| `patches/02_Context.md` | `frameworks/base/core/java/android/content/Context.java` |
| `patches/03_frameworks_base_Android.bp.md` | `frameworks/base/Android.bp` |
| `patches/04_Build.md` | `frameworks/base/core/java/android/os/Build.java` |
| `patches/05_SystemProperties.md` | `frameworks/base/core/java/android/os/SystemProperties.java` |
| `patches/06_SettingsProvider.md` | `frameworks/base/services/core/java/com/android/server/providers/SettingsProvider.java` |
| `patches/07_PhoneInterfaceManager.md` | `frameworks/opt/telephony/src/java/com/android/internal/telephony/PhoneInterfaceManager.java` |
| `patches/08_WifiInfo.md` | `frameworks/opt/net/wifi/service/java/com/android/server/wifi/WifiInfo.java` |
| `patches/09_buildinfo_sh.md` | `build/make/tools/buildinfo.sh` |
| `patches/10_services_core_Android.bp.md` | `frameworks/base/services/core/jni/Android.bp` + `frameworks/base/services/core/Android.bp` |
| `patches/11_BluetoothAdapter.md` | `frameworks/base/core/java/android/bluetooth/BluetoothAdapter.java` |
| `patches/12_LocationManager.md` | `frameworks/base/services/core/java/com/android/server/location/LocationManagerService.java` |
| `patches/13_TelephonyManager.md` | `frameworks/base/telephony/java/android/telephony/TelephonyManager.java` |
| `patches/14_HardwareFeatures.md` | `frameworks/base/core/java/android/os/BatteryManager.java` 等 4 个文件 |
| `patches/15_AntiDetect.md` | `frameworks/base/services/core/java/com/android/server/providers/SettingsProvider.java` 等 |
| `patches/16_SpoofHttpServer.md` | `frameworks/base/services/core/java/com/android/server/spoof/SpoofManagerService.java` |
| `patches/17_SensorManager.md` | `frameworks/base/core/java/android/hardware/SystemSensorManager.java` |
| `patches/18_SensorHAL.md` | 新增 `hardware/libhardware/modules/sensors/` + `device.mk` |
| `patches/19_SurfaceFlinger_FLAG_SECURE.md` | `frameworks/native/services/surfaceflinger/SurfaceFlinger.cpp` 等 3 个文件 |
| `patches/20_NativePropHook.md` | `bionic/libc/system_properties/prop_spoof.cpp`（新增）+ `system_properties.cpp` + `Android.bp` |
| `patches/21_KeymasterHAL.md` | `hardware/interfaces/keymaster/4.1/default/KeymasterDevice.cpp`（Play Integrity BASIC） |
| `patches/22_AccountMigration.md` | 新增 `AccountExtractor.java` + `AutoLoginHelper.java`，备份格式 v2 |
| `patches/23_IdentitySlot.md` | 新增 `IdentitySlot.java` + AIDL 扩展 4 接口 + cmd spoof 4 子命令 |
| `patches/24_KeystoreIntercept.md` | 新增 `KeystoreSpoofHook.java` + `KeystoreDumper.java`，KeyStore 服务端拦截，跨设备 token 解密 |
| `patches/25_PlayIntegrityHook.md` | 新增 `PlayIntegritySpoofHook.java` + `PlayIntegrityClassHook.java` + 修改 `ContextImpl.java`，框架层拦截 Play Integrity API，伪造 STRONG PASS token |
| `patches/26_IntegrityNetIntercept.md` | 新增 `IntegrityNetInterceptor.java` + 修改 `SocketImpl.java`，网络层拦截 Play Integrity 后端验证请求，返回伪造"验证通过"响应 |

> 补丁应用顺序建议：01 → 02 → 03 → 10 → 04 → 05 → 06 → 07 → 08 → 09 → 11 → 12 → 13 → 14 → 15 → 16 → 17 → 18 → 19 → **20** → 21 → 22 → 23 → 24 → **25** → **26**
>
> Patch 20（native 属性 hook）建议紧跟 19 之后，是"免重启改机"的核心，影响后续所有 ro.* 生效时序。
>
> Patch 21（含 v2 升级）+ Patch 24 联动：Keymaster HAL dump 明文 → KeyStore 服务拦截 → 跨设备 token 解密。两补丁需配合应用。
>
> Patch 25（Play Integrity 拦截）+ Patch 26（网络层拦截）联动：三层防御体系覆盖 Play Integrity 全链路——binder 拦截（①）→ SDK 类 hook（②）→ 网络层拦截后端验证（③）。不需要真实 Pixel，不需要逆向每个 App。

---

## 三、部署步骤

### Step 1：复制新增文件到 AOSP 树
```bash
# 假设本 aosp-spoof 目录在 ~/amzos/aosp-spoof，AOSP 源码在 ~/aosp
cd ~/amzos/aosp-spoof

# 复制 framework 层文件
cp -r frameworks/base/core/java/android/spoof ~/aosp/frameworks/base/core/java/android/
mkdir -p ~/aosp/frameworks/base/services/core/java/com/android/server/spoof
cp frameworks/base/services/core/java/com/android/server/spoof/*.java ~/aosp/frameworks/base/services/core/java/com/android/server/spoof/
cp frameworks/base/services/core/jni/spoof_jni.cpp ~/aosp/frameworks/base/services/core/jni/

# 复制机型指纹库
mkdir -p ~/aosp/system/etc/spoof
cp system/etc/spoof/profiles.json ~/aosp/system/etc/spoof/

# 复制 SELinux 策略
cp system/sepolicy/private/spoof_server.te ~/aosp/system/sepolicy/private/
cp system/sepolicy/private/privapp-permissions-com.android.spoofmanager.xml ~/aosp/system/sepolicy/private/

# 复制系统 App
cp -r packages/apps/SpoofManager ~/aosp/packages/apps/
```

### Step 2：合并 SELinux 追加内容
```bash
# file_contexts 追加
cat system/sepolicy/private/spoof_file_contexts >> ~/aosp/system/sepolicy/private/file_contexts

# property_contexts 追加
cat system/sepolicy/private/spoof_property_contexts >> ~/aosp/system/sepolicy/private/property_contexts

# property.te 追加
cat system/sepolicy/public/spoof_property.te >> ~/aosp/system/sepolicy/public/property.te
```

### Step 3：按 patches/*.md 修改现有文件
逐个打开 `patches/` 下的 19 个文档（01-19），按其中的「修改前→修改后」代码片段，在 AOSP 源码对应文件中手动应用修改。建议按上方表格末尾的应用顺序执行。

建议顺序：01 → 02 → 03 → 10 → 04 → 05 → 06 → 07 → 08 → 09 → 11 → 12 → 13 → 14 → 15 → 16 → 17 → 18 → 19

### Step 4：编译
```bash
cd ~/aosp
source build/envsetup.sh
lunch aosp_oriole-userdebug      # Pixel 6；其他机型换 codename

# 先编 App 验证（可选）
make -j$(nproc) SpoofManager

# 全量编译
make -j$(nproc)
```
全量编译约 1-2 小时（取决于机器配置）。

> **本仓库编译机参考构建**：`scripts/build_pixel.sh`（Pixel 6）/ `scripts/build_raven.sh`（Pixel 6 Pro），
> `OUT_DIR=/root/out-pixel`，lunch `aosp_oriole-ap2a-userdebug`（BUILD_ID `AP2A.240905.003.F1`）；
> 模拟器用 `scripts/emu_autoverify.sh`，`OUT_DIR=/root/out-emu`。
> 产物在 `$OUT_DIR/target/product/<codename>/`：Pixel 为 `system.img` / `vendor.img` / `boot.img` / `vendor_boot.img` 等，
> 模拟器为 `system-qemu.img`（模拟器启动镜像，内含 super）。模拟器改 system/vendor 后需 `m systemimage` 重打该镜像。

### Step 5：刷入真机
```bash
# 0. 从编译机产物目录刷入时，先指定产物路径
export ANDROID_PRODUCT_OUT=/root/out-pixel/target/product/oriole   # raven 换 raven 目录

# 1. 解锁 bootloader（仅首次）
adb reboot bootloader
fastboot flashing unlock          # 手机上确认

# 2. 刷写（首次 -W 清 userdata）
fastboot flashall -w

# 3. 后续增量刷写（不清数据）
fastboot flashall
```

完整刷机指南（解锁、全量/增量、救砖、常见问题）：[FLASHING.md](FLASHING.md)。

---

## 四、验证

### 4.1 基础验证
```bash
# 检查改机服务是否启动
adb shell cmd spoof status

# 检查机型指纹库
adb shell cmd spoof list-profiles

# 随机生成改机配置
adb shell cmd spoof random pixel_6

# 应用并持久化
adb shell cmd spoof apply --persist

# 查看当前覆盖
adb shell cmd spoof get
```

### 4.2 改机效果验证
```bash
# Build 属性
adb shell getprop ro.product.model
adb shell getprop ro.build.fingerprint
adb shell getprop ro.serialno

# ANDROID_ID
adb shell settings get secure android_id

# WiFi MAC
adb shell ip link show wlan0
```

### 4.3 重启持久化验证
```bash
adb reboot
# 重启后再次检查，改机值应保持
adb shell cmd spoof status
adb shell getprop ro.product.model
```

### 4.4 备份/还原验证
```bash
# 备份（含某 App 数据）
adb shell cmd spoof backup -o /sdcard/bak.spoofpkg -p com.example.app

# 恢复出厂（验证 persist 持久化）
adb shell recovery --wipe_data

# 还原
adb shell cmd spoof restore /sdcard/bak.spoofpkg

# 检查 App 数据是否恢复
```

### 4.5 SELinux 检查
```bash
adb logcat | grep avc      # 应无 denied
```

---

## 五、App 使用

刷机后桌面出现「改机管理」图标，点击打开：

1. **参数总览**：30 项参数分行显示，真实值与改机值对照，已覆盖项标橙色圆点。
2. **手动编辑**：直接在每行 EditText 输入改机值。
3. **随机生成**：点「随机」→ 选机型 → 自动填充自洽参数 → 点「应用」生效。
4. **应用**：点「应用」→ 确认 → 持久化到 `/persist/spoof/spoof_config.json`，部分属性需重启。
5. **备份**：点「备份」→ 勾选 App + 输出路径 → 导出 `.spoofpkg`。
6. **还原**：点「还原」→ 输入 `.spoofpkg` 路径 → 还原配置 + App 数据。
7. **重置**：点「重置」→ 确认 → 清空覆盖恢复真实参数。

---

## 六、ADB 速查

```bash
adb shell cmd spoof get [key]              # 查看当前改机值（不带 key 查全部）
adb shell cmd spoof set <key> <value>      # 设置单项
adb shell cmd spoof random [profile]       # 随机生成
adb shell cmd spoof apply [--persist]      # 应用（--persist 持久化）
adb shell cmd spoof reset                  # 重置为真实参数
adb shell cmd spoof list-profiles          # 列出机型指纹
adb shell cmd spoof backup -o <path> -p <pkg1,pkg2>   # 备份
adb shell cmd spoof restore <path>         # 还原
adb shell cmd spoof save-slot <name> [-p pkg1,pkg2]  # 保存身份槽位
adb shell cmd spoof switch-slot <name>     # 切换身份槽位（免重启免重登）
adb shell cmd spoof list-slots             # 列出已保存槽位
adb shell cmd spoof delete-slot <name>     # 删除槽位
adb shell cmd spoof status                 # 服务状态
```

---

## 七、HTTP API 速查（端口 8765）

设备启动后由 `SpoofHttpServer` 在 system_server 内监听 `0.0.0.0:8765`，PC 通过局域网或 USB tethering 即可访问，无需 ADB。

**设计原则**：手机端只做"接收器"，PC 端管理程序从 param-server 拿到完整环境信息后，通过本接口一次性下发到手机。所有复杂逻辑（随机生成、参数自洽、批量管理）都在 PC 端完成。

**安全说明**：本服务不鉴权。设备部署在内网/局域网，由网络层（防火墙/VLAN）隔离公网访问。8765 端口仅对受信 PC 端管理程序开放，不暴露到公网。

> 实现见 [SpoofApiHandler.java](frameworks/base/services/core/java/com/android/server/spoof/SpoofApiHandler.java) 与 [patches/16_SpoofHttpServer.md](patches/16_SpoofHttpServer.md)。

### 7.1 端点列表（6 个）

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/ping` | 探活，附当前 profile 名 |
| GET | `/info` | 设备识别（serial/model/ip/port，PC 端批量识别用） |
| POST | `/create` | **新建环境**：接收从 param-server 拿到的完整环境信息，一次性应用 |
| POST | `/backup` | 备份当前环境（身份 + App 数据 + KeyStore 密钥 + 包元数据/权限 + 账户库/appops） |
| GET | `/download` | 下载备份文件到 PC（URL 参数 `path=/sdcard/master.spoofpkg`） |
| POST | `/restore` | **按路径还原**：body 传 `{"path":"..."}`；文件请先 `adb push` 到手机（不支持 HTTP 直传）。还原前会预检目标机 App，缺失/版本或签名不符时自动从 APK 目录安装；替换账户库时返回 `rebootRequired: true` |

### 7.2 核心接口：POST /create

支持**两种传参格式**：

**格式 A（扁平直传，推荐）**：param-server 返回的 JSON 原样传入，无需任何包装

```bash
# param-server 返回什么，手机就收什么，零转换
curl -s -H "X-API-Key: <key>" \
    "http://<param-server>:8000/api/v1/profiles/random?country=us&lat=37.7749&lon=-122.4194" \
  | curl -X POST -H "Content-Type: application/json" \
    http://<device-ip>:8765/create -d @-
```

**格式 B（结构化）**：需附加 keystore/sensor/locale 时用

```json
{
  "overrides": {"ro.product.model":"Pixel 7","imei":"...","latitude":37.7749,"...":"..."},
  "keystore": {"dump": true, "intercept": true, "attestOverride": true},
  "sensor": {"enabled": true, "mode": "WALKING"},
  "locale": {"timezone": "America/Los_Angeles", "language": "en", "country": "US"}
}
```

> **字段名说明**：`overrides` 的 key（或扁平模式下的所有 key）直接用 param-server 返回的字段名即可（如 `imei`、`android_id`、`latitude`），手机端内部会自动通过 `mirrorKey()` 转换为 `persist.spoof.imei` 等镜像属性。`ro.*` 开头的 key 会被 native 更新到共享内存。

| 字段 | 必填 | 说明 |
|------|------|------|
| `overrides` / 扁平 JSON | ✅ | 改机参数（含经纬度），来自 param-server |
| `keystore` | ❌ | KeyStore 开关（首次部署时设置） |
| `sensor` | ❌ | 传感器模拟模式（5 种：STILL/HANDHELD/WALKING/TILTING/POCKET） |
| `locale` | ❌ | 时区/语言（与经纬度匹配） |
| `integrityLevel` | ❌ | Play Integrity 拦截等级：`0`=关闭 / `1`=标准(电商) / `2`=增强(支付) / `3`=最大(加固支付，推荐) |
| `action` | ❌ | `"apply"`（默认）或 `"reset"`（清空所有覆盖） |

### 7.3 传感器模拟 AIDL 接口

除 HTTP `/create` 的 `sensor` 字段外，`SpoofManagerService` 通过 Binder 服务 `spoof` 暴露以下传感器模拟接口（`ISpoofManager.aidl`）：

| 接口 | 说明 |
|------|------|
| `generateSensorFrame(int sensorType)` | 生成一帧伪造传感器数据（返回 `SensorFrame`） |
| `setSensorEnabled(boolean enabled)` | 开启/关闭传感器模拟，持久化到 `persist.spoof.sensor_enabled` |
| `setSensorActivityMode(int mode)` | 设置活动模式：`0`=STILL / `1`=HANDHELD / `2`=WALKING / `3`=TILTING / `4`=POCKET |
| `injectSensorTouchImpulse()` | 注入触摸冲击脉冲 |

对应 `SensorSpoofer.java` 实现，与 Patch 17-18（SensorManager + SensorHAL 双层模拟）配合使用。

### 7.4 完整工作流

```bash
# 1. PC 端从 param-server 拿到环境信息（param-server 仍需鉴权）
#    可选：加 lat/lon 参数指定经纬度，省略则在国家坐标范围内随机
#    /profiles/random 返回扁平 JSON，直接就是 75 个字段

# 2. 直接管道传给手机 /create（零转换，最简流程）
curl -s -H "X-API-Key: <server-key>" \
    "http://<param-server>:8000/api/v1/profiles/random?country=us&profileId=pixel_7&lat=37.7749&lon=-122.4194" \
  | curl -X POST -H "Content-Type: application/json" \
    http://<device-ip>:8765/create -d @-
# → {"ok":true,"action":"apply","overrideCount":75}

# ---- 如需附加 keystore/sensor/integrityLevel，用结构化格式 ----
# PARAMS=$(curl -s -H "X-API-Key: <server-key>" \
#     "http://<param-server>:8000/api/v1/profiles/random?country=us&lat=37.7749&lon=-122.4194")
# jq -n --argjson p "$PARAMS" '{overrides:$p, keystore:{dump:true,intercept:true}, sensor:{enabled:true,mode:"WALKING"}, integrityLevel:3, locale:{timezone:"America/Los_Angeles",language:"en",country:"US"}}' \
#   | curl -X POST -H "Content-Type: application/json" http://<device-ip>:8765/create -d @-

# 3. 备份环境（登录 App 后执行）
curl -X POST -H "Content-Type: application/json" \
    http://<device-ip>:8765/backup \
    -d '{"path":"/sdcard/master.spoofpkg","packages":["com.amazon.mShop.android.shopping"]}'

# 4. 下载备份文件到 PC
curl http://<device-ip>:8765/download?path=/sdcard/master.spoofpkg -o master.spoofpkg

# 5. 上传并还原到其他设备（不支持 HTTP 直传；先 adb push 再按路径还原）
adb -s <other-device> push master.spoofpkg /sdcard/master.spoofpkg
curl -X POST -H "Content-Type: application/json" \
    http://<other-device-ip>:8765/restore \
    -d '{"path":"/sdcard/master.spoofpkg"}'
```

> **经纬度设置方式**：
> - **方式 A**（推荐）：请求 param-server 时加 `lat=xxx&lon=xxx` 参数，直接拿到带指定坐标的参数
> - **方式 B**：拿到参数后用 `jq '.latitude = 37.7749 | .longitude = -122.4194'` 修改后再下发

### 7.5 备份内容与还原前 APK 预检

`/backup` 生成的备份包（manifest v6）包含：

| 内容 | 说明 |
|------|------|
| App 数据 | `/data/user/0`（CE）、`/data/user_de/0`（DE）、`Android/data`、`Android/obb`、`Android/media` |
| 改机配置 | `config.json`（overrides，不含本机 realSnapshot） |
| KeyStore 密钥 | Keymaster HAL dump 的明文密钥镜像（需 `km_dump_keys`） |
| 包元数据 | 每个包的 `versionCode` / `versionName` / 签名 SHA-256 |
| 运行时权限 | 备份时已授权的危险权限列表 |
| 账户库 / appops / 特殊权限 | 见 [7.6](#76-系统级状态迁移账户库--appops--特殊权限) |

**备份包不携带 APK**，避免体积膨胀。`/restore` 开始前会逐个检查目标机上的包：

- 已安装且版本、签名与备份一致 → 直接还原数据；
- 缺失或版本/签名不符 → 从以下目录寻找 APK 并安装（按顺序）：
  1. `/persist/spoof/apks/`（或 `/data/system/spoof/apks/`）
  2. `/data/local/tmp/spoof_apks/`
  3. `/sdcard/spoof_apks/`
- 文件名优先 `<包名>.apk`；否则扫描目录内 APK，按包名 + 签名匹配，版本精确匹配优先；
- 找不到可用 APK → 跳过该包并写日志，**不会**先清数据再还原失败；
- 仅支持单 APK（base）。split APK / APKS / XAPK 暂不支持，需先在目标机安装好。

```bash
# 准备 APK（按包名命名最省事）
adb shell mkdir -p /data/local/tmp/spoof_apks
adb push app-release.apk /data/local/tmp/spoof_apks/com.example.app.apk
```

### 7.6 系统级状态迁移（账户库 / appops / 特殊权限）

`/backup` 额外保存：

- **AccountManager 账户库**：`/data/system_ce/0/accounts_ce.db`、`/data/system_de/0/accounts_de.db` 及 WAL/SHM（打包为 `system/accounts/`）；
- **appops**：各包的 op 与 mode（悬浮窗、精确闹钟、用量统计等）；
- **特殊权限**：已启用的无障碍服务、通知监听器、通知策略访问包。

`/restore` 会先把目标机现有账户库改名留底（`*.pre-restore-<ts>`），再写入备份库，并合并 appops/特殊权限。响应中的 `rebootRequired: true` 表示账户库已替换，**需重启设备**让 `AccountManagerService` 重新加载。

> 账户库里的 auth token 由 `TokenEncryptor` 使用设备绑定的 KeyStore 密钥加密。若该密钥没有镜像（在开启 `km_dump_keys` 之前创建），重启后 token 仍可能无法解密，只能保留账户名与密码 hash。App 自身的登录态主要依赖其私有目录数据 + Keystore 镜像。

### 7.7 KeyStore 迁移覆盖与限制

| 能力 | 状态 |
|------|------|
| `getKey` / `get` | 软件密钥（AES/HMAC/RSA/EC），无用户认证要求 |
| 生物识别门控密钥 | 可用：软件密钥天然没有 `setUserAuthenticationRequired` 限制 |
| `getCertificate` / `getCertificateChain` | 读取可选的 `.cert` / `.chain` 镜像文件 |
| HMAC 算法 | 按 `meta.digest` 选 `HmacSHA1/256/512` |
| StrongBox | **不可迁移**：密钥材料永不出安全芯片，只能靠 attestation 拦截让服务端接受新设备 |

> dump 覆盖范围取决于 HAL 暴露的 `key_material`：`importKey` 的明文密钥可可靠镜像；`generateKey` 得到的是 HAL 返回的 key blob，能否还原为 PKCS#8 取决于具体 Keymaster 实现。

### 7.8 其他端点示例

```bash
# 探活（PC 端发现设备用）
curl http://<device-ip>:8765/ping
# → {"status":"ok","profile":"pixel_7"}

# 设备识别（批量管理时识别具体设备）
curl http://<device-ip>:8765/info
# → {"serial":"PQ3000XX","model":"Pixel 7","ip":"192.168.1.100","port":8765}

# 重置（清空所有覆盖，恢复真实参数）
curl -X POST -H "Content-Type: application/json" \
    http://<device-ip>:8765/create -d '{"action":"reset"}'

# 下载备份文件（PC 端获取手机上的 .spoofpkg）
curl http://<device-ip>:8765/download?path=/sdcard/master.spoofpkg -o master.spoofpkg
```

### 7.9 错误响应

| HTTP Code | error 字段 | 触发场景 |
|-----------|-----------|---------|
| 400 | `bad_request` | 缺少必填参数（如 path） |
| 404 | `not_found` | 路径未注册 |
| 413 | `payload_too_large` | `Content-Length` > 1MB（文件请走 adb push，不经 HTTP） |
| 415 | `unsupported_media_type` | `/restore` 收到非 JSON body（不支持 HTTP 直传文件） |
| 500 | `internal` / `backup_failed` / `restore_failed` | 服务端异常，见 logcat `SpoofApiHandler` 标签 |

### 7.10 与 ADB 命令的对应关系

| HTTP API | 等价 ADB 命令 |
|----------|--------------|
| `POST /create {"overrides":{...}}` | `cmd spoof set <k> <v>` + `cmd spoof apply` |
| `POST /create {"action":"reset"}` | `cmd spoof reset` |
| `POST /backup` | `cmd spoof backup -o <path> -p <pkgs>` |
| `GET /download?path=...` | `adb pull <path>` |
| `POST /restore` | `cmd spoof restore <path>` |
| `GET /info` | `getprop ro.product.model` + `getprop ro.serialno` |

> **何时用 HTTP API**：批量管理多台设备、PC 端集成调度脚本、设备远离 PC 仅靠 WiFi/USB tethering 时。
> **何时用 ADB**：单台调试、首次刷机后验证、设备未接入局域网、身份槽位等高级功能（`cmd spoof save-slot` / `switch-slot`）。

### 7.11 安全建议

设备端 HTTP 服务不鉴权，依赖网络层隔离。生产部署建议：

- 将所有设备放入独立 VLAN / 子网，仅允许 PC 端管理机访问
- 路由器/防火墙规则：仅允许 <PC 管理机 IP> 访问 8765 端口
- 设备不接入公网 WiFi，使用独立 AP 或有线 USB tethering
- param-server（PC 端）仍保留 APIKey 鉴权，防止参数被未授权拉取

---

## 八、日志

改机操作日志落地到 `/persist/spoof/spoof.log`（survive 重启）：
```bash
adb shell cat /persist/spoof/spoof.log
```

实时查看服务日志：
```bash
adb logcat -s SpoofManagerService
```

---

## 九、常见问题

| 问题 | 原因 | 解决 |
|------|------|------|
| ro.* 属性改机不生效 | ro.* 为只读属性，运行时 setprop 无效 | 点「应用」后**重启**手机；重启后 buildinfo.sh / native update 生效 |
| `cmd spoof` 报命令不存在 | 服务未注册 | 检查 `patches/01_SystemServer.md` 是否正确应用，重新编译刷写 |
| App 闪退 | 未用 platform 签名或 sharedUserId 未生效 | 确认 `Android.bp` 的 `certificate: "platform"`；确认 `userdebug` 编译 |
| SELinux denied | 策略未合并 | 检查 Step 2 的 file_contexts / property_contexts / property.te 追加；`adb logcat \| grep avc` 看具体拒绝 |
| 备份的 App 数据还原后无法使用 | SELinux context 或属主错误 | 服务端已自动 `chown` + `restorecon`；若仍异常检查 `spoof.log` |
| ANDROID_ID 未改 | SettingsProvider 补丁未应用 | 按 `patches/06_SettingsProvider.md` 检查拦截点 |
| IMEI 未改 | PhoneInterfaceManager 补丁未应用 | 按 `patches/07_PhoneInterfaceManager.md` 检查 |
| 恢复出厂后改机配置丢失 | persist 分区被擦除 | 正常 persist survive factory reset；若被擦说明设备 persist 实现不同，改用 `/data/vendor/spoof/` 并更新 SELinux 路径 |
| 编译报错找不到 SpoofManager | AIDL 未注册 | 按 `patches/03_frameworks_base_Android.bp.md` 检查 AIDL 编译注册 |
| HTTP API 8765 不可达 | 启动失败或 SELinux 拒绝 tcp_socket | `adb logcat -s SpoofApiHandler SpoofHttpServer` 查异常；确认 `spoof_server.te` 已 allow `tcp_socket { create bind listen accept read write }` |
| HTTP API 返回 401 | `persist.spoof.api_key` 已设置但请求未带 key | 加 `-H "X-API-Key: <key>"`；或 `adb shell setprop persist.spoof.api_key ""` 清空（仅调试） |
| 改机后 ro.* 不生效需重启 | 未应用 Patch 20（native 属性 hook） | 应用 [patches/20_NativePropHook.md](patches/20_NativePropHook.md) 后 ro.* 运行时即时生效 |
| 还原后 App 账号掉线 | 跨设备 KeyStore 硬件绑定 | 同设备切回原身份用 `switch-slot`；跨设备见 [patches/22_AccountMigration.md](patches/22_AccountMigration.md) 自动填充 email |
| switch-slot 后 App 仍读旧值 | App 进程未重启，Build 静态字段未刷新 | switch-slot 内部已 force-stop，若仍异常手动 `am force-stop <pkg>` 后重开 |
| 跨设备还原 Amazon/Walmart token 失效 | 未启用 KeyStore dump+拦截 | `setprop persist.spoof.km_dump_keys 1` + `setprop persist.spoof.km_intercept_keys 1`，首次需 App 重新登录一次以 dump 密钥 |
| `/persist/spoof/keystore/` 为空 | App 部署前已生成密钥 | dump 只在生成时触发，需 App 退出登录后重新登录一次让 Keymaster 重新生成 |

---

## 十、安全注意事项

- 本系统仅用于合法的设备测试/开发场景。
- 改机后 SafetyNet / Play Integrity **硬件证书证明**会失败（v1 不处理 Keymaster HAL），基础 CTS 属性可通过。
- `/persist/spoof/spoof_config.json` 含真实设备快照，注意保护。
- 建议关闭系统自动 OTA，避免 framework 修改被覆盖。
