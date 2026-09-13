# 补丁 12：LocationManagerService 位置拦截

## 目标文件
`frameworks/base/services/core/java/com/android/server/location/LocationManagerService.java`

## 定位
`getLastLocation(...)` 与 `getCurrentLocation(...)` 方法。注意：`requestLocationUpdates()` **不拦截**，避免破坏导航类 App 的持续定位。

## 修改

### 1. 添加 import
```java
import android.spoof.SpoofOverride;
import android.location.Location;
```

### 2. 在类中新增伪造 Location 构造辅助方法
```java
// 改机：根据覆盖值构造伪造 Location，未配置则返回 null
private Location buildSpoofedLocation(String provider) {
    String latStr = SpoofOverride.getOverride("persist.spoof.latitude");
    String lonStr = SpoofOverride.getOverride("persist.spoof.longitude");
    if (latStr == null || lonStr == null) return null;
    try {
        double lat = Double.parseDouble(latStr);
        double lon = Double.parseDouble(lonStr);
        Location loc = new Location(provider != null ? provider : "gps");
        loc.setLatitude(lat);
        loc.setLongitude(lon);
        loc.setAltitude(0.0);          // 默认海拔
        loc.setAccuracy(5.0f);          // 默认精度 5 米
        loc.setTime(System.currentTimeMillis());
        loc.setElapsedRealtimeNanos(System.nanoTime());
        loc.setProvider(provider != null ? provider : "gps");
        return loc;
    } catch (NumberFormatException e) {
        return null;
    }
}
```

### 3. 拦截 getLastLocation

修改前：
```java
@Override
public Location getLastLocation(LocationRequest request, String packageName, ...) {
    // ... 原逻辑（权限校验、provider 选择等）
    return lastLocation;
}
```

修改后：
```java
@Override
public Location getLastLocation(LocationRequest request, String packageName, ...) {
    // 改机：被动读取 lastLocation 时返回伪造值
    String provider = (request != null) ? request.getProvider() : null;
    Location spoofed = buildSpoofedLocation(provider);
    if (spoofed != null) return spoofed;
    // ... 原逻辑（权限校验、provider 选择等）
    return lastLocation;
}
```

### 4. 拦截 getCurrentLocation

修改前：
```java
@Override
public void getCurrentLocation(LocationRequest request, ..., ILocationListener listener, ...) {
    // ... 原逻辑：注册一次性定位回调
}
```

修改后：
```java
@Override
public void getCurrentLocation(LocationRequest request, ..., ILocationListener listener, ...) {
    // 改机：单次获取当前位置时返回伪造值
    String provider = (request != null) ? request.getProvider() : null;
    Location spoofed = buildSpoofedLocation(provider);
    if (spoofed != null && listener != null) {
        try {
            listener.onLocationChanged(spoofed, /* onComplete */ true);
        } catch (RemoteException e) { /* 忽略 */ }
        return;
    }
    // ... 原逻辑：注册一次性定位回调
}
```

### 5. 不拦截 requestLocationUpdates
`requestLocationUpdates()` 用于持续定位（导航、运动类 App），强制返回伪造值会导致体验异常。仅在 App 主动读取 lastLocation 或单次 currentLocation 时拦截，兼顾改机与可用性。

## 原因
风控 App 常通过 `LocationManager.getLastKnownLocation()` 静态快照判断用户位置与 IP/运营商是否一致。拦截 `getLastLocation` 与 `getCurrentLocation` 这两个被动读取入口即可覆盖大部分指纹场景。`altitude`/`accuracy` 给默认值避免明显伪造痕迹；保留原 provider 名，使 App 通过 `location.getProvider()` 仍能拿到合法 provider（gps/network）。注意 `ALLOW_MOCK_LOCATION` 检测由补丁 15 统一处理，本补丁不修改 Settings。

---

## 实现状态（2026-09 已接线）
- `LocationManagerService.getLastLocation(...)`：权限校验后返回基于 `persist.spoof.latitude/longitude` 构造的 Location（GPS/Network provider 均命中）。
- `getCurrentLocation` / `requestLocationUpdates` 有意不拦截（避免破坏导航/持续定位）。
- 实测：`getLastKnownLocation` 返回 profile 经纬度，`isFromMockProvider=false`。
