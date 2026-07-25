# 补丁 07：PhoneInterfaceManager IMEI/IMSI 拦截

## 目标文件
`frameworks/opt/telephony/src/java/com/android/internal/telephony/PhoneInterfaceManager.java`

## 定位
`getDeviceId`、`getImei`、`getMeid`、`getSubscriberId`、`getLine1Number`、`getIccSerialNumber` 方法。

## 修改

### 1. 添加 import
```java
import android.spoof.SpoofOverride;
```

### 2. 各方法入口拦截

```java
@Override
public String getDeviceId(int subId) {
    String overridden = SpoofOverride.getOverride("persist.spoof.imei");
    if (overridden != null) return overridden;
    // ... 原逻辑
}

@Override
public String getImei(int subId) {
    String overridden = SpoofOverride.getOverride("persist.spoof.imei");
    if (overridden != null) return overridden;
    // ... 原逻辑
}

@Override
public String getMeid(int subId) {
    String overridden = SpoofOverride.getOverride("persist.spoof.meid");
    if (overridden != null) return overridden;
    // ... 原逻辑
}

@Override
public String getSubscriberId(int subId) {
    String overridden = SpoofOverride.getOverride("persist.spoof.imsi");
    if (overridden != null) return overridden;
    // ... 原逻辑
}

@Override
public String getLine1Number(int subId) {
    String overridden = SpoofOverride.getOverride("persist.spoof.line1");
    if (overridden != null) return overridden;
    // ... 原逻辑
}

@Override
public String getIccSerialNumberForSubscriber(int subId) {
    String overridden = SpoofOverride.getOverride("persist.spoof.iccid");
    if (overridden != null) return overridden;
    // ... 原逻辑
}
```

### 3. 双卡处理（可选）
若需区分 IMEI1/IMEI2，对 `getImeiForSlot` 或带 slotIndex 参数的重载分别查 `persist.spoof.imei` / `persist.spoof.imei2`：
```java
String key = (slotIndex == 0) ? "persist.spoof.imei" : "persist.spoof.imei2";
String overridden = SpoofOverride.getOverride(key);
```

## 原因
App 通过 `TelephonyManager.getImei()` / `getSubscriberId()` 等读取设备标识。PhoneInterfaceManager 是 TelephonyManager 的服务端实现，在方法入口拦截保证权限校验（`READ_PRIVILEGED_PHONE_STATE`）保持原样，仅替换返回值。
