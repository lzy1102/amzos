// Copyright (C) 2026 The Android Open Source Project
//
// 反 Hook 检测拦截（Java 层）。
// 运行在 App 进程（framework 层），拦截归因 SDK 的 Xposed/Zygisk/Magisk 检测。
//
// 拦截点：
//   1. ClassLoader.loadClass() / Class.forName() → XposedBridge / XposedHelpers
//   2. System.getProperty()                     → vpid / vappk 等 Xposed 标识
//   3. File.exists()                            → /data/adb/magisk / /sbin/.magisk
//   4. Runtime.exec() / ProcessBuilder          → su / which su / mount
//   5. PackageManager.getInstalledPackages()    → Xposed Installer / Magisk Manager
//
// Native 层（/proc/self/maps 过滤）见 anti_hook_hider.cpp。
//
// 目标 AOSP 路径: frameworks/base/core/java/android/spoof/AntiHookHider.java

package android.spoof;

import android.os.SystemProperties;
import android.util.Log;

import java.io.File;
import java.util.HashSet;
import java.util.Set;

/** @hide */
public final class AntiHookHider {

    private static final String TAG = "AntiHookHider";

    // 控制 property（由 SpoofApiHandler /create 设置，跟随 integrityLevel=3 自动开启）
    private static final String PROP_ENABLED = "persist.spoof.anti_hook_enabled";

    // ============ 黑名单 ============

    /** Xposed / Hook 框架类名前缀（命中即抛 ClassNotFoundException） */
    private static final String[] HOOK_CLASS_PREFIXES = {
            "de.robv.android.xposed.XposedBridge",
            "de.robv.android.xposed.XposedHelpers",
            "de.robv.android.xposed.XC_MethodHook",
            "de.robv.android.xposed.XC_MethodReplacement",
            "de.robv.android.xposed.installer",  // Xposed Installer
            "org.lsposed.manager",                // LSPosed
            "com.android.java.xposed",            // 旧版 Xposed
            "io.github.lsposed.lspop",            // LSPosed 变种
            "com.saurik.substrate.MS$Payload",    // Cydia Substrate
            "com.android.hook.Silk",              // 其他 hook 框架
    };

    /** Xposed 系统属性 key（命中返回 null） */
    private static final Set<String> HOOK_SYSTEM_PROPS = new HashSet<>();
    static {
        HOOK_SYSTEM_PROPS.add("vpid");
        HOOK_SYSTEM_PROPS.add("vappk");
        HOOK_SYSTEM_PROPS.add("xposed.version");
        HOOK_SYSTEM_PROPS.add("xposedpublic");
    }

    /** Magisk / Root 相关路径（File.exists() 返回 false） */
    private static final String[] ROOT_PATHS = {
            "/data/adb/magisk",
            "/data/adb/modules",
            "/data/adb/ksu",              // KernelSU
            "/data/adb/ap",               // APatch
            "/sbin/.magisk",
            "/system/xbin/su",
            "/system/bin/su",
            "/system/sbin/su",
            "/vendor/bin/su",
            "/data/local/tmp/su",
            "/data/local/bin/su",
            "/system/app/Superuser.apk",
            "/system/etc/init.d/99magisk",
            "/dev/.magisk.unblock",
            "/dev/.magisk.unblock.pending",
            // Xposed
            "/data/data/de.robv.android.xposed.installer",
            "/data/user/0/de.robv.android.xposed.installer",
            // LSPosed
            "/data/adb/lspd",
            "/data/adb/modules/zygisk_lsposed",
            // EdXposed
            "/data/adb/modules/riru_edxposed",
            "/data/adb/modules/zygisk_edxposed",
    };

    /** Root 检测命令关键词（Runtime.exec() / ProcessBuilder 拦截） */
    private static final String[] ROOT_CMD_KEYWORDS = {
            "su",
            "which su",
            "/system/xbin/which",
            "/system/bin/which",
            "magisk",
            "/data/adb/magisk",
            "busybox",
    };

    /** Magisk / Xposed App 包名（PackageManager 查询时隐藏） */
    private static final String[] HOOK_APP_PACKAGES = {
            "de.robv.android.xposed.installer",          // Xposed Installer
            "org.lsposed.manager",                        // LSPosed Manager
            "com.topjohnwu.magisk",                       // Magisk Manager
            "io.github.huskydg.magisk",                   // Magisk Delta
            "com.android.suspicious",                     // 旧名
            "me.bmax.apatch",                             // APatch
            "me.weishu.kernelsu",                         // KernelSU Manager
            "com.tsng.hidemyapplist",                     // HMA（App 隐藏工具）
    };

    private AntiHookHider() {}

    /** 是否启用反 Hook 检测 */
    public static boolean isEnabled() {
        return "1".equals(SystemProperties.get(PROP_ENABLED));
    }

    // ============ 1. ClassLoader.loadClass / Class.forName 拦截 ============

    /**
     * 判断类名是否为 Hook 框架类。
     * 在 ClassLoader.loadClass() 入口处调用，命中则抛 ClassNotFoundException。
     */
    public static boolean isHookClass(String className) {
        if (!isEnabled() || className == null) return false;
        for (String prefix : HOOK_CLASS_PREFIXES) {
            if (className.startsWith(prefix)) {
                Log.d(TAG, "hide hook class: " + className);
                return true;
            }
        }
        return false;
    }

    // ============ 2. System.getProperty 拦截 ============

    /**
     * 判断系统属性 key 是否为 Xposed 标识。
     * 在 System.getProperty() 入口处调用，命中则返回 null。
     */
    public static boolean isHookProperty(String key) {
        if (!isEnabled() || key == null) return false;
        if (HOOK_SYSTEM_PROPS.contains(key)) {
            Log.d(TAG, "hide hook property: " + key);
            return true;
        }
        return false;
    }

    // ============ 3. File.exists 拦截 ============

    /**
     * 判断路径是否为 Root/Magisk/Xposed 路径。
     * 在 File.exists() 入口处调用，命中则返回 false。
     */
    public static boolean isHiddenPath(String path) {
        if (!isEnabled() || path == null) return false;
        for (String p : ROOT_PATHS) {
            if (p.equals(path)) {
                Log.d(TAG, "hide root path: " + path);
                return true;
            }
        }
        return false;
    }

    // ============ 4. Runtime.exec / ProcessBuilder 拦截 ============

    /**
     * 判断命令是否为 Root 检测命令。
     * 在 Runtime.exec() / ProcessBuilder.start() 入口处调用，命中则抛 IOException。
     */
    public static boolean isRootCommand(String[] cmdArray) {
        if (!isEnabled() || cmdArray == null || cmdArray.length == 0) return false;
        String cmd = cmdArray[0];
        for (String keyword : ROOT_CMD_KEYWORDS) {
            if (keyword.equals(cmd)) {
                Log.d(TAG, "block root command: " + cmd);
                return true;
            }
        }
        // 检查整个命令字符串
        StringBuilder sb = new StringBuilder();
        for (String s : cmdArray) {
            sb.append(s).append(' ');
        }
        String fullCmd = sb.toString().trim();
        for (String keyword : ROOT_CMD_KEYWORDS) {
            if (fullCmd.contains(keyword)) {
                Log.d(TAG, "block root command (full): " + fullCmd);
                return true;
            }
        }
        return false;
    }

    // ============ 5. PackageManager 拦截 ============

    /**
     * 判断包名是否为 Hook/Root 管理 App。
     * 在 PackageManager.getInstalledPackages() / getPackageInfo() 过滤时调用。
     */
    public static boolean isHookApp(String packageName) {
        if (!isEnabled() || packageName == null) return false;
        for (String pkg : HOOK_APP_PACKAGES) {
            if (pkg.equals(packageName)) {
                Log.d(TAG, "hide hook app: " + packageName);
                return true;
            }
        }
        return false;
    }

    /** 批量过滤：从集合中移除 Hook App 包名 */
    public static <T extends java.util.Collection<String>> T filterHookApps(T packages) {
        if (!isEnabled() || packages == null) return packages;
        packages.removeIf(AntiHookHider::isHookApp);
        return packages;
    }
}
