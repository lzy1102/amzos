// Copyright (C) 2026 The Android Open Source Project
//
// 改机配置数据类。序列化为 /persist/spoof/spoof_config.json。
// 通过 AIDL 在进程间传递（实现 Parcelable）。
//
// 目标 AOSP 路径: frameworks/base/core/java/android/spoof/SpoofConfig.java

package android.spoof;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.Parcel;
import android.os.Parcelable;

import java.util.HashMap;
import java.util.Map;

/** @hide */
public final class SpoofConfig implements Parcelable {

    /** 配置版本号，便于后续升级兼容 */
    public int version = 1;

    /** 选用的机型 profile 名（可空，表示手动配置） */
    @Nullable
    public String profileName;

    /** 覆盖参数表：key = system property 名（ro.product.model 等），value = 改机值 */
    @NonNull
    public Map<String, String> overrides = new HashMap<>();

    /** 真实参数快照（首次启用改机时记录，便于 reset 与对照） */
    @NonNull
    public Map<String, String> realSnapshot = new HashMap<>();

    /** 创建时间戳（毫秒） */
    public long createdAt;

    /** 最后应用时间戳（毫秒） */
    public long appliedAt;

    public SpoofConfig() {}

    protected SpoofConfig(@NonNull Parcel in) {
        version = in.readInt();
        profileName = in.readString();
        int n = in.readInt();
        for (int i = 0; i < n; i++) {
            overrides.put(in.readString(), in.readString());
        }
        int m = in.readInt();
        for (int i = 0; i < m; i++) {
            realSnapshot.put(in.readString(), in.readString());
        }
        createdAt = in.readLong();
        appliedAt = in.readLong();
    }

    public static final Creator<SpoofConfig> CREATOR = new Creator<SpoofConfig>() {
        @Override
        public SpoofConfig createFromParcel(Parcel in) {
            return new SpoofConfig(in);
        }

        @Override
        public SpoofConfig[] newArray(int size) {
            return new SpoofConfig[size];
        }
    };

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeInt(version);
        dest.writeString(profileName);
        dest.writeInt(overrides.size());
        for (Map.Entry<String, String> e : overrides.entrySet()) {
            dest.writeString(e.getKey());
            dest.writeString(e.getValue());
        }
        dest.writeInt(realSnapshot.size());
        for (Map.Entry<String, String> e : realSnapshot.entrySet()) {
            dest.writeString(e.getKey());
            dest.writeString(e.getValue());
        }
        dest.writeLong(createdAt);
        dest.writeLong(appliedAt);
    }
}
