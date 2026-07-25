# AOSP 13 → AOSP 14 改机补丁迁移清单

> 本文档评估所有改机补丁在 AOSP 14 (`android-14.0.0_r73`) 上的兼容性，并给出迁移操作指引。
> 评估范围：补丁 01-10（核心改机）+ 补丁 17/18/19（传感器 / FLAG_SECURE）。

## 一、版本切换摘要

| 项 | AOSP 13（旧） | AOSP 14（新） |
|----|--------------|--------------|
| 分支 | android-13.0.0_r83 | android-14.0.0_r73 |
| Build ID | TQ3A.230805.001 | AP2A.240905.003.F1 |
| Android 版本 | 13 (Tiramisu) | 14 (UpsideDownCake) |
| SDK | 33 | 34 |
| JDK | 11 | 17（强制） |
| Python | 3.6+ | 3.8+ |
| 编译内存 | ≥32GB | ≥64GB 推荐 |

## 二、补丁兼容性总览

| 补丁号 | 目标文件 | 兼容性 | 风险点 | 迁移动作 |
|--------|---------|--------|--------|---------|
| 01 | SystemServer.java | ✅ 完全兼容 | startOtherServices 结构未变 | 直接套用，确认 import 路径 |
| 02 | Context.java | ✅ 完全兼容 | SERVICE 常量区未变 | 直接套用 |
| 03 | frameworks/base/Android.bp | ⚠️ 需调整 | AIDL 编译配置调整 | 核对 aidl.include 语法 |
| 04 | Build.java | ✅ 完全兼容 | 静态字段未变 | 直接套用 |
| 05 | SystemProperties.java | ✅ 完全兼容 | get() 签名未变 | 直接套用 |
| 06 | SettingsProvider.java | ⚠️ 需调整 | call() 路由实现有调整 | 重新定位拦截点 |
| 07 | PhoneInterfaceManager.java | ✅ 完全兼容 | 方法签名基本未变 | 直接套用，注意权限加严 |
| 08 | WifiInfo.java | ✅ 完全兼容 | getMacAddress 未变 | 直接套用 |
| 09 | buildinfo.sh | 🔴 高风险 | 路径/内容可能变化 | find 确认后再改 |
| 10 | services/core/Android.bp | ✅ 完全兼容 | cc_library_shared 语法未变 | 直接套用 |
| 17 | SystemSensorManager.java | ⚠️ 需调整 | 签名/分发逻辑变化 | 重新核对 Hook 点 |
| 18 | sensors HAL | 🔴 高风险 | Sensor HAL 2.0 引入 | 重写 HAL 模块 |
| 19 | SurfaceFlinger.cpp | 🔴 高风险 | BufferLayer 重构 | 重新定位 isSecureLayer |

## 三、逐补丁详细评估

### 补丁 01：SystemServer
- **目标文件**：`frameworks/base/services/java/com/android/server/SystemServer.java`
- **兼容性**：✅ 完全兼容
- **AOSP 14 变化**：`startOtherServices()` 方法结构保持稳定，`mSystemServiceManager.startService(...)` 调用模式未变。`TimingsAndLog` 仍为局部变量类型。
- **迁移动作**：按原补丁在 `startOtherServices()` 末尾、`WifiService` 注册附近插入即可。确认 `import com.android.server.spoof.SpoofManagerService;` 在 import 区。
- **验证方法**：编译后 `adb shell service list | grep spoof` 应出现 `spoof` 服务。

### 补丁 02：Context
- **目标文件**：`frameworks/base/core/java/android/content/Context.java`
- **兼容性**：✅ 完全兼容
- **AOSP 14 变化**：`XXX_SERVICE` 常量区无结构调整，新增的 `SPOOF_SERVICE = "spoof"` 可直接并列。
- **迁移动作**：在 `WINDOW_SERVICE` / `ACTIVITY_SERVICE` 附近添加常量。
- **验证方法**：编译期 `@SystemService(Context.SPOOF_SERVICE)` 注解能解析。

### 补丁 03：frameworks/base/Android.bp
- **目标文件**：`frameworks/base/Android.bp`
- **兼容性**：⚠️ 需调整
- **AOSP 14 变化**：AOSP 14 对 AIDL 编译配置做了调整，`aidl: { include: [...] }` 语法可能迁移到 `srcs` 中显式声明 `.aidl`，或改用 `filegroup` 收集（如 `framework-aidl`）。Soong 模块 `framework` / `framework-minus-apex` 的 srcs glob 规则也有微调。
- **迁移动作**：
  1. `find frameworks/base -name Android.bp` 后定位 `framework` 模块定义；
  2. 确认 `core/java/**/*.java` glob 是否仍覆盖 `android/spoof/`，若改显式列表则手动加 `SpoofManager.java` / `SpoofConfig.java` / `SpoofOverride.java`；
  3. 将 `ISpoofManager.aidl` 加入 `framework-aidl` filegroup 或 `srcs` 的 AIDL 段；
  4. 验证 `out/.../framework.jar` 含 `android.spoof.SpoofManager`。
- **验证方法**：`javap -classpath out/target/common/obj/JAVA_LIBRARIES/framework_intermediates/classes.jar android.spoof.SpoofManager`。

### 补丁 04：Build
- **目标文件**：`frameworks/base/core/java/android/os/Build.java`
- **兼容性**：✅ 完全兼容
- **AOSP 14 变化**：`Build.java` 静态字段（MODEL/BRAND/MANUFACTURER/DEVICE/PRODUCT/HARDWARE/FINGERPRINT/ID/DISPLAY/TYPE/TAGS/BOARD/BOOTLOADER）及 `getSerial()` 签名基本未变。`CPU_ABI` 派生逻辑保持。
- **迁移动作**：按原补丁将每个 `SystemProperties.get(...)` 包裹为 `SpoofOverride.get(key, ...)`，`getSerial()` 入口查 `SpoofOverride.getOverride("ro.serialno")`。
- **验证方法**：`adb shell getprop ro.product.model` 与 `adb shell dumpsys spoof` 一致；App 读取 `Build.MODEL` 返回改机值。

### 补丁 05：SystemProperties
- **目标文件**：`frameworks/base/core/java/android/os/SystemProperties.java`
- **兼容性**：✅ 完全兼容
- **AOSP 14 变化**：`get(String, String)` 与 `get(String)` 重载签名未变，`native_get` 内部实现无影响。
- **迁移动作**：按原补丁添加 `isSpoofedKey()` 白名单方法，在两个 `get` 重载入口查 `SpoofOverride.getOverride(key)`。
- **验证方法**：`adb shell cmd spoof apply` 后 App 调用 `SystemProperties.get("ro.product.model")` 返回改机值。

### 补丁 06：SettingsProvider
- **目标文件**：`frameworks/base/services/core/java/com/android/server/providers/SettingsProvider.java`
- **兼容性**：⚠️ 需调整
- **AOSP 14 变化**：AOSP 14 对 `SettingsProvider` 的 `call()` 方法路由和 `Secure` 表读取路径有重构，`GET_secure` 字符串常量可能改为枚举或新增中间层。`lookupValue` 流程调整。
- **迁移动作**：
  1. 重新阅读 AOSP 14 `SettingsProvider.call()` 实现，定位 `ANDROID_ID` 实际返回路径；
  2. 优先在 `call()` 入口拦截 `"GET_secure"` + `Settings.Secure.ANDROID_ID`；
  3. 若 call 路由已改，改为在 `SecureSettings.getSetting` / `lookupValue` 分支拦截；
  4. 拦截命中时返回 `Bundle(1)` 含 `Settings.NameValueTable.VALUE`。
- **验证方法**：App `Settings.Secure.getString(getContentResolver(), Settings.Secure.ANDROID_ID)` 返回 `persist.spoof.android_id` 值。

### 补丁 07：PhoneInterfaceManager
- **目标文件**：`frameworks/opt/telephony/src/java/com/android/internal/telephony/PhoneInterfaceManager.java`
- **兼容性**：✅ 完全兼容
- **AOSP 14 变化**：`getDeviceId` / `getImei` / `getMeid` / `getSubscriberId` / `getLine1Number` / `getIccSerialNumber` 方法签名基本未变；AOSP 14 对 `READ_PRIVILEGED_PHONE_STATE` 权限校验加严，但拦截点在权限校验之后，不影响。
- **迁移动作**：在各方法入口查 `SpoofOverride.getOverride("persist.spoof.<key>")`，命中即返回。双卡按原补丁区分 `imei` / `imei2`。
- **验证方法**：`adb shell cmd spoof set imei <fake>` 后 App `TelephonyManager.getImei()` 返回伪造值。

### 补丁 08：WifiInfo
- **目标文件**：`frameworks/opt/net/wifi/service/java/com/android/server/wifi/WifiInfo.java`
- **兼容性**：✅ 完全兼容
- **AOSP 14 变化**：`getMacAddress()` 方法保持，`mMacAddress` 字段未变。随机 MAC 逻辑有微调但不影响拦截点。
- **迁移动作**：在 `getMacAddress()` 入口查 `persist.spoof.wifi_mac`，命中返回。BSSID 拦截可选。
- **验证方法**：App `WifiInfo.getMacAddress()` 返回 `persist.spoof.wifi_mac` 值。

### 补丁 09：buildinfo.sh
- **目标文件**：`build/make/tools/buildinfo.sh`
- **兼容性**：🔴 高风险
- **AOSP 14 变化**：AOSP 14 对 build/make 工具链有调整，`buildinfo.sh` 路径可能迁移或拆分（如 `build/make/tools/buildinfo/`），属性 echo 顺序、变量名（`$PRODUCT_MODEL` 等）可能有变。Bazel 迁移也可能影响。
- **迁移动作**：
  1. 先执行 `find build/ -name "*buildinfo*"` 确认实际路径；
  2. 阅读新版本脚本，确认变量赋值与 echo 结构；
  3. 在脚本开头插入 `/persist/spoof/spoof_config.json` 读取逻辑（sed/grep 提取 `ro.*` overrides）；
  4. 对每个 `ro.*` echo 改用 `spoof_or_default` 函数；
  5. 若路径已拆分为多个脚本，需在每个脚本分别注入。
- **验证方法**：编译后 `out/target/product/<device>/system/build.prop` 含改机值；`adb shell getprop ro.product.model` 返回改机值。

### 补丁 10：services/core/Android.bp
- **目标文件**：`frameworks/base/services/core/jni/Android.bp` + `frameworks/base/services/core/Android.bp`
- **兼容性**：✅ 完全兼容
- **AOSP 14 变化**：`cc_library_shared` 语法未变，`jni_libs` / `required` 引用机制保持。
- **迁移动作**：按原补丁新增 `libspoof_jni` 的 `cc_library_shared` 定义，并在 `services.core` 的 `jni_libs`（或 `required`）加入引用。
- **验证方法**：`out/target/product/<device>/system/lib64/libspoof_jni.so` 存在；`adb shell ls /system/lib64/ | grep spoof_jni`。

## 四、新增补丁（传感器、FLAG_SECURE）

### 补丁 17：SystemSensorManager（Java 层 Hook）
- **目标文件**：`frameworks/base/core/java/android/hardware/SystemSensorManager.java`
- **兼容性**：⚠️ 需调整
- **AOSP 14 变化**：AOSP 14 改了 `SystemSensorManager` 部分方法签名，`SensorEventQueue.dispatchSensorEvent` 分发逻辑调整，`registerListenerImpl` 可能有访问权限变化。`onSensorChanged` 钩子点需重新核对。
- **迁移动作**：
  1. 重新阅读 AOSP 14 `SystemSensorManager.java`，定位事件分发入口；
  2. 在 `dispatchSensorEvent` 或等价点插入 `SensorSpoofer.getFrame()` 替换；
  3. 在 `registerListenerImpl` 记录订阅类型，通知 `SensorSpoofer` 启动数据生成；
  4. 注意 AOSP 14 可能新增 `flush` / `triggerEvent` 路径，一并处理。
- **验证方法**：安装「Device Info HW」/「Sensor Box」查看传感器实时波形，加速度计静止 z 轴 ≈9.8 ± 噪声，手持抖动 5-12Hz。

### 补丁 18：sensors HAL（HAL 层虚拟传感器）
- **目标文件**：`hardware/libhardware/modules/sensors/` 或 `device/<vendor>/<device>/sensors/`
- **兼容性**：🔴 高风险
- **AOSP 14 变化**：AOSP 14 引入 Sensor HAL 2.0（HIDL/AIDL）调整，`sensors_module_t` 接口与 `sensors_poll_device_t` 可能有版本差异，`/dev/input` 注入路径 SELinux 策略加严。
- **迁移动作**：
  1. 确认目标设备 Sensor HAL 版本（1.0 / 2.0）；
  2. 重写 `sensors.spoof.so` 适配对应 HAL 接口（2.0 需实现 `ISensors` HIDL/AIDL）；
  3. `poll()` 改为从 `SensorSpooferClient` 拉取并转换为 `sensors_event_t`；
  4. `/dev/input` 注入需补 `spoof_sensor.te`，注意 AOSP 14 SELinux neverallow 规则；
  5. 优先用方案 A（补丁 17）覆盖 Java App，方案 B 仅对 NDK native App 补强。
- **验证方法**：NDK native App 调用 `ASensorManager_getDefaultSensor` 读取到模拟数据；TikTok 上传视频不限流。

### 补丁 19：SurfaceFlinger FLAG_SECURE 禁用
- **目标文件**：`frameworks/native/services/surfaceflinger/SurfaceFlinger.cpp` + `WindowManagerService.java` + `Window.java`
- **兼容性**：🔴 高风险
- **AOSP 14 变化**：AOSP 14 重构了 SurfaceFlinger BufferLayer，`isSecureLayer` 方法位置/签名可能变化（可能迁移至 `Layer` / `BufferLayer` 子类），secure 标志判定逻辑分散到多个路径。`WindowManagerService` / `Window.java` 的 `FLAG_SECURE` 处理也有调整。
- **迁移动作**：
  1. `grep -rn "isSecure\|FLAG_SECURE\|setSecure" frameworks/native/services/surfaceflinger/` 定位新位置；
  2. 核心修改：让 secure 判定恒返回 false（若方法已迁移，在子类对应方法改）；
  3. 辅助修改 `WindowManagerService.setSecureFlag(...)` 直接 return；
  4. 源头 `Window.java.setFlags()` 过滤 `FLAG_SECURE` 位；
  5. 三层都改确保彻底（防止特殊路径绕过）。
- **验证方法**：scrcpy 投屏 TikTok 视频页/Temu 支付页不黑屏；`adb shell screencap /sdcard/test.png` 截图正常非黑屏。

## 五、迁移执行顺序

建议按依赖关系分阶段应用（与原方案顺序基本一致，新增 17/18/19 置后）：

1. **基础层**：01 → 02 → 03 → 10（服务注册、常量、AIDL/JNI 编译）
2. **拦截层**：04 → 05 → 06 → 07 → 08（Build / SystemProperties / Settings / Telephony / WiFi）
3. **属性生成层**：09（buildinfo.sh，高风险最后处理）
4. **增强层**：17 → 18 → 19（传感器 / HAL / FLAG_SECURE，按风险升序）

> 09 / 18 / 19 为高风险，建议在 01-08 全部编译验证通过后再单独处理，便于隔离问题。

## 六、编译验证

### 环境准备
```bash
# JDK 17（AOSP 14 强制）
java -version   # 应为 17.x
# Python 3.8+
python3 --version
# 编译内存建议 ≥64GB
```

### 编译命令
```bash
source build/envsetup.sh
lunch <device>-userdebug   # 如 aosp_crosshatch-userdebug
make -j$(nproc) framework services
# 完整镜像
make -j$(nproc)
```

### 逐项验证
| 验证项 | 命令 | 期望 |
|--------|------|------|
| 服务注册 | `adb shell service list \| grep spoof` | 出现 spoof |
| Build 属性 | `adb shell getprop ro.product.model` | 改机值 |
| ANDROID_ID | `adb shell settings get secure android_id` | 改机值 |
| IMEI | `adb shell service call iphonesubinfo 1` | 改机值 |
| WiFi MAC | App 读 `WifiInfo.getMacAddress()` | 改机值 |
| 传感器 | Device Info HW 波形 | 模拟数据 |
| FLAG_SECURE | scrcpy 投屏 TikTok | 不黑屏 |

## 七、回滚方案

若 AOSP 14 迁移失败，按以下步骤回退到 AOSP 13：

### 1. 源码回退
```bash
# 切回 AOSP 13 分支
cd <aosp-root>
repo init -b android-13.0.0_r83
repo sync -l   # 本地同步，避免重新下载
# 或直接切到本地已有的 AOSP 13 manifest
```

### 2. 补丁回退
- 删除所有 `frameworks/base/core/java/android/spoof/` 新增文件；
- 删除 `frameworks/base/services/core/java/com/android/server/spoof/` 目录；
- 删除 `frameworks/base/services/core/jni/spoof_jni.cpp`；
- `git checkout -- <各补丁目标文件>` 还原修改；
- 删除 `hardware/libhardware/modules/sensors/sensors.spoof.*`；
- 删除 `system/sepolicy/private/spoof_*.te`。

### 3. 编译验证
```bash
source build/envsetup.sh
lunch <device>-userdebug
make -j$(nproc)
```

### 4. 数据保留
- `/persist/spoof/spoof_config.json` 与 `/persist/spoof/backups/` 在回滚后仍可用（persist 分区不随系统回退清除）；
- 改机配置兼容 AOSP 13 与 14（JSON 格式无版本依赖）。

### 5. 风险提示
- 回滚需重刷 AOSP 13 完整镜像（boot/system/vendor）；
- `/data` 分区若已由 AOSP 14 写入新格式数据，回滚后建议恢复出厂；
- 备份好 `/persist/spoof/` 后再操作。
