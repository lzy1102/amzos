# 补丁 17：SystemSensorManager 传感器数据 Hook

## 目标文件
`frameworks/base/core/java/android/hardware/SystemSensorManager.java`

## 定位
- `SensorEventQueue.dispatchSensorEvent(int handle, float[] values, int accuracy, long timestamp)`：接收底层传感器事件的回调，是所有 `SensorEventListener.onSensorChanged` 数据的统一出口。
- 备选：`registerListenerImpl()` 注册时拦截（仅控制是否注册，不便于改数据，故首选 `dispatchSensorEvent`）。

## 修改

### 1. 添加 import
```java
import android.os.IBinder;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.os.SystemProperties;
import android.spoof.ISpoofManager;
import android.spoof.SensorFrame;
```

注意：SystemSensorManager 位于 framework 层，**不能直接 import `com.android.server.spoof.SensorSpoofer`**（server 包对 framework 不可见）。改用：
- `SystemProperties.getInt("persist.spoof.sensor_enabled", 0)` 判断开关
- 通过 `ServiceManager.getService("spoof")` 取得 binder，经 `ISpoofManager` 调用 `generateSensorFrame()` 获取伪造数据帧

### 2. dispatchSensorEvent 入口拦截

修改前（AOSP 原始逻辑，简化示意）：
```java
@Override
protected void dispatchSensorEvent(int handle, float[] values, int accuracy, long timestamp) {
    SensorEvent t = mSensorsEvents.get(handle);
    if (t == null) return;
    // 原逻辑：拷贝真实 values 到 t.values，回调 listener
    t.timestamp = timestamp * 1_000_000L;
    System.arraycopy(values, 0, t.values, 0, t.values.length);
    // ... 回调 listener
}
```

修改后：在拷贝真实 values 前注入伪造数据
```java
@Override
protected void dispatchSensorEvent(int handle, float[] values, int accuracy, long timestamp) {
    SensorEvent t = mSensorsEvents.get(handle);
    if (t == null) return;
    // 改机：传感器数据 Hook（方案 A，Java 层）
    if (SystemProperties.getInt("persist.spoof.sensor_enabled", 0) == 1) {
        SensorFrame frame = maybeSpoofSensor(t.sensor.getType());
        if (frame != null) {
            System.arraycopy(frame.values, 0, t.values, 0, t.values.length);
            t.timestamp = frame.timestampNs;
            t.accuracy = frame.accuracy;
            // 跳过真实 values 拷贝，直接派发
            dispatchListener(t);
            return;
        }
    }
    // 原逻辑
    t.timestamp = timestamp * 1_000_000L;
    System.arraycopy(values, 0, t.values, 0, t.values.length);
    dispatchListener(t);
}

/** 通过 binder 向 SpoofManagerService 请求一帧伪造数据，失败返回 null（回退真实数据） */
private static SensorFrame maybeSpoofSensor(int sensorType) {
    try {
        IBinder b = ServiceManager.getService("spoof");
        if (b == null) return null;
        ISpoofManager svc = ISpoofManager.Stub.asInterface(b);
        return svc.generateSensorFrame(sensorType);
    } catch (RemoteException e) {
        return null;
    }
}
```

### 3. ISpoofManager 接口扩展
在 `frameworks/base/core/java/android/spoof/ISpoofManager.aidl` 追加：
```aidl
SensorFrame generateSensorFrame(int sensorType);
void setSensorEnabled(boolean enabled);
void setSensorActivityMode(int mode);  // 0=STILL,1=HANDHELD,2=WALKING,3=TILTING,4=POCKET
void injectSensorTouchImpulse();
```
并在 `SpoofManagerService` 中实现，转发给持有的 `SensorSpoofer` 实例。`SensorFrame` 需在 aidl 中声明为 `parcelable`。

## 原因
- **为什么在 SystemSensorManager 拦截**：`dispatchSensorEvent` 是所有 App 经 `SensorEventListener.onSensorChanged` 获取传感器数据的统一出口。无论 App 使用 `registerListener` 还是 `SensorManager.getDefaultSensor`，事件最终都经此回调派发，一处拦截即可覆盖全部 Java 层 App，且无需改动 HAL。
- **与 HAL 层（补丁 18）的关系**：双层防护。Java 层（本补丁）覆盖大多数纯 Java/App 调用方，性能开销低、模式切换即时；HAL 层（补丁 18，`sensors.cpp` / `ISensors.hal`）覆盖直接通过 NDK `ASensorEventQueue` 读取传感器的 native App 与游戏引擎（Unity/Unreal 等）。两层独立工作，任一生效即可欺骗对应调用方，组合后难以通过切换 API 绕过。

## 验证
- `adb shell cmd spoof sensor enable`：开启传感器模拟
- `adb shell cmd spoof sensor disable`：关闭，恢复真实数据
- `adb shell cmd spoof sensor mode WALKING`：切换到步行模式（其他：STILL/HANDHELD/TILTING/POCKET）
- `adb shell getprop persist.spoof.sensor_enabled` 应返回 `1`
- 用 Sensor Box、DevCheck、Sensor Test 等 App 观察读数：
  - WALKING 模式应看到 ~1.8Hz 的步频冲击（z 轴周期性峰值 1.5-2.0 m/s²）
  - POCKET 模式应看到 z 轴稳定在 9.81 附近、振幅 ~0.03
  - STILL 模式应看到三轴在基线附近抖动、标准差 ~0.02
  - 磁场计读数稳定在 ~50μT
- 触摸屏幕瞬间，加速度 z 轴应出现短时冲量（衰减 ~120ms）
- 关闭后读数立即恢复为真实硬件输出
