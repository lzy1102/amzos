# Spoof Verifier（改机验证器）

AMZOS 自带验证器：以**普通 App（untrusted_app）视角**读取并展示当前设备的可伪造参数，用来确认改机系统是否真实生效。

与 `collector-app`（采集上传）不同，本 App 只做展示与导出；与系统内 `SpoofManager`（真实值 vs 覆盖值）互补——它验证的是「第三方 App 实际拿到的值」。

---

## 一、采集内容

| 分组 | 内容 |
|------|------|
| 改机服务 | `spoof` 服务是否注册 |
| Build 属性 | MODEL/BRAND/DEVICE/PRODUCT/FINGERPRINT/ID/DISPLAY/TAGS/TYPE/USER/HOST/BOOTLOADER/RADIO/SERIAL/CPU_ABI/SUPPORTED_ABIS/VERSION.* |
| 系统标识 | Android ID、Boot ID、内核版本、时区、语言/Locale、User-Agent、设备名 |
| 电话 / SIM | IMEI1/IMEI2、MEID、SubscriberId(IMSI)、Sim Serial(ICCID)、Line1、Sim/Network Operator(Name/CountryIso)、Network Type/Data Type、Phone Type、Roaming、SIM State、SIM 卡数量 |
| WiFi | SSID、BSSID、WifiInfo MAC、IP、Link Speed、RSSI、Frequency、Hidden SSID、wlan0 网卡 MAC |
| 蓝牙 | 名称、MAC、开关、已配对设备数 |
| 传感器 | 数量、加速度计/陀螺仪/磁场/光线/距离/计步器，含加速度计/陀螺仪/磁场实时读数 |
| 网络 | 活动网络传输类型、是否计费网络 |

> 未内置 GAID（需要 GMS ads 依赖）；需要 GAID 时可结合 pi.apk 或系统内 `SpoofManager`。

---

## 二、构建

### 方式 1：Android Studio / Gradle（常规）

```bash
cd verifier-app
./gradlew assembleRelease      # 或 assembleDebug
# 输出：app/build/outputs/apk/release/app-release-unsigned.apk
```

环境：JDK 17、Android SDK 34、AGP 8.1.4、Gradle 8.2+。本 App 无第三方依赖（纯 framework API）。

### 方式 2：编译机脚本（无 Gradle / 无网络）

`scripts/build_verifier.sh` 使用 AOSP 自带 aapt2/javac/d8/zipalign/apksigner 手工打包，并用 AOSP platform 密钥签名：

```bash
bash scripts/build_verifier.sh
# 输出：/root/verifier-app.apk
```

---

## 三、安装与使用

```bash
adb install -r -t /root/verifier-app.apk
adb shell pm grant com.amzos.verifier android.permission.READ_PHONE_STATE
adb shell pm grant com.amzos.verifier android.permission.ACCESS_FINE_LOCATION
adb shell pm grant com.amzos.verifier android.permission.BLUETOOTH_CONNECT
adb shell am start -n com.amzos.verifier/.MainActivity
```

- 刷新：重新采集全部参数（传感器读数实时刷新）
- 复制 JSON / 分享 / 保存到 `Download/spoof-verify/`
- 完整 JSON 同时输出到 logcat：

```bash
adb logcat -s SpoofVerifier | tail -1
```

远程模拟器（无界面）可用 uiautomator 直接读界面：

```bash
adb shell uiautomator dump /sdcard/verifier.xml && adb shell cat /sdcard/verifier.xml
```

---

## 四、说明

- 签名使用 AOSP platform 密钥；放到 `/system/priv-app/` 可获取 `READ_PRIVILEGED_PHONE_STATE` 等特权字段，普通安装也能验证大多数伪造项。
- 显示为 `err: SecurityException` 的项说明当前 ROM 未 hook 且普通权限不可读，属预期。
- 与 param-server 下发值对比：先 `/create` 改机，再打开本 App 刷新。
