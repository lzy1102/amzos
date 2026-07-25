# 补丁 08：WifiInfo MAC 地址拦截

## 目标文件
`frameworks/opt/net/wifi/service/java/com/android/server/wifi/WifiInfo.java`

## 定位
`getMacAddress()` 方法。若该类不在上述路径，搜索 `WifiInfo.java` 中 `getMacAddress`。

## 修改

### 1. 添加 import
```java
import android.spoof.SpoofOverride;
```

### 2. 拦截 getMacAddress

修改前：
```java
public String getMacAddress() {
    return mMacAddress != null ? mMacAddress : WifiAnqpManager.ANQP_HARDWARE_ADDRESS;
}
```

修改后：
```java
public String getMacAddress() {
    String overridden = SpoofOverride.getOverride("persist.spoof.wifi_mac");
    if (overridden != null) return overridden;
    return mMacAddress != null ? mMacAddress : WifiAnqpManager.ANQP_HARDWARE_ADDRESS;
}
```

### 3.（可选）拦截 BSSID / 随机 MAC

若需固定 BSSID，在 `getBSSID()` 同样查 `persist.spoof.wifi_bssid`（需在 SPOOFED_KEYS 中补充）。随机 MAC 关闭可在 `WifiConfigManager` 中对 `setMacRandomizationEnabled` 强制 false。

## 原因
`WifiInfo.getMacAddress()` 是 App 读取 WiFi MAC 的入口。Android 6+ 默认返回 `02:00:00:00:00:00`，改机需返回一个固定伪造 MAC。拦截后所有 `WifiInfo` 实例的 `getMacAddress()` 返回 `persist.spoof.wifi_mac` 覆盖值。
