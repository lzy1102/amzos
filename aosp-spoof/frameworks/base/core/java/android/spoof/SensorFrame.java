// Copyright (C) 2026 The Android Open Source Project
//
// 传感器数据帧模型，跨进程传递用。
// 由 SensorSpoofer（system_server）生成，经 binder 返回给 SystemSensorManager
// 拦截点（framework 层），用于替换 dispatchSensorEvent 中的真实传感器数据。
//
// 目标 AOSP 路径: frameworks/base/core/java/android/spoof/SensorFrame.java
//
// 配套：
//   - 生成器见 com.android.server.spoof.SensorSpoofer
//   - 拦截点见 patches/17_SensorManager.md

package android.spoof;

import android.annotation.NonNull;
import android.os.Parcel;
import android.os.Parcelable;

/** @hide */
public final class SensorFrame implements Parcelable {

    /** 传感器类型：1=ACCEL, 2=MAG, 4=GYRO（与 SensorManager.TYPE_* 对齐） */
    public final int type;

    /** 事件时间戳（纳秒，System.nanoTime() 域） */
    public final long timestampNs;

    /** 传感器值数组，长度 3 表示 x/y/z */
    @NonNull
    public final float[] values;

    /** 精度等级（0-3），默认 3（SENSOR_STATUS_ACCURACY_HIGH） */
    public final int accuracy;

    public SensorFrame(int type, long timestampNs, @NonNull float[] values, int accuracy) {
        this.type = type;
        this.timestampNs = timestampNs;
        this.values = values;
        this.accuracy = accuracy;
    }

    /** 默认精度为 3 的便捷构造器 */
    public SensorFrame(int type, long timestampNs, @NonNull float[] values) {
        this(type, timestampNs, values, 3);
    }

    private SensorFrame(@NonNull Parcel in) {
        type = in.readInt();
        timestampNs = in.readLong();
        int n = in.readInt();
        values = new float[n];
        in.readFloatArray(values);
        accuracy = in.readInt();
    }

    public static final Creator<SensorFrame> CREATOR = new Creator<SensorFrame>() {
        @Override
        public SensorFrame createFromParcel(Parcel in) {
            return new SensorFrame(in);
        }

        @Override
        public SensorFrame[] newArray(int size) {
            return new SensorFrame[size];
        }
    };

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeInt(type);
        dest.writeLong(timestampNs);
        dest.writeInt(values.length);
        dest.writeFloatArray(values);
        dest.writeInt(accuracy);
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("SensorFrame{type=");
        sb.append(type).append(", ts=").append(timestampNs).append(", values=[");
        for (int i = 0; i < values.length; i++) {
            if (i > 0) sb.append(",");
            sb.append(values[i]);
        }
        sb.append("], accuracy=").append(accuracy).append("}");
        return sb.toString();
    }
}
