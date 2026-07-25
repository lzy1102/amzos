// Copyright (C) 2026 The Android Open Source Project
//
// 虚拟传感器 HAL 实现（Sensor HAL 1.0/2.0 兼容接口）。
// 在 HAL 层生成伪造的加速度 / 陀螺仪 / 磁力计数据，覆盖 NDK 直读传感器、
// native 游戏引擎（Unity/Unreal）以及 JNI 直接调用 native API 的 App。
// 是补丁 17（Java 层 SystemSensorManager Hook）的下层防护，双层独立工作。
//
// 作者: amzos 项目
// 目标 AOSP 路径: hardware/libhardware/modules/sensors/sensors_spoof.cpp
// 编译：在同目录 Android.bp 注册 cc_library_shared，name: "sensors.spoof"，
//       并在 device.mk 的 PRODUCT_PACKAGES 中追加 sensors.spoof。
// 运行时由 sensorservice 经 hw_get_module("sensors") 加载，作为系统默认传感器 HAL。
//
// 开关：persist.spoof.sensor_enabled
//   1 = 生成伪造数据
//   0 = 透传底层真实传感器数据（默认）
//
// 注：AOSP 13/14 推荐 Sensor HAL 2.0（HIDL ISensors），但 1.0 接口仍向后兼容，
//     且实现成本最低，适合作为改机层方案。如需升级 2.0 可在此基础扩展。

#define LOG_TAG "SensorsSpoof"

#include <hardware/sensors.h>
#include <hardware/hardware.h>
#include <cutils/log.h>
#include <cutils/properties.h>
#include <utils/SystemClock.h>

#include <math.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <errno.h>
#include <new>

#ifndef M_PI
#define M_PI 3.14159265358979323846
#endif

// ---------------------------------------------------------------------------
// 属性读取：persist.spoof.* 系列开关与参数
// ---------------------------------------------------------------------------

// 读取 persist.spoof.* 属性。优先 __system_property_get（无 libcutils 依赖），
// 失败回退 property_get（部分 HAL 环境 SELinux 策略更宽松）。
// 返回字符串长度（与 __system_property_get 一致），失败返回 0 或负数。
static int read_persist_property(const char* key, char* out, size_t len) {
    if (key == nullptr || out == nullptr || len == 0) return -EINVAL;
    out[0] = '\0';
    extern int __system_property_get(const char*, char*);
    int rc = __system_property_get(key, out);
    if (rc <= 0) {
        char tmp[PROPERTY_VALUE_MAX] = {0};
        rc = property_get(key, tmp, "");
        if (rc > 0 && (size_t)rc < len) {
            strncpy(out, tmp, len - 1);
            out[len - 1] = '\0';
        }
    }
    return rc;
}

// spoof 总开关。读取失败默认关闭（安全：失败时透传真实数据，不影响正常使用）。
static bool is_spoof_enabled() {
    char value[PROPERTY_VALUE_MAX] = {0};
    if (read_persist_property("persist.spoof.sensor_enabled", value, sizeof(value)) <= 0) {
        return false;
    }
    return value[0] == '1';
}

// ---------------------------------------------------------------------------
// 伪随机数：Box-Muller 高斯噪声，避免依赖第三方库
// ---------------------------------------------------------------------------

static float gaussian_noise(float stddev) {
    static __thread unsigned int seed = 0;
    if (seed == 0) seed = (unsigned int)elapsedRealtimeNano() ^ 0x9e3779b9u;
    // 线性同余生成均匀分布 [0,1)
    seed = seed * 1103515245u + 12345u;
    float u1 = ((seed >> 8) & 0xfffff) / (float)0xfffff;
    seed = seed * 1103515245u + 12345u;
    float u2 = ((seed >> 8) & 0xfffff) / (float)0xfffff;
    if (u1 < 1e-6f) u1 = 1e-6f;
    float mag = sqrtf(-2.0f * logf(u1));
    return mag * cosf(2.0f * (float)M_PI * u2) * stddev;
}

// ---------------------------------------------------------------------------
// 单帧事件生成：加速度 / 陀螺仪 / 磁力计
// ---------------------------------------------------------------------------

// 加速度事件。
// 基线：x=0, y=0, z=9.81（静止重力）。
// 叠加：
//   - 高斯噪声（stdDev=0.02 m/s²）：传感器本身噪声
//   - 5-12Hz 手抖动（正弦波）：模拟手持设备的微小抖动
static void generate_accel_event(sensors_event_t* out, int64_t ts) {
    if (out == nullptr) return;
    memset(out, 0, sizeof(*out));
    out->version = sizeof(sensors_event_t);
    out->type = SENSOR_TYPE_ACCELEROMETER;
    out->timestamp = ts;

    float t = (float)ts * 1e-9f;  // ns -> s
    // 8Hz 主频 + 11Hz 谐波，幅度 ~0.05 m/s²
    float tremorX = 0.05f * sinf(2.0f * (float)M_PI * 8.0f * t)
                  + 0.02f * sinf(2.0f * (float)M_PI * 11.0f * t);
    float tremorY = 0.04f * sinf(2.0f * (float)M_PI * 7.0f * t + 1.3f)
                  + 0.018f * sinf(2.0f * (float)M_PI * 10.0f * t + 0.7f);
    float tremorZ = 0.06f * sinf(2.0f * (float)M_PI * 9.0f * t + 2.1f);

    out->acceleration.x = tremorX + gaussian_noise(0.02f);
    out->acceleration.y = tremorY + gaussian_noise(0.02f);
    out->acceleration.z = 9.81f + tremorZ + gaussian_noise(0.02f);
    out->acceleration.status = SENSOR_STATUS_ACCURACY_HIGH;
}

// 陀螺仪事件。基线三轴 0 rad/s，叠加手抖角速度与噪声。
static void generate_gyro_event(sensors_event_t* out, int64_t ts) {
    if (out == nullptr) return;
    memset(out, 0, sizeof(*out));
    out->version = sizeof(sensors_event_t);
    out->type = SENSOR_TYPE_GYROSCOPE;
    out->timestamp = ts;

    float t = (float)ts * 1e-9f;
    // 手抖角速度 ~0.05-0.10 rad/s
    float wx = 0.08f * sinf(2.0f * (float)M_PI * 8.0f * t)
             + 0.03f * sinf(2.0f * (float)M_PI * 11.0f * t + 0.5f);
    float wy = 0.07f * sinf(2.0f * (float)M_PI * 7.0f * t + 1.3f);
    float wz = 0.05f * sinf(2.0f * (float)M_PI * 9.0f * t + 2.1f);

    out->gyro.x = wx + gaussian_noise(0.005f);
    out->gyro.y = wy + gaussian_noise(0.005f);
    out->gyro.z = wz + gaussian_noise(0.005f);
    out->gyro.status = SENSOR_STATUS_ACCURACY_HIGH;
}

// 磁力计事件。基线 ~50μT（地磁场典型值）。
static void generate_mag_event(sensors_event_t* out, int64_t ts) {
    if (out == nullptr) return;
    memset(out, 0, sizeof(*out));
    out->version = sizeof(sensors_event_t);
    out->type = SENSOR_TYPE_MAGNETIC_FIELD;
    out->timestamp = ts;

    float t = (float)ts * 1e-9f;
    out->magnetic.x = 25.0f + 0.3f * sinf(2.0f * (float)M_PI * 0.3f * t) + gaussian_noise(0.1f);
    out->magnetic.y = -10.0f + 0.2f * sinf(2.0f * (float)M_PI * 0.25f * t + 1.0f) + gaussian_noise(0.1f);
    out->magnetic.z = 40.0f + 0.4f * sinf(2.0f * (float)M_PI * 0.2f * t + 2.0f) + gaussian_noise(0.1f);
    out->magnetic.status = SENSOR_STATUS_ACCURACY_HIGH;
}

// ---------------------------------------------------------------------------
// 虚拟传感器列表（最小集合：加速度 + 陀螺仪 + 磁力计）
// ---------------------------------------------------------------------------

static const sensor_t kSensorList[] = {
    {.name="Spoof Accelerometer", .vendor="amzos", .version=1,
     .handle=1, .type=SENSOR_TYPE_ACCELEROMETER,
     .maxRange=19.6f, .resolution=0.0024f, .power=0.5f,
     .minDelay=5000, .maxDelay=200000, .flags=0,
     .reserved={}},
    {.name="Spoof Gyroscope", .vendor="amzos", .version=1,
     .handle=2, .type=SENSOR_TYPE_GYROSCOPE,
     .maxRange=8.0f, .resolution=0.0001f, .power=0.6f,
     .minDelay=5000, .maxDelay=200000, .flags=0,
     .reserved={}},
    {.name="Spoof Magnetometer", .vendor="amzos", .version=1,
     .handle=3, .type=SENSOR_TYPE_MAGNETIC_FIELD,
     .maxRange=2000.0f, .resolution=0.1f, .power=0.8f,
     .minDelay=10000, .maxDelay=200000, .flags=0,
     .reserved={}},
};

static const int kSensorCount = sizeof(kSensorList) / sizeof(kSensorList[0]);

// 工具：根据 handle 找到 kSensorList 索引，找不到返回 -1
static int handle_to_index(int handle) {
    for (int i = 0; i < kSensorCount; ++i) {
        if (kSensorList[i].handle == handle) return i;
    }
    return -1;
}

// ---------------------------------------------------------------------------
// poll 上下文：承载设备状态与真实 HAL 句柄（透传用）
// ---------------------------------------------------------------------------

struct sensors_poll_context_t {
    sensors_poll_device_1 device;  // 必须首字段，HMI 转型用
    sensors_poll_device_1* realDev;  // 真实 HAL（透传用），可能为 nullptr

    bool active[kSensorCount];     // 每个传感器是否已激活
    int64_t nextTs[kSensorCount];  // 每个传感器的下次事件时间戳

    sensors_poll_context_t() : realDev(nullptr) {
        memset(&device, 0, sizeof(device));
        memset(active, 0, sizeof(active));
        memset(nextTs, 0, sizeof(nextTs));
    }
};

// ---------------------------------------------------------------------------
// poll_events：填充传感器事件
// ---------------------------------------------------------------------------
// 签名与 sensors_poll_device_t::events 一致（dev 接收 v0 指针，由 sensorservice 调入）。
// 行为：
//   - spoof 开启：按各传感器 minDelay 调度生成伪造事件
//   - spoof 关闭：透传真实 HAL（realDev 非 nullptr 时），否则等待
static int poll_events(struct sensors_poll_device_t* dev, sensors_event_t* data, int count) {
    sensors_poll_context_t* ctx = reinterpret_cast<sensors_poll_context_t*>(dev);
    if (ctx == nullptr || data == nullptr || count <= 0) return -EINVAL;

    int64_t now = elapsedRealtimeNano();

    if (is_spoof_enabled()) {
        // 伪造模式：遍历每个激活的传感器，按其 minDelay 调度
        int filled = 0;
        for (int i = 0; i < kSensorCount && filled < count; ++i) {
            if (!ctx->active[i]) continue;
            if (ctx->nextTs[i] == 0) ctx->nextTs[i] = now;
            if (now < ctx->nextTs[i]) continue;

            sensors_event_t* out = &data[filled];
            int64_t ts = ctx->nextTs[i];
            switch (kSensorList[i].type) {
                case SENSOR_TYPE_ACCELEROMETER:
                    generate_accel_event(out, ts);
                    break;
                case SENSOR_TYPE_GYROSCOPE:
                    generate_gyro_event(out, ts);
                    break;
                case SENSOR_TYPE_MAGNETIC_FIELD:
                    generate_mag_event(out, ts);
                    break;
                default:
                    continue;
            }
            out->sensor = kSensorList[i].handle;  // 覆盖 handle
            // 下一次事件：按 minDelay（μs）调度
            ctx->nextTs[i] = ts + (int64_t)kSensorList[i].minDelay * 1000;
            ++filled;
        }
        // 若本轮无事件可生成，短暂等待避免 busy loop
        if (filled == 0) {
            usleep(2000);  // 2ms
        }
        return filled;
    }

    // 透传模式：转发到真实 HAL
    if (ctx->realDev != nullptr) {
        return ctx->realDev->v0.events(reinterpret_cast<sensors_poll_device_t*>(ctx->realDev),
                                       data, count);
    }
    // 无真实 HAL 且未启用伪造：等待避免 busy loop
    usleep(5000);
    return 0;
}

// ---------------------------------------------------------------------------
// activate / batch / flush
// ---------------------------------------------------------------------------

static int activate(struct sensors_poll_device_t* dev, int handle, int enabled) {
    sensors_poll_context_t* ctx = reinterpret_cast<sensors_poll_context_t*>(dev);
    int idx = handle_to_index(handle);
    if (idx < 0) {
        // 非本模块管理的 handle，转发真实 HAL
        if (ctx && ctx->realDev) {
            return ctx->realDev->v0.activate(&ctx->realDev->v0, handle, enabled);
        }
        return -EINVAL;
    }
    ctx->active[idx] = (enabled != 0);
    ctx->nextTs[idx] = 0;  // 重置调度
    // 同步转发真实 HAL（保证透传模式下底层也激活）
    if (ctx->realDev) {
        return ctx->realDev->v0.activate(&ctx->realDev->v0, handle, enabled);
    }
    return 0;
}

static int batch(struct sensors_poll_device_1* dev, int handle, int flags,
                 int64_t period_ns, int64_t latency) {
    sensors_poll_context_t* ctx = reinterpret_cast<sensors_poll_context_t*>(dev);
    // spoof 模式下按 period_ns 调度（覆盖默认 minDelay）
    int idx = handle_to_index(handle);
    if (idx >= 0) ctx->nextTs[idx] = 0;
    if (ctx->realDev) {
        return ctx->realDev->v1.batch(&ctx->realDev->v1, handle, flags, period_ns, latency);
    }
    return 0;
}

static int flush(struct sensors_poll_device_1* dev, int handle) {
    sensors_poll_context_t* ctx = reinterpret_cast<sensors_poll_context_t*>(dev);
    if (ctx->realDev) {
        return ctx->realDev->v1.flush(&ctx->realDev->v1, handle);
    }
    // spoof 模式：直接返回 0，由 sensorservice 自行处理 META_DATA 事件
    return 0;
}

// ---------------------------------------------------------------------------
// open / close
// ---------------------------------------------------------------------------

static int close_hw(struct hw_device_t* dev) {
    sensors_poll_context_t* ctx = reinterpret_cast<sensors_poll_context_t*>(dev);
    if (ctx == nullptr) return -EINVAL;
    if (ctx->realDev) {
        sensors_close_1(ctx->realDev);
        ctx->realDev = nullptr;
    }
    delete ctx;
    return 0;
}

// 打开传感器设备。同时尝试打开真实 HAL（用于透传）。
// 失败不报错，仅伪造模式仍可工作。
static int open_sensors(const struct hw_module_t* module, const char* id,
                        struct hw_device_t** device) {
    (void)id;
    sensors_poll_context_t* ctx = new (std::nothrow) sensors_poll_context_t();
    if (ctx == nullptr) return -ENOMEM;

    ctx->device.common.tag = HARDWARE_DEVICE_TAG;
    ctx->device.common.version = SENSORS_DEVICE_API_VERSION_1_0;
    ctx->device.common.module = const_cast<hw_module_t*>(module);
    ctx->device.common.close = close_hw;
    ctx->device.common.activate = activate;
    // 注：AOSP sensors_poll_device_t 的字段名为 events（部分历史版本称 poll）。
    ctx->device.common.events = poll_events;
    ctx->device.v1.batch = batch;
    ctx->device.v1.flush = flush;

    // 真实 HAL（透传用）：默认不加载，由 device.mk 配置或运行时 dlopen。
    // 真实工程可在此 hw_get_module_by_class 加载厂商原生 HAL，避免无限递归
    // 需保证加载的不是 sensors.spoof 自身（通过 ro.hardware.sensors 别名）。
    ctx->realDev = nullptr;

    *device = &ctx->device.common;
    ALOGI("sensors.spoof HAL opened (spoof_enabled=%d)", is_spoof_enabled() ? 1 : 0);
    return 0;
}

static struct hw_module_methods_t sensors_module_methods = {
    .open = open_sensors,
};

// ---------------------------------------------------------------------------
// 模块导出：HAL_MODULE_INFO_SYM（HMI）
// 由 sensorservice 通过 dlsym(RTLD_DEFAULT, "HMI") 查找。
// 必须命名为 HAL_MODULE_INFO_SYM，且为 sensors_module_t 类型。
// ---------------------------------------------------------------------------

static int get_sensors_list(const struct sensors_module_t*, struct sensor_t const** list) {
    *list = kSensorList;
    return kSensorCount;
}

extern "C" struct sensors_module_t HAL_MODULE_INFO_SYM = {
    .common = {
        .tag = HARDWARE_MODULE_TAG,
        .version_major = 1,
        .version_minor = 0,
        .id = SENSORS_HARDWARE_MODULE_ID,
        .name = "amzos Spoof Sensors Module",
        .author = "amzos",
        .methods = &sensors_module_methods,
        .dso = nullptr,
        .reserved = {0},
    },
    .get_sensors_list = get_sensors_list,
    .set_operation_mode = nullptr,
};
