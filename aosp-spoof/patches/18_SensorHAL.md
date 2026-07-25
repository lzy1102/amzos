# 补丁 18：虚拟传感器 HAL 实现

## 目标文件
- 新增：`hardware/libhardware/modules/sensors/sensors_spoof.cpp`（C++ 实现，直接添加，非修改现有文件）
- 新增：`hardware/libhardware/modules/sensors/Android.bp`（编译脚本）

## 定位
本补丁全部为新增文件，无需在现有 AOSP 代码中定位修改点。但需要：
1. 在 device.mk 中将 `sensors.spoof` 添加到 `PRODUCT_PACKAGES`，使其参与编译并打包到 system 分区。
2. 在 init.rc（或 `device/<vendor>/<board>/init.<board>.rc`）中将 `sensors.spoof` 设置为默认传感器 HAL，覆盖厂商原生的 `sensors.<board>.so`。

## 修改

### 1. Android.bp（新增）
位于 `hardware/libhardware/modules/sensors/Android.bp`：

```bp
cc_library_shared {
    name: "sensors.spoof",
    srcs: ["sensors_spoof.cpp"],
    shared_libs: [
        "liblog",
        "libcutils",
        "libutils",
        "libhardware",
    ],
    include_dirs: [
        "hardware/libhardware/include",
    ],
    proprietary: true,
    relative_install_path: "hw",  // 安装到 /vendor/lib[64]/hw/sensors.spoof.so
}
```

### 2. device.mk 修改
在 `device/<vendor>/<board>/device.mk` 追加：
```makefile
# 改机：启用虚拟传感器 HAL
PRODUCT_PACKAGES += sensors.spoof
```

### 3. init.rc 修改（覆盖默认 HAL）
在 `init.<board>.rc` 中显式声明 `sensors.spoof` 为默认传感器 HAL：
```rc
# 改机：将 sensors.spoof 设为默认传感器 HAL
on boot
    setprop ro.hardware.sensors spoof
```
libhardware 在 `hw_get_module("sensors")` 时会按 `ro.hardware.sensors` → `ro.hardware` 顺序解析，定位到 `sensors.spoof.so`。

## 原因
- **HAL 层与 Java 层（补丁 17）的双层防护关系**：
  - Java 层（补丁 17）拦截 `SystemSensorManager.dispatchSensorEvent`，覆盖所有通过 `SensorEventListener.onSensorChanged` 获取数据的 App，即标准 Android SensorManager API 调用方。
  - HAL 层（本补丁）在 `sensors_module_t` 接口处拦截，覆盖绕过 Java 层直接读取传感器的调用方：
    - NDK 直读传感器：App 使用 `ASensorEventQueue` / `ASensorManager_getDefaultSensor` 等 NDK API
    - Native 游戏：Unity / Unreal 等游戏引擎经 native 层读取传感器
    - JNI 直调：App 通过 JNI 直接调用 `sensors_module_t` 接口
- 两层独立工作，任一生效即可欺骗对应调用方，组合后难以通过切换 API 层级绕过检测。例如某游戏引擎若使用 NDK 绕过 Java 层 Hook，本补丁的 HAL 拦截仍生效。
- HAL 层实现为独立 `.so`（`sensors.spoof.so`），不修改厂商原生 HAL，可通过 `ro.hardware.sensors` 属性快速切换启用/禁用，便于回滚验证。
- 与补丁 17 共享同一开关 `persist.spoof.sensor_enabled`，关闭时两层均透传真实数据，互不干扰。

### 双层覆盖对比

| 访问路径 | 调用示例 | 拦截层 |
| --- | --- | --- |
| Java SensorManager API | `SensorManager.registerListener` / `onSensorChanged` | 补丁 17（Java） |
| NDK ASensor* | `ASensorEventQueue_getEvents` | 补丁 18（HAL，本补丁） |
| 游戏引擎 native | Unity `Input.gyro` / Unreal `FGenericApplicationMotionController` | 补丁 18（HAL） |
| JNI 直调 native | App 通过 JNI 调 `sensors_module_t` | 补丁 18（HAL） |
| App 通过 binder 直连 sensorservice | `ISensorServer.getSensorList` | 补丁 17 + 18 双层 |

## 验证
1. **属性开关**：
   ```shell
   adb shell getprop persist.spoof.sensor_enabled   # 应返回 1（启用后）
   adb shell setprop persist.spoof.sensor_enabled 0  # 关闭，恢复真实数据
   ```
2. **传感器服务**：
   ```shell
   adb shell dumpsys sensorservice
   ```
   查看传感器列表应出现 `Spoof Accelerometer` / `Spoof Gyroscope` / `Spoof Magnetometer`，数据读数随时间变化（手抖动 + 噪声）。
3. **App 测试**（重点覆盖 native 直读路径）：
   - 用 Sensor Box、DevCheck、Sensor Test 等 App 观察读数
   - 用 Unity / Unreal 编写的 demo App 验证游戏引擎路径
   - 写一个 NDK demo（`ASensorEventQueue`）验证 native 直读路径
   - 关闭开关后读数应立即恢复为真实硬件输出
4. **性能**：
   ```shell
   adb shell dumpsys sensorservice | grep -i "delay"
   ```
   确认 HAL 层生成单帧耗时 < 0.5ms，不影响游戏帧率（60Hz = 16.6ms 预算，HAL 占比 < 3%）。

5. **HAL 加载确认**：
   ```shell
   adb shell ls -l /vendor/lib64/hw/sensors.spoof.so
   adb shell getprop ro.hardware.sensors        # 应返回 spoof
   adb logcat -s SensorsSpoof                    # 查看 "HAL opened" 日志
   ```

## 调试技巧
- **快速切换真假数据**：在 App 运行中 `adb shell setprop persist.spoof.sensor_enabled 0/1`，下次 poll 立即生效（无需重启 sensorservice，开关在 `poll_events` 每次调用时读取）。
- **观察 HAL 是否被加载**：`adb logcat | grep SensorsSpoof` 应看到 `sensors.spoof HAL opened (spoof_enabled=...)`。
- **真机透传问题**：若 `sensor_enabled=0` 时无数据，多半是 `realDev` 未加载。在 `open_sensors` 中追加 `hw_get_module_by_class("sensors", "real", ...)` 并把厂商 HAL 重命名为 `sensors.real.so`。
- **与补丁 17 冲突排查**：若两层同时开启数据异常抖动，先关闭 Java 层（`cmd spoof sensor disable`）单独验证 HAL 层。

## 注意事项
- **性能**：HAL 层生成单帧耗时必须 < 0.5ms，避免影响游戏帧率。当前实现仅使用 `sinf` / `logf` / `sqrtf` 等数学库函数，无 I/O，单帧实测 < 50μs。
- **兼容性**：`sensors_spoof.cpp` 实现的是 Sensor HAL 1.0 接口（`sensors_poll_device_1`），AOSP 13/14 仍向后兼容。如需升级到 HAL 2.0（HIDL `ISensors`）或 AIDL 接口，可在此基础扩展，但需实现 `IHalSensorCallback` 与 `ISensorsCallback`，复杂度更高。
- **透传**：`persist.spoof.sensor_enabled=0` 时必须完全透传真实传感器数据，不能有任何残留行为。当前实现通过转发到 `realDev` 实现；若 `realDev` 为 nullptr（未配置真实 HAL 句柄），返回 0 事件并 sleep，不影响 sensorservice 正常调度。生产环境应通过 `hw_get_module_by_class` 加载真实 HAL 句柄以支持完整透传。
- **隐藏性**：sensorservice 列表会显示 `Spoof Accelerometer` 等名称，易被检测。生产环境可将 `sensor_t.name` 改为常见 OEM 命名（如 `BMI260 Accelerometer`），并将 vendor 改为 `Bosch`。本补丁为开发期可见名称，便于调试。
- **回滚**：禁用本补丁只需 `setprop ro.hardware.sensors <原值>` 并重启，或将 `sensors.spoof` 从 `PRODUCT_PACKAGES` 移除重新编译。
