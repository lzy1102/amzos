# 补丁 13：TelephonyManager 网络环境参数拦截

## 目标文件
`frameworks/base/telephony/java/android/telephony/TelephonyManager.java`

## 定位
10 个网络环境参数读取方法：`getNetworkCountryIso`、`getSimCountryIso`、`getNetworkOperator`、`getNetworkOperatorName`、`getSimOperator`、`getSimOperatorName`、`getNetworkType`、`getPhoneType`、`getSimState`、`getCellLocation`。

TelephonyManager 是客户端类，内部通过 `getTelephonyService()` 拿 `ITelephony` 走 binder 调用服务端（PhoneInterfaceManager，见补丁 07）。本补丁在客户端方法入口再加一层拦截，与服务端形成双保险。

## 修改

### 1. 添加 import
```java
import android.spoof.SpoofOverride;
import android.telephony.gsm.GsmCellLocation;
```

### 2. 字符串返回型方法（6 个）

```java
@Override
public String getNetworkCountryIso() {
    String v = SpoofOverride.getOverride("persist.spoof.network_country_iso");
    if (v != null) return v;
    // ... 原逻辑
}

@Override
public String getSimCountryIso() {
    String v = SpoofOverride.getOverride("persist.spoof.sim_country_iso");
    if (v != null) return v;
    // ... 原逻辑
}

@Override
public String getNetworkOperator() {
    String v = SpoofOverride.getOverride("persist.spoof.network_operator");
    if (v != null) return v;   // MCCMNC 格式，如 "46011"
    // ... 原逻辑
}

@Override
public String getNetworkOperatorName() {
    String v = SpoofOverride.getOverride("persist.spoof.network_operator_name");
    if (v != null) return v;   // 如 "China Mobile"
    // ... 原逻辑
}

@Override
public String getSimOperator() {
    String v = SpoofOverride.getOverride("persist.spoof.sim_operator");
    if (v != null) return v;
    // ... 原逻辑
}

@Override
public String getSimOperatorName() {
    String v = SpoofOverride.getOverride("persist.spoof.sim_operator_name");
    if (v != null) return v;
    // ... 原逻辑
}
```

### 3. int 返回型方法（3 个）

```java
@Override
public int getNetworkType() {
    String v = SpoofOverride.getOverride("persist.spoof.network_type");
    if (v != null) {
        try { return Integer.parseInt(v); } catch (NumberFormatException ignored) {}
    }
    // ... 原逻辑
}

@Override
public int getPhoneType() {
    String v = SpoofOverride.getOverride("persist.spoof.phone_type");
    if (v != null) {
        try { return Integer.parseInt(v); } catch (NumberFormatException ignored) {}
    }
    // ... 原逻辑
}

@Override
public int getSimState() {
    String v = SpoofOverride.getOverride("persist.spoof.sim_state");
    if (v != null) {
        try { return Integer.parseInt(v); } catch (NumberFormatException ignored) {}
        // 5 = SIM_STATE_READY
    }
    // ... 原逻辑
}
```

### 4. getCellLocation（构造 GsmCellLocation）

修改前：
```java
@Override
public CellLocation getCellLocation() {
    try {
        ITelephony service = getTelephonyService();
        // ... 原逻辑
    } catch (...) {}
}
```

修改后：
```java
@Override
public CellLocation getCellLocation() {
    // 改机：构造伪造基站信息
    String cidStr = SpoofOverride.getOverride("persist.spoof.cid");
    String lacStr = SpoofOverride.getOverride("persist.spoof.lac");
    if (cidStr != null && lacStr != null) {
        try {
            GsmCellLocation gsm = new GsmCellLocation();
            gsm.setLacAndCid(Integer.parseInt(lacStr), Integer.parseInt(cidStr));
            return gsm;
        } catch (NumberFormatException ignored) {}
    }
    try {
        ITelephony service = getTelephonyService();
        // ... 原逻辑
    } catch (...) {}
}
```

## 原因
网络环境参数（MCCMNC、国家码、网络制式、基站 CID/LAC）是风控判断设备真实所在地与运营商一致性的核心维度。App 直接调 `TelephonyManager` 公开 API 读取，而补丁 07 拦截的是服务端 `PhoneInterfaceManager`——理论上服务端拦截已足够，但部分 ROM 厂商在客户端也做了缓存或绕过逻辑，因此在客户端入口再拦截一次形成双保险。int 型参数用 `Integer.parseInt` 转换；`getCellLocation` 用 `GsmCellLocation.setLacAndCid` 构造，CDMA 设备如需伪造另行处理。

---

## 实现状态（2026-09 已接线）
在客户端 `TelephonyManager` 增加的拦截：
- `getNetworkType()` / `getDataNetworkType()` / `getVoiceNetworkType()` ← `persist.spoof.networktype`
- `getPhoneType()` ← `persist.spoof.phonetype`
- `getSimState()` ← `persist.spoof.simstate`（支持数字或 ABSENT/READY 等名称）
- `getCellLocation()` ← `persist.spoof.lac` + `persist.spoof.cid`（构造 GsmCellLocation）

`mcc_mnc` 通过 `networkoperator`/`simoperator`/`simserialnumber` 已间接覆盖；`networkclass` 由 App 用 `getNetworkType` 自行推导。
`getAllCellInfo()`（列表）暂未拦截。
