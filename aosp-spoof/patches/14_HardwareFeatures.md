# 补丁 14：HardwareFeatures 硬件特征拦截

## 目标文件（多个）
1. `frameworks/base/core/java/android/os/BatteryManager.java`（或 `frameworks/base/services/core/java/com/android/server/BatteryService.java`）
2. `frameworks/base/core/java/android/app/ActivityManager.java`
3. `frameworks/base/core/java/android/os/StatFs.java`
4. `frameworks/base/services/core/java/com/android/server/SensorService.java`

每个 API 单独成节。

## 修改

### 节 1：BatteryManager 电池信息

目标：`frameworks/base/core/java/android/os/BatteryManager.java`

#### 添加 import
```java
import android.spoof.SpoofOverride;
```

#### 拦截 getProperty（BATTERY_PROPERTY_CAPACITY）
```java
// 修改前
public int getIntProperty(int id) {
    return getIntProperty(id, Integer.MIN_VALUE);
}

// 修改后
public int getIntProperty(int id) {
    if (id == BATTERY_PROPERTY_CAPACITY) {
        String v = SpoofOverride.getOverride("persist.spoof.battery_capacity");
        if (v != null) {
            try { return Integer.parseInt(v); } catch (NumberFormatException ignored) {}
        }
    }
    return getIntProperty(id, Integer.MIN_VALUE);
}
```

#### 拦截 getBatteryTechnology（BatteryService 侧）
```java
// 修改前
public String getBatteryTechnology() {
    return mBatteryInfoProperties.technology;
}

// 修改后
public String getBatteryTechnology() {
    String v = SpoofOverride.getOverride("persist.spoof.battery_technology");
    if (v != null) return v;
    return mBatteryInfoProperties.technology;
}
```

### 节 2：ActivityManager 内存

目标：`frameworks/base/core/java/android/app/ActivityManager.java`

#### 添加 import
```java
import android.spoof.SpoofOverride;
```

#### 拦截 getMemoryInfo

修改前：
```java
public void getMemoryInfo(MemoryInfo outInfo) {
    try {
        ActivityManagerNative.getDefault().getMemoryInfo(outInfo);
    } catch (RemoteException e) { /* ... */ }
}
```

修改后：
```java
public void getMemoryInfo(MemoryInfo outInfo) {
    try {
        ActivityManagerNative.getDefault().getMemoryInfo(outInfo);
    } catch (RemoteException e) { /* ... */ }
    // 改机：覆盖 totalMem
    String v = SpoofOverride.getOverride("persist.spoof.memory_total_bytes");
    if (v != null) {
        try { outInfo.totalMem = Long.parseLong(v); } catch (NumberFormatException ignored) {}
    }
}
```

### 节 3：StatFs 存储容量

目标：`frameworks/base/core/java/android/os/StatFs.java`

#### 添加 import
```java
import android.spoof.SpoofOverride;
```

#### 拦截 getTotalBytes

修改前：
```java
public long getTotalBytes() {
    return getStatFsData().totalBytes;
}
```

修改后：
```java
public long getTotalBytes() {
    String v = SpoofOverride.getOverride("persist.spoof.data_block_total_bytes");
    if (v != null) {
        try { return Long.parseLong(v); } catch (NumberFormatException ignored) {}
    }
    return getStatFsData().totalBytes;
}
```

（可选）`getAvailableBytes()` 同样可查 `persist.spoof.data_block_avail_bytes`。

### 节 4：SensorService 传感器列表

目标：`frameworks/base/services/core/java/com/android/server/SensorService.java`

#### 添加 import
```java
import android.spoof.SpoofOverride;
import android.hardware.Sensor;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
```

#### 拦截 getSensorList

修改前：
```java
public List<Sensor> getSensorList(int type) {
    // ... 原逻辑：从 native 拿真实传感器列表
}
```

修改后：
```java
public List<Sensor> getSensorList(int type) {
    // 改机：根据 JSON 数组返回伪造传感器列表
    String json = SpoofOverride.getOverride("persist.spoof.sensors_json");
    if (json != null) {
        List<Sensor> spoofed = buildSpoofedSensors(json, type);
        if (spoofed != null) return spoofed;
    }
    // ... 原逻辑
}

private List<Sensor> buildSpoofedSensors(String json, int type) {
    try {
        JSONArray arr = new JSONArray(json);
        List<Sensor> list = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            // 伪造 Sensor 对象需反射构造（Sensor 无公开构造器），此处略
            // 实际实现：复用已有 Sensor 实例改 name/vendor/type，或通过 native 反射构造
            // ...
        }
        return list.isEmpty() ? null : list;
    } catch (Exception e) {
        return null;
    }
}
```

## 原因
电池技术/容量、内存总量、存储总量、传感器列表是设备指纹的次要维度，部分风控（尤其黑产检测）会用其判断是否同型号批量设备。`BatteryManager.getIntProperty(BATTERY_PROPERTY_CAPACITY)` 返回 int，用 `Integer.parseInt` 转换；`ActivityManager.MemoryInfo.totalMem` 是 long 字段，覆盖即可；`StatFs.getTotalBytes()` 返回 long。传感器列表最难处理——`Sensor` 无公开构造器，需反射或复用真实实例改字段，JSON 格式为 `[{"name":"...","type":1,"vendor":"..."}]`。若改机场景对传感器不敏感可跳过本节。

---

## 实现状态（2026-09 部分接线）
已实现：
- 电池：`BatteryManager.getIntProperty/getLongProperty` ← `persist.spoof.battery_capacity`（%）与 `battery_capacity_mah`（CHARGE_COUNTER=µAh）；`BatteryService.sendBatteryChangedIntentLocked` ← `battery_technology`（EXTRA_TECHNOLOGY）与 `battery_capacity_mah`（EXTRA_CHARGE_COUNTER）。实测 4500mAh/Li-ion 生效。
未实现（原因）：
- `memory_total_gb` / `data_block_total_gb`：只有 `ActivityManager.getMemoryInfo`/`StatFs` 能拦，`/proc/meminfo`、`File.getTotalSpace()`、native statfs 等多路径绕过，半覆盖反而产生不一致，暂不做。
- `arm*_features`/`arm64_variant`：属性值超过 91B 无法镜像；ABI 相关 `ro.product.cpu.*` 已在 SystemProperties/原生白名单覆盖。
- `screen_layout_size`/`rotation`：需动 Resources/DisplayManager，属于 UI 配置，伪造会破坏渲染，不做。
- `boot_time`/`device_id`：无标准读取入口（`device_id` 为设备池来源 ID，非手机标识）。
