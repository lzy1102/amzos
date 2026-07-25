# 补丁 11：BluetoothAdapter 蓝牙 MAC/名称拦截

## 目标文件
`frameworks/base/core/java/android/bluetooth/BluetoothAdapter.java`

## 定位
`getAddress()` 与 `getName()` 方法。这两个方法是 App 读取本机蓝牙 MAC 与设备名称的入口。

## 修改

### 1. 添加 import
```java
import android.spoof.SpoofOverride;
```

### 2. 拦截 getAddress

修改前：
```java
public String getAddress() {
    if (getState() != STATE_ON) return null;
    try {
        return mService.getAddress();
    } catch (RemoteException e) {
        Log.e(TAG, "", e);
    }
    return null;
}
```

修改后：
```java
public String getAddress() {
    // 改机：优先返回伪造蓝牙 MAC
    String overridden = SpoofOverride.getOverride("persist.spoof.bt_mac");
    if (overridden != null) return overridden;
    if (getState() != STATE_ON) return null;
    try {
        return mService.getAddress();
    } catch (RemoteException e) {
        Log.e(TAG, "", e);
    }
    return null;
}
```

### 3. 拦截 getName

修改前：
```java
public String getName() {
    try {
        return mService.getName();
    } catch (RemoteException e) {
        Log.e(TAG, "", e);
    }
    return null;
}
```

修改后：
```java
public String getName() {
    // 改机：优先返回伪造蓝牙名称
    String overridden = SpoofOverride.getOverride("persist.spoof.bt_name");
    if (overridden != null) return overridden;
    try {
        return mService.getName();
    } catch (RemoteException e) {
        Log.e(TAG, "", e);
    }
    return null;
}
```

### 4.（可选）拦截 getBluetoothClass / getUuids
若 App 通过 UUID 指纹识别设备，可对 `getUuids()` 在入口处查 `persist.spoof.bt_uuids`（逗号分隔），命中后构造 `ParcelUuid[]` 返回。

## 原因
`BluetoothAdapter.getAddress()` 是 App 读取蓝牙 MAC 的标准入口（Android 6+ 默认返回 `02:00:00:00:00:00`），`getName()` 返回蓝牙可见名称，常被风控用于设备指纹。参考补丁 08 对 `WifiInfo.getMacAddress()` 的拦截方式，在客户端方法入口先查覆盖值，命中即返回，未命中走原 binder 调用。这样既不破坏蓝牙协议栈的真实连接逻辑（连接时仍用真实 MAC），又能在 API 层返回伪造值。
