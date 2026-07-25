# Device Collector App

真机参数采集 Android App：读取设备 Build/CPU/Sensors/Battery/WiFi/Bluetooth/Screen 等信息，构造符合 `param-server` Profile 结构的 JSON，支持本地导出和 HTTP 上传。

适用于真机或云真机平台批量采集，扩充 `param-server` 的机型指纹库。

---

## 一、功能

- **一键采集**：读取 Build、BuildInfo、CPU、屏幕、传感器、电池、内存、存储等
- **本地导出**：保存 JSON 到 `/sdcard/Download/profiles/`
- **HTTP 上传**：POST 到 `param-server` 的 `/api/v1/profiles/upload`
- **三种触发方式**：
  1. UI 点击「采集」按钮
  2. ADB 启动带参数自动采集上传
  3. ADB 广播无界面采集（云真机平台首选）
- **运行时权限**：自动申请位置（WiFi MAC）、电话（IMEI）、蓝牙（MAC）权限

---

## 二、构建

### 方式 1：Android Studio（推荐）

1. 打开 Android Studio → `Open` → 选择 `collector-app/` 目录
2. 等待 Gradle 同步完成（首次会下载依赖）
3. `Build → Build Bundle(s) / APK(s) → Build APK(s)`
4. APK 输出在 `app/build/outputs/apk/release/app-release-unsigned.apk`（debug 版在 `app/build/outputs/apk/debug/app-debug.apk`）

### 方式 2：命令行

```bash
# 首次需要生成 Gradle Wrapper（若仓库未包含 gradlew）
gradle wrapper --gradle-version 8.2

# Debug 构建
./gradlew assembleDebug

# Release 构建（需配置签名）
./gradlew assembleRelease
```

**环境要求：**
- JDK 17
- Android SDK 34（compileSdk）
- Android Gradle Plugin 8.1.4
- Gradle 8.2+

---

## 三、使用

### 3.1 UI 模式（手动采集）

1. 安装 APK：`adb install -r app-debug.apk`
2. 启动 App，在「服务器配置」填写：
   - 服务器地址：`http://<param-server-ip>:8000`
   - API Key：与 `param-server` 的 `PARAM_SERVER_API_KEY` 一致
3. 点击「保存」→「测试连接」验证可达
4. 点击「采集设备信息」，授权弹窗全部允许
5. 点击「上传到服务器」或「导出 JSON」

### 3.2 ADB 自动模式（带界面）

```bash
adb shell am start -n com.collector.app/.MainActivity \
    --es server "http://192.168.5.10:8000" \
    --es apikey "your-secret-key" \
    --ez auto true
```

App 启动后 1 秒自动采集并上传，无需人工点击。

### 3.3 ADB 广播模式（无界面，云真机首选）

```bash
adb shell am broadcast -a com.collector.app.COLLECT \
    --es server "http://192.168.5.10:8000" \
    --es apikey "your-secret-key" \
    --ez upload true
```

- 仅采集：去掉 `--ez upload true`，JSON 落盘到 `/sdcard/Download/profiles/`
- 采集+上传：加上 `--ez upload true`
- 查看日志：`adb logcat -s CollectReceiver:* DeviceCollector:*`

### 3.4 批量采集脚本（云真机平台）

```python
import subprocess

# 云平台返回的设备序列号列表
DEVICE_SERIALS = ["device1", "device2", "device3"]
SERVER = "http://192.168.5.10:8000"
API_KEY = "your-secret-key"
APK_PATH = "./app-release.apk"

for serial in DEVICE_SERIALS:
    print(f"=== 处理 {serial} ===")
    # 1. 安装 APK
    subprocess.run(["adb", "-s", serial, "install", "-r", APK_PATH], check=True)
    # 2. 授予权限（避免每次弹窗）
    for perm in [
        "android.permission.ACCESS_FINE_LOCATION",
        "android.permission.READ_PHONE_STATE",
    ]:
        subprocess.run(["adb", "-s", serial, "shell", "pm", "grant",
                        "com.collector.app", perm])
    # Android 12+ 额外权限
    subprocess.run(["adb", "-s", serial, "shell", "pm", "grant",
                    "com.collector.app", "android.permission.BLUETOOTH_CONNECT"],
                   check=False)
    # 3. 触发采集并上传
    subprocess.run([
        "adb", "-s", serial, "shell", "am", "broadcast",
        "-a", "com.collector.app.COLLECT",
        "--es", "server", SERVER,
        "--es", "apikey", API_KEY,
        "--ez", "upload", "true",
    ], check=True)
    # 4. 验证日志
    subprocess.run(["adb", "-s", serial, "logcat", "-d", "-t", "50",
                    "-s", "CollectReceiver:*"])

# 完成后查询 param-server 机型总数
import requests
r = requests.get(f"{SERVER}/api/v1/models", headers={"X-API-Key": API_KEY})
print(f"当前机型总数: {r.json()['total']}")
```

---

## 四、采集字段

App 构造的 Profile JSON 完整对应 `param-server/internal/model/profile.go` 的 `Profile` 结构：

| 模块 | 字段 | 来源 |
|------|------|------|
| build | model / brand / manufacturer / device / name / board | `android.os.Build` |
| hardware | boot_hardware / hardware / bootloader / bootloader_build | `Build.*` + `getprop` |
| cpu | abi / abilist / abilist32 / abilist64 / arm64_features / variant | `Build.SUPPORTED_ABIS` + `getprop` |
| build_info | fingerprint / display_id / id / tags / type / user / host / date_utc / version_* | `Build.*` + `Build.VERSION.*` |
| screen | lcd_density / layout_size | `DisplayMetrics` + `Configuration` |
| hardware_features.battery | technology / capacity_mah / typical_voltage | `BatteryManager` + `/sys/class/power_supply/` |
| hardware_features.memory | total_bytes / total_gb | `ActivityManager.MemoryInfo` |
| hardware_features.data_block | total_bytes / total_gb | `StatFs` |
| hardware_features.sensors | name / type / vendor | `SensorManager.getSensorList(TYPE_ALL)` |
| wifi_oui | 前 3 字节 MAC | `WifiManager.getConnectionInfo().getMacAddress()` |

**字段限制说明：**
- Android 6+ 的 WiFi MAC 默认返回 `02:00:00:00:00:00`（系统隐私限制），需授予 `ACCESS_FINE_LOCATION` 才能读到真实 MAC
- Android 10+ 完全无法通过 App 读到真实 IMEI，App 不采集 IMEI（由 param-server 生成）
- Android 12+ 蓝牙 MAC 需 `BLUETOOTH_CONNECT` 运行时权限

---

## 五、项目结构

```
collector-app/
├── build.gradle                        # 顶层
├── settings.gradle
├── gradle.properties
├── gradle/wrapper/gradle-wrapper.properties
└── app/
    ├── build.gradle                    # App 模块
    ├── proguard-rules.pro
    └── src/main/
        ├── AndroidManifest.xml
        ├── java/com/collector/app/
        │   ├── MainActivity.java       # UI 主界面
        │   ├── DeviceCollector.java    # 采集核心
        │   ├── ProfileUploader.java    # HTTP 上传
        │   └── CollectReceiver.java    # ADB 广播接收器
        └── res/
            ├── layout/activity_main.xml
            ├── drawable/                # 图标 + 背景
            ├── mipmap-anydpi*/          # 启动图标
            └── values/                  # strings/colors/themes
```

---

## 六、常见问题

**Q1：为什么 WiFi MAC 是 `02:00:00:00:00:00`？**
A：Android 6+ 强制隐私化。需在系统设置或 ADB 授予 `ACCESS_FINE_LOCATION` 权限，且 App 处于前台时才能读到真实 MAC。云真机平台可用 `adb shell pm grant com.collector.app android.permission.ACCESS_FINE_LOCATION` 预授权。

**Q2：采集到的机型能立即用于参数生成吗？**
A：可以。`param-server` 收到上传后立即加入内存指纹库，下次调用 `/api/v1/profiles/random` 即可命中。

**Q3：上传后如何持久化？**
A：`param-server` 会将上传的 Profile 存入 SQLite 的 `meta` 表，重启服务后可通过启动加载恢复（当前版本仅内存生效，持久化用于审计；如需重启自动加载，扩展 `cmd/server/main.go` 启动时调 `ListUploadedProfiles` + `AddProfile`）。

**Q4：如何采集多台同型号设备？**
A：直接重复采集上传即可。`profileId` 相同时服务端覆盖更新，不同时新增。如需区分同型号不同 OTA，建议手动改 `profileId` 后缀（如 `samsung_SM-S928B_ota2`）。

**Q5：采集 App 本身会被检测到吗？**
A：会。这是普通用户级 App，采集的是真实设备属性，不会主动改机或隐藏自身。仅用于扩充指纹库，不用于运行时改机。
