// Copyright (C) 2026 The Android Open Source Project
//
// Framework 覆盖层：进程内静态内存表，存放当前生效的改机覆盖值。
// 所有 framework 拦截点（Build.java / SystemProperties.java / SettingsProvider 等）
// 在返回真实值前先调用 SpoofOverride.getOverride(key) 查询，命中则返回覆盖值。
//
// 说明：system_server 与各 App 进程是独立进程，静态表不跨进程共享。
// - 对 ro.* 只读属性：由 SpoofManagerService 在 boot 早期通过 native
//   __system_property_update 一次性写入，所有进程读 SystemProperties 即生效；
//   App 进程的 Build.java 静态字段在类加载时从 SystemProperties 读取，自然命中。
// - 对动态标识（IMEI/ANDROID_ID/MAC）：走 binder 实时查询 SpoofManagerService，
//   由 service 内部维护的真实覆盖表返回。
// 本类主要用于 system_server 自身进程内的快速查询与 service 的内存状态持有。
//
// 目标 AOSP 路径: frameworks/base/core/java/android/spoof/SpoofOverride.java

package android.spoof;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.SystemProperties;
import android.util.ArrayMap;

import java.util.Collections;
import java.util.Map;

/** @hide */
public final class SpoofOverride {

    private static final String TAG = "SpoofOverride";

    // 全局覆盖表（key 为 system property 名，如 ro.product.model）
    private static final ArrayMap<String, String> sOverrides = new ArrayMap<>();

    // 是否已初始化（从 persist 配置加载过）
    private static volatile boolean sInitialized = false;

    private SpoofOverride() {}

    /** 标记已从持久化配置加载完成 */
    public static void markInitialized() {
        sInitialized = true;
    }

    public static boolean isInitialized() {
        return sInitialized;
    }

    /** 设置/更新一组覆盖值（合并） */
    public static void setAll(@NonNull Map<String, String> map) {
        synchronized (sOverrides) {
            sOverrides.putAll(map);
        }
    }

    /** 设置单项覆盖 */
    public static void setOverride(@NonNull String key, @Nullable String value) {
        synchronized (sOverrides) {
            if (value == null) {
                sOverrides.remove(key);
            } else {
                sOverrides.put(key, value);
            }
        }
    }

    /** 清除单项 */
    public static void clearOverride(@NonNull String key) {
        synchronized (sOverrides) {
            sOverrides.remove(key);
        }
    }

    /** 清空所有覆盖 */
    public static void clearAll() {
        synchronized (sOverrides) {
            sOverrides.clear();
        }
    }

    /**
     * 查询某 key 的覆盖值。
     * @return 覆盖值，未设置返回 null
     */
    @Nullable
    public static String getOverride(@NonNull String key) {
        synchronized (sOverrides) {
            return sOverrides.get(key);
        }
    }

    /**
     * 查询某 key 的覆盖值，未设置时返回 fallback。
     * 拦截点推荐使用此方法。
     */
    @NonNull
    public static String get(@NonNull String key, @NonNull String fallback) {
        synchronized (sOverrides) {
            String v = sOverrides.get(key);
            return v != null ? v : fallback;
        }
    }

    /** 获取只读快照 */
    @NonNull
    public static Map<String, String> snapshot() {
        synchronized (sOverrides) {
            return new ArrayMap<>(sOverrides);
        }
    }

    /** 是否存在任意覆盖 */
    public static boolean hasOverrides() {
        synchronized (sOverrides) {
            return !sOverrides.isEmpty();
        }
    }
}
