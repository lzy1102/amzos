// Copyright (C) 2026 The Android Open Source Project
//
// 传感器数据生成服务。运行在 system_server，按当前活动模式生成自然人类活动传感器数据。
// 配合 SystemSensorManager 拦截点使用。
//
// 算法要点：
//   - 高斯噪声（均值 0，标准差 0.02 m/s²）：Box-Muller 变换
//   - 5-12Hz 手抖动：正弦波叠加，振幅 0.05-0.15 m/s²
//   - 触摸事件冲击脉冲：点击瞬间叠加短时冲量，指数衰减
//   - 5 种活动模式：STILL / HANDHELD / WALKING / TILTING / POCKET
//
// 性能：单次生成 < 1ms，不持有锁（仅 volatile 读 + 局部计算）。
//
// 目标 AOSP 路径: frameworks/base/services/core/java/com/android/server/spoof/SensorSpoofer.java
//
// 配套：
//   - 数据帧模型见 android.spoof.SensorFrame
//   - Java 层拦截点见 patches/17_SensorManager.md
//   - HAL 层拦截点见 patches/18_SensorHal.md

package com.android.server.spoof;

import android.os.SystemClock;
import android.spoof.SensorFrame;
import android.util.Log;

import java.util.Random;

/** @hide */
public final class SensorSpoofer {

    private static final String TAG = "SensorSpoofer";

    /** 传感器类型常量（与 SensorManager.TYPE_* 对齐） */
    private static final int TYPE_ACCELEROMETER = 1;
    private static final int TYPE_MAGNETIC_FIELD = 2;
    private static final int TYPE_GYROSCOPE = 4;

    /** 重力加速度基线（m/s²） */
    private static final float GRAVITY = 9.81f;

    /** 高斯噪声标准差（m/s²）：均值 0，标准差 0.02 */
    private static final float ACCEL_NOISE_STD = 0.02f;

    /** 陀螺仪噪声标准差（rad/s） */
    private static final float GYRO_NOISE_STD = 0.005f;

    /** 触摸冲击脉冲衰减时长（毫秒） */
    private static final long TOUCH_IMPULSE_DECAY_MS = 120L;
    /** 触摸冲击脉冲峰值（m/s²，作用于 z 轴） */
    private static final float TOUCH_IMPULSE_PEAK = 1.2f;

    /** 活动模式 */
    public enum ActivityMode { STILL, HANDHELD, WALKING, TILTING, POCKET }

    private volatile ActivityMode mCurrentMode = ActivityMode.HANDHELD;
    private volatile boolean mEnabled = false;
    /** 模拟开始时间（elapsedRealtime 域），用于计算时间偏移驱动正弦波 */
    private volatile long mStartTimeMs = 0L;
    /** 触摸冲击脉冲注入时间戳，0 表示无待衰减脉冲 */
    private volatile long mTouchImpulseTimeMs = 0L;

    private final Random mRandom = new Random();

    /** 开启/关闭模拟，开启时记录开始时间用于计算时间偏移 */
    public void setEnabled(boolean enabled) {
        mEnabled = enabled;
        if (enabled) {
            mStartTimeMs = SystemClock.elapsedRealtime();
            Log.i(TAG, "sensor spoof enabled, mode=" + mCurrentMode);
        } else {
            Log.i(TAG, "sensor spoof disabled");
        }
    }

    public boolean isEnabled() {
        return mEnabled;
    }

    /** 切换活动模式 */
    public void setActivityMode(ActivityMode mode) {
        if (mode == null) return;
        mCurrentMode = mode;
        Log.i(TAG, "activity mode -> " + mode);
    }

    public ActivityMode getActivityMode() {
        return mCurrentMode;
    }

    /** 注入一次触摸冲击脉冲（点击瞬间叠加短时冲量），由 InputManager 拦截点调用 */
    public void injectTouchImpulse() {
        mTouchImpulseTimeMs = SystemClock.elapsedRealtime();
    }

    /**
     * 生成一帧数据。
     * 性能：单次生成 < 1ms，不持有锁，仅 volatile 读 + 局部计算。
     */
    public SensorFrame generateFrame(int sensorType) {
        long nowNs = System.nanoTime();
        long elapsedMs = mEnabled ? (SystemClock.elapsedRealtime() - mStartTimeMs) : 0L;
        float[] values;
        int accuracy = 3;
        switch (sensorType) {
            case TYPE_ACCELEROMETER:
                values = generateAccel(elapsedMs);
                break;
            case TYPE_GYROSCOPE:
                values = generateGyro(elapsedMs);
                break;
            case TYPE_MAGNETIC_FIELD:
                values = generateMag(elapsedMs);
                break;
            default:
                // 未支持的类型返回零向量，避免上层 NPE
                values = new float[]{0f, 0f, 0f};
                accuracy = 0;
        }
        return new SensorFrame(sensorType, nowNs, values, accuracy);
    }

    // ============ 加速度 ============

    /**
     * 生成加速度数据。基线 x=0, y=0, z=9.81（重力，设备平放屏幕朝上）。
     */
    private float[] generateAccel(long elapsedMs) {
        ActivityMode mode = mCurrentMode;
        float x = 0f, y = 0f, z = GRAVITY;
        switch (mode) {
            case STILL:
                // 仅高斯噪声
                break;
            case HANDHELD:
                // 5-8Hz 手抖动，振幅 0.08（叠加 6.5Hz 与 8Hz）
                x += sinWave(6.5f, 0.05f, elapsedMs) + sinWave(8.0f, 0.03f, elapsedMs);
                y += sinWave(5.0f, 0.04f, elapsedMs);
                z += sinWave(7.0f, 0.05f, elapsedMs);
                break;
            case WALKING:
                // 1-2Hz 步频冲击（振幅 1.5-2.0）+ 8-12Hz 手抖
                float step = sinWave(1.8f, 1.8f, elapsedMs);
                if (step < 0f) step = 0f;  // 脚步落地冲击单向
                z += step;
                x += sinWave(1.8f, 0.6f, elapsedMs);   // 步频横向摆动
                y += sinWave(3.6f, 0.4f, elapsedMs);   // 步频 2 倍频身体上下
                x += sinWave(10.0f, 0.08f, elapsedMs); // 高频手抖
                y += sinWave(9.0f, 0.06f, elapsedMs);
                z += sinWave(11.0f, 0.05f, elapsedMs);
                break;
            case TILTING:
                // 慢速倾斜（0.5Hz，±30°），重力在 x/z 间重新分配
                double tiltAngle = Math.sin(2.0 * Math.PI * 0.5 * elapsedMs / 1000.0)
                        * (Math.PI / 6.0);
                x = (float) (GRAVITY * Math.sin(tiltAngle));
                z = (float) (GRAVITY * Math.cos(tiltAngle));
                break;
            case POCKET:
                // 微弱噪声，z 稳定在重力附近（振幅 0.03）
                x += sinWave(0.3f, 0.02f, elapsedMs);
                y += sinWave(0.4f, 0.02f, elapsedMs);
                z += sinWave(0.5f, 0.03f, elapsedMs);
                break;
        }
        // 全模式叠加高斯噪声
        x += gaussianNoise(0.0, ACCEL_NOISE_STD);
        y += gaussianNoise(0.0, ACCEL_NOISE_STD);
        z += gaussianNoise(0.0, ACCEL_NOISE_STD);
        // 触摸冲击脉冲（指数衰减，主要作用于 z 轴）
        float impulse = touchImpulse();
        if (impulse != 0f) {
            z += impulse;
            x += impulse * 0.15f;
        }
        return new float[]{x, y, z};
    }

    // ============ 陀螺仪 ============

    /**
     * 生成陀螺仪数据。基线 0,0,0，各模式对应不同的角速度波动。
     */
    private float[] generateGyro(long elapsedMs) {
        ActivityMode mode = mCurrentMode;
        float x = 0f, y = 0f, z = 0f;
        switch (mode) {
            case STILL:
                // 几乎静止，仅极微弱噪声
                break;
            case HANDHELD:
                // 手抖引起的角速度波动（5-8Hz）
                x += sinWave(6.5f, 0.05f, elapsedMs);
                y += sinWave(5.5f, 0.04f, elapsedMs);
                z += sinWave(7.5f, 0.03f, elapsedMs);
                break;
            case WALKING:
                // 步频引起的躯干转动 + 手抖
                x += sinWave(1.8f, 0.3f, elapsedMs);
                y += sinWave(3.6f, 0.2f, elapsedMs);
                z += sinWave(1.8f, 0.15f, elapsedMs);
                x += sinWave(10.0f, 0.04f, elapsedMs);
                y += sinWave(9.0f, 0.03f, elapsedMs);
                break;
            case TILTING:
                // 慢速倾斜的角速度（0.5Hz）
                x += sinWave(0.5f, 0.2f, elapsedMs);
                break;
            case POCKET:
                // 走路时口袋里的微弱晃动
                x += sinWave(1.5f, 0.05f, elapsedMs);
                y += sinWave(2.0f, 0.04f, elapsedMs);
                break;
        }
        // 叠加陀螺仪高斯噪声
        x += gaussianNoise(0.0, GYRO_NOISE_STD);
        y += gaussianNoise(0.0, GYRO_NOISE_STD);
        z += gaussianNoise(0.0, GYRO_NOISE_STD);
        return new float[]{x, y, z};
    }

    // ============ 磁场 ============

    /**
     * 生成磁场数据。返回稳定的地球磁场值（~50μT）。
     * TILTING 模式下分量随姿态重新分配，其他模式稳定。
     */
    private float[] generateMag(long elapsedMs) {
        float bx = 25.0f;
        float by = -8.0f;
        float bz = 40.0f;  // magnitude ≈ 48.9μT
        if (mCurrentMode == ActivityMode.TILTING) {
            double angle = Math.sin(2.0 * Math.PI * 0.5 * elapsedMs / 1000.0)
                    * (Math.PI / 6.0);
            float mag = 49.0f;
            bx = (float) (mag * Math.sin(angle));
            bz = (float) (mag * Math.cos(angle));
        }
        // 微弱噪声（仪器精度限制）
        bx += gaussianNoise(0.0, 0.1);
        by += gaussianNoise(0.0, 0.1);
        bz += gaussianNoise(0.0, 0.1);
        return new float[]{bx, by, bz};
    }

    // ============ 工具方法 ============

    /** 当前触摸冲击脉冲值（指数衰减），无脉冲返回 0 */
    private float touchImpulse() {
        long t = mTouchImpulseTimeMs;
        if (t == 0L) return 0f;
        long sinceMs = SystemClock.elapsedRealtime() - t;
        if (sinceMs < 0L || sinceMs > TOUCH_IMPULSE_DECAY_MS) {
            return 0f;
        }
        float alpha = 1f - (float) sinceMs / TOUCH_IMPULSE_DECAY_MS;
        return TOUCH_IMPULSE_PEAK * alpha * alpha;  // 二次衰减
    }

    /** Box-Muller 变换生成高斯噪声 */
    private float gaussianNoise(double mean, double stdDev) {
        double u1 = mRandom.nextDouble();
        // 避免 log(0)
        while (u1 <= 0.0) u1 = mRandom.nextDouble();
        double u2 = mRandom.nextDouble();
        double z = Math.sqrt(-2.0 * Math.log(u1)) * Math.cos(2.0 * Math.PI * u2);
        return (float) (mean + stdDev * z);
    }

    /** 正弦波生成：freq(Hz) / amplitude / elapsedMs(自开始以来的毫秒) */
    private float sinWave(float freq, float amplitude, long elapsedMs) {
        double t = elapsedMs / 1000.0;
        return (float) (amplitude * Math.sin(2.0 * Math.PI * freq * t));
    }
}
