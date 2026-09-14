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

    // 跨进程镜像属性：SpoofManagerService 把每个 override 写成
    // persist.vdpm.<FNV-1a 64 位十六进制>，值为 XOR+Base64 编码，
    // 避免第三方应用通过属性枚举直接读到 spoof 关键字与明文改机值。
    private static final String MIRROR_PREFIX = "persist.vdpm.";

    // 值混淆密钥（Java 与 bionic prop_spoof.cpp 必须保持一致）
    private static final byte[] OBF_KEY = {
            0x2b, 0x71, (byte) 0x9d, 0x14, (byte) 0xe6, 0x4f, 0x38, (byte) 0xa2,
            0x6d, (byte) 0xc9, 0x07, 0x53, (byte) 0xbe, (byte) 0x88, 0x31, (byte) 0xf0,
    };

    // 属性值上限 91 字节：编码后按 80 字符分块存储
    private static final int CHUNK_SIZE = 80;
    private static final int MAX_CHUNKS = 8;

    /** 逻辑 key -> 镜像属性名（FNV-1a 64） */
    @NonNull
    public static String mirrorName(@NonNull String key) {
        long hash = 0xcbf29ce484222325L;
        byte[] data = key.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        for (byte b : data) {
            hash ^= (b & 0xFF);
            hash *= 0x100000001b3L;
        }
        return MIRROR_PREFIX + String.format(java.util.Locale.US, "%016x", hash);
    }

    private static String encodeValue(@NonNull String value) {
        byte[] data = value.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        for (int i = 0; i < data.length; i++) {
            data[i] ^= OBF_KEY[i % OBF_KEY.length];
        }
        return android.util.Base64.encodeToString(data, android.util.Base64.NO_WRAP);
    }

    @Nullable
    private static String decodeValue(@Nullable String stored) {
        if (stored == null || stored.isEmpty()) return stored;
        try {
            byte[] data = android.util.Base64.decode(stored, android.util.Base64.DEFAULT);
            for (int i = 0; i < data.length; i++) {
                data[i] ^= OBF_KEY[i % OBF_KEY.length];
            }
            return new String(data, java.nio.charset.StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return stored;  // 兼容未编码的旧值
        }
    }

    /** 写入镜像属性（编码后分块写入，避免超过属性值 91 字节上限）；空值表示清除 */
    public static void setMirror(@NonNull String key, @Nullable String value) {
        String name = mirrorName(key);
        try {
            if (value == null || value.isEmpty()) {
                for (int i = 0; i < MAX_CHUNKS; i++) {
                    SystemProperties.set(name + "_" + i, "");
                }
                return;
            }
            String encoded = encodeValue(value);
            int chunks = 0;
            for (int off = 0; off < encoded.length() && chunks < MAX_CHUNKS; off += CHUNK_SIZE) {
                int end = Math.min(encoded.length(), off + CHUNK_SIZE);
                SystemProperties.set(name + "_" + chunks, encoded.substring(off, end));
                chunks++;
            }
            // 清除可能残留的旧分块
            if (chunks < MAX_CHUNKS) {
                SystemProperties.set(name + "_" + chunks, "");
            }
        } catch (Throwable ignored) {
        }
    }

    // 进程域判断（按 pid 缓存）：zygote/system_server/init 返回 false
    private static volatile int sAppDomain = -1;
    private static volatile int sAppDomainPid = -1;

    /** 当前进程是否 App 域（untrusted_app/platform_app/priv_app/runas_app） */
    public static boolean isAppDomain() {
        int pid = android.os.Process.myPid();
        if (sAppDomain >= 0 && sAppDomainPid == pid) {
            return sAppDomain == 1;
        }
        boolean result = false;
        try (java.io.BufferedReader reader = new java.io.BufferedReader(
                new java.io.FileReader("/proc/self/attr/current"))) {
            String ctx = reader.readLine();
            if (ctx != null) {
                result = ctx.contains("untrusted_app") || ctx.contains("platform_app")
                        || ctx.contains("priv_app") || ctx.contains("runas_app");
            }
        } catch (Throwable ignored) {
        }
        sAppDomain = result ? 1 : 0;
        sAppDomainPid = pid;
        return result;
    }

    // x86_64 模拟器上不改 CPU ABI，否则系统按 arm64 解包原生库会失败(-113)
    private static volatile int sRealAbiX86 = -1;

    private static boolean isX86Device() {
        int v = sRealAbiX86;
        if (v < 0) {
            String abi = SystemProperties.getRaw("ro.product.cpu.abilist", "");
            v = abi.contains("x86") ? 1 : 0;
            sRealAbiX86 = v;
        }
        return v == 1;
    }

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
        if (key.startsWith("ro.product.cpu.") && isX86Device()) {
            return null;
        }
        synchronized (sOverrides) {
            String v = sOverrides.get(key);
            if (v != null) return v;
        }
        return readMirror(key);
    }

    /**
     * 查询某 key 的覆盖值，未设置时返回 fallback。
     * 拦截点推荐使用此方法。
     */
    @NonNull
    public static String get(@NonNull String key, @NonNull String fallback) {
        String v = getOverride(key);
        return v != null ? v : fallback;
    }

    /** 读取持久化镜像属性（走 getRaw，避免被 SystemProperties.get 的拦截递归） */
    @Nullable
    private static String readMirror(@NonNull String key) {
        try {
            String v = readChunks(mirrorName(key));
            if (v != null) return v;
            // 服务端部分字段名与系统属性不一致（无 ro. 前缀），回退到别名镜像
            String alias = mirrorAlias(key);
            if (alias != null) {
                return readChunks(mirrorName(alias));
            }
            return null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 读取分块镜像并解码；无值返回 null */
    @Nullable
    private static String readChunks(@NonNull String name) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < MAX_CHUNKS; i++) {
            String part = SystemProperties.getRaw(name + "_" + i, null);
            if (part == null || part.isEmpty()) break;
            sb.append(part);
        }
        if (sb.length() == 0) return null;
        return decodeValue(sb.toString());
    }

    @Nullable
    private static String mirrorAlias(@NonNull String key) {
        switch (key) {
            case "ro.kernel.qemu":
                return "kernel_qemu";
            case "ro.dalvik.vm.native.bridge":
                return "vm_native_bridge";
            default:
                return null;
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
