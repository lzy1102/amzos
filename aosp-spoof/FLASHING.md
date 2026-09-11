# AMZOS 刷机指南（Pixel 6 / 6 Pro）

> 适用镜像：`aosp_oriole-ap2a-userdebug`（Pixel 6）/ `aosp_raven-ap2a-userdebug`（Pixel 6 Pro），AOSP 14 `AP2A.240905.003.F1`。
> 只涉及真机刷写；无真机时用模拟器，见文末「无真机方案」。
> 刷入的镜像是 userdebug + test-keys，**必须解锁 bootloader**。

---

## 一、准备

### 1.1 软硬件清单

| 项 | 说明 |
|----|------|
| PC | Windows（推荐）或 Linux，安装最新 [platform-tools](https://developer.android.com/tools/releases/platform-tools)（`fastboot --version` ≥ 34，需支持 `fastboot-info.txt`） |
| Windows 驱动 | [Google USB 驱动](https://developer.android.com/studio/run/win-usb)（bootloader 模式下设备识别为 `Android Bootloader Interface`） |
| 数据线 | 原装或能传数据的 USB 线（纯充电线不行） |
| 手机 | Pixel 6（oriole）/ Pixel 6 Pro（raven），电量 > 50% |
| 镜像 | 编译机 `/root/out-pixel/target/product/{oriole,raven}/` 下的 `*.img`（约 2.3G） |

### 1.2 从编译机拉取镜像（Windows 端刷机）

```powershell
# PowerShell：只拉需要刷的 *.img，约 2.3G
scp -r root@<编译机IP>:/root/out-pixel/target/product/oriole/*.img D:\amzos-images\oriole\
# Pixel 6 Pro 换成 .../raven/
```

或在编译机上打包后下载：

```bash
tar -C /root/out-pixel/target/product/oriole -czf /tmp/oriole-images.tar.gz *.img
```

> 也可以把手机插到编译机上直接刷，见 3.3。

---

## 二、解锁 bootloader（仅首次，会清空手机数据）

1. 手机：设置 → 关于手机 → 连点「版本号」7 次，开启开发者选项。
2. 开发者选项 → 打开「OEM 解锁」和「USB 调试」。（「OEM 解锁」为灰色时先联网等一会儿再进）
3. 进入 bootloader：`adb reboot bootloader`，或关机后按住 **电源 + 音量减**。
4. 解锁：
   ```bash
   fastboot devices               # 应能看到序列号
   fastboot flashing unlock       # 手机上用音量键选 UNLOCK，电源键确认
   ```
5. 重启后开机画面会出现解锁警告（橙色状态），属正常。

> 解锁会清空全部数据。已解锁过的手机跳过本节。

---

## 三、刷入

### 3.1 一键全量（推荐）

```bash
cd D:\amzos-images\oriole            # 或编译机产物目录
fastboot devices
fastboot flashall -w                 # 首次刷入：清 userdata；之后去掉 -w 保留数据
```

- `fastboot flashall` 自动读取产物目录的 `fastboot-info.txt`，按顺序完成：
  `boot → dtbo → pvmfw → vendor_boot → vbmeta → vbmeta_system → (重启 fastbootd) → update-super → system → system_ext → product → vendor → vendor_dlkm → system_other`，`-w` 时再清 `userdata/metadata`。
- 中途会自动重启到 **fastbootd**（屏幕显示 fastbootd 界面），不要拔线。
- Pixel 6 Pro 换成 raven 目录，流程完全一致。
- 官方 `flash-all` 会另刷 `bootloader`/`radio`，`fastboot flashall` **不会**；一般无需刷（设备已带对应版本），需要时见 3.4。
- 首次开机约 2–5 分钟。

### 3.2 增量刷写（只改了 framework / App）

物理分区在 bootloader 模式刷：

```bash
fastboot flash boot boot.img
fastboot flash vendor_boot vendor_boot.img
fastboot flash dtbo dtbo.img
fastboot flash vbmeta vbmeta.img          # 改了 system/vendor 必须同步刷（AVB 校验）
fastboot flash vbmeta_system vbmeta_system.img
```

逻辑分区（system / system_ext / product / vendor / vendor_dlkm）必须在 **fastbootd** 刷：

```bash
fastboot reboot fastboot            # 进入 fastbootd
fastboot flash system system.img
fastboot flash vendor vendor.img
fastboot reboot
```

> 主要改机逻辑都在 `system.img`（framework.jar + system_server）。为避免漏刷 vbmeta/update-super 导致无法开机，日常优先直接 `fastboot flashall`（不带 `-w`，数据保留）。

### 3.3 编译机直刷（手机插编译机 USB）

```bash
export ANDROID_PRODUCT_OUT=/root/out-pixel/target/product/oriole
/root/out-pixel/host/linux-x86/bin/fastboot devices
/root/out-pixel/host/linux-x86/bin/fastboot flashall -w
```

### 3.4 单独刷 bootloader / radio（可不做）

```bash
fastboot flash bootloader bootloader.img
fastboot reboot-bootloader
fastboot flash radio radio.img
fastboot reboot-bootloader
```

---

## 四、刷后验证

```bash
adb devices                          # 等待开机完成
adb shell getprop sys.boot_completed  # = 1
adb shell service check spoof         # Service spoof: found
adb shell cmd spoof status
adb shell cmd spoof get ro.product.model
adb shell getprop ro.build.fingerprint
```

下发改机参数、备份/还原流程见：
- [README 4.5 新建环境 + 跨设备迁移](../README.md)
- [aosp-spoof README 七、HTTP API](README.md)

重启后配置应保持（`/persist/spoof/`，无 persist 分区时回退 `/data/system/spoof/`）。

---

## 五、救砖 / 回滚

1. 能进 bootloader：重新刷本仓库镜像 `fastboot flashall -w`。
2. 进不去系统也进不去 bootloader：进 recovery（电源 + 音量加）双清；仍不行刷 Google 官方工厂包：
   <https://developers.google.com/android/images>（oriole / raven，「Flash-all」脚本）。
3. 想恢复上锁：确认已刷全原厂镜像后 `fastboot flashing lock`（上锁会清数据）。

---

## 六、常见问题

| 现象 | 处理 |
|------|------|
| `fastboot devices` 无设备 | 换线/USB 口；Windows 装 Google USB 驱动；先 `adb reboot bootloader` 再试 |
| `error: ANDROID_PRODUCT_OUT not set` | 在产物目录执行，或 `export ANDROID_PRODUCT_OUT=/root/out-pixel/target/product/oriole`（Windows：`set ANDROID_PRODUCT_OUT=D:\amzos-images\oriole`） |
| `Partition not found` / `Sending 'system' FAILED` | 逻辑分区要在 fastbootd 刷：`fastboot reboot fastboot` |
| `flashall` 卡在 `update-super` | 重进 fastbootd 重试；仍失败先 `fastboot wipe-super super_empty.img` 再 `fastboot flashall -w` |
| 刷完无法开机 / AVB、dm-verity 报错 | 单独刷过 system/vendor 但没同步刷 vbmeta → 用 `fastboot flashall` 全套重刷 |
| 开机后 `service check spoof` 找不到 | 确认刷的是最新产物（对照 `build_fingerprint.txt`）；`adb logcat -b all \| grep -i spoof` 看报错 |
| 改了 Build.* 属性没生效 | Zygote 预加载，改机后需重启：`adb reboot` |
| 「OEM 解锁」开关是灰的 | 联网后重试；部分运营商机需等待或不可解锁 |

---

## 七、无真机方案（模拟器）

模拟器不需要刷机，镜像直接用 `OUT_DIR`：

```bash
cd /root/aosp
export OUT_DIR=/root/out-emu
source build/envsetup.sh && lunch sdk_phone64_x86_64-ap2a-userdebug
bash scripts/emu_autoverify.sh     # 自动启动 AVD aosp_test + 改机验证
```

- 模拟器启动镜像是 `system-qemu.img`（内含 super）。改动 system/vendor 后需 `m systemimage` 重打该镜像，只 `m superimage` 不会刷新模拟器启动镜像。
- 远程连接模拟器：`adb connect <编译机IP>:5555`（编译机上用 socat 把 5555 转发出来）。
- 已知限制：仅 `lib/arm64-v8a` 的 APK 无法在 x86_64 模拟器安装（`INSTALL_FAILED_NO_MATCHING_ABIS`）；旧版 QtScrcpy 不支持 Android 14 投屏。
