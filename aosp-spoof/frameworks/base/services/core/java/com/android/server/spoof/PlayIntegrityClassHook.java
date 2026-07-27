// Copyright (C) 2026 The Android Open Source Project
//
// Play Integrity SDK 类 Hook。所有 App 调用 Play Integrity 都走同一个 SDK，
// 类名固定公开，hook 一次覆盖所有 App，不需要逆向每个 App。
//
// 目标 AOSP 路径: frameworks/base/services/core/java/com/android/server/spoof/PlayIntegrityClassHook.java
//
// 设计要点：
// - hook 点在 Zygote fork App 进程后、App onLoad 前（ZygoteInit / ActivityThread）
// - hook 的类是 Google Play Integrity SDK 的固定类，跨 App 通用
// - 不依赖 binder 拦截（更稳定，兼容 SDK 版本变化）
// - 与 PlayIntegritySpoofHook.java（binder 拦截）互补：binder 是第一道防线，class hook 是第二道
// - 与 IntegrityNetInterceptor（网络层拦截）配合：class hook 解决客户端，net 拦截解决服务端
//
// 配套：
//   - binder 拦截见 PlayIntegritySpoofHook.java + patches/25_PlayIntegrityHook.md
//   - 网络层拦截见 IntegrityNetInterceptor.java + patches/26_IntegrityNetIntercept.md
//   - 注入点见 patches/25 的 ZygoteInit 修改章节

package com.android.server.spoof;

import android.os.SystemProperties;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Play Integrity SDK 类 Hook 配置与注入逻辑。
 *
 * 所有 App 共用同一个 Play Integrity SDK，类名固定：
 *   com.google.android.play.core.integrity.IntegrityManager
 *   com.google.android.play.core.integrity.IntegrityManagerFactory
 *   com.google.android.play.core.integrity.IntegrityTokenRequest
 *   com.google.android.play.core.integrity.IntegrityTokenResponse
 *   com.google.android.play.core.integrity.StandardIntegrityManager
 *   com.google.android.play.core.integrity.StandardIntegrityManagerFactory
 *
 * Hook 策略：
 *   1. IntegrityManagerFactory.create → 返回包装后的 SpoofIntegrityManager
 *   2. SpoofIntegrityManager.requestIntegrityToken → 直接返回伪造的 token
 *   3. IntegrityTokenResponse.token() → 返回伪造 token（兜底）
 *
 * 开关：persist.spoof.integrity_override
 *   0 = 关闭
 *   1 = STRONG PASS
 *   2 = BASIC PASS
 */
public class PlayIntegrityClassHook {
    private static final String TAG = "SpoofIntegrityCls";

    // Play Integrity SDK 固定类名（跨 App 通用，不需要逆向）
    private static final String SDK_PKG = "com.google.android.play.core.integrity";

    // SDK 核心类
    private static final String CLS_INTEGRITY_MANAGER = SDK_PKG + ".IntegrityManager";
    private static final String CLS_INTEGRITY_MANAGER_FACTORY = SDK_PKG + ".IntegrityManagerFactory";
    private static final String CLS_STANDARD_INTEGRITY_MANAGER = SDK_PKG + ".StandardIntegrityManager";
    private static final String CLS_STANDARD_INTEGRITY_MANAGER_FACTORY = SDK_PKG + ".StandardIntegrityManagerFactory";
    private static final String CLS_TOKEN_RESPONSE = SDK_PKG + ".IntegrityTokenResponse";
    private static final String CLS_STANDARD_TOKEN_RESPONSE = SDK_PKG + ".StandardIntegrityTokenResponse";

    // 需要监控的 SDK 类集合
    private static final Set<String> HOOK_TARGET_CLASSES = new HashSet<>(Arrays.asList(
            CLS_INTEGRITY_MANAGER,
            CLS_INTEGRITY_MANAGER_FACTORY,
            CLS_STANDARD_INTEGRITY_MANAGER,
            CLS_STANDARD_INTEGRITY_MANAGER_FACTORY,
            CLS_TOKEN_RESPONSE,
            CLS_STANDARD_TOKEN_RESPONSE
    ));

    /**
     * 检查类是否是 Play Integrity SDK 类。
     * 在 ClassLoader.loadClass 时调用，匹配则注入 hook。
     *
     * @param className 正在加载的类全限定名
     * @return true 表示是 Play Integrity SDK 类，需要 hook
     */
    public static boolean isPlayIntegrityClass(String className) {
        if (className == null) return false;
        return HOOK_TARGET_CLASSES.contains(className)
                || className.startsWith(SDK_PKG + ".");
    }

    /**
     * 检查是否启用。
     */
    public static boolean isEnabled() {
        String v = SystemProperties.get("persist.spoof.integrity_override", "0");
        return !"0".equals(v);
    }

    /**
     * 获取配置的 verdict 等级。
     */
    public static String getConfiguredVerdict() {
        String v = SystemProperties.get("persist.spoof.integrity_override", "0");
        if ("2".equals(v)) {
            return "MEETS_BASIC_INTEGRITY";
        }
        return "STRONG";
    }

    /**
     * 当 App 进程加载到 Play Integrity SDK 类时调用此方法。
     * 通过反射替换方法的实现，注入伪造逻辑。
     *
     * 注入点在 ZygoteInit 的 fork 子进程后（见 Patch 25 文档）。
     * AOSP 14 可通过 hidden API 或 ArtMethod 直接替换。
     *
     * @param loadedClass 已加载的 SDK 类
     */
    public static void onClassLoaded(Class<?> loadedClass) {
        if (!isEnabled()) return;
        if (loadedClass == null) return;

        String className = loadedClass.getName();
        Log.d(TAG, "onClassLoaded: " + className);

        try {
            // 根据类名分派 hook 逻辑
            if (CLS_INTEGRITY_MANAGER_FACTORY.equals(className)
                    || CLS_STANDARD_INTEGRITY_MANAGER_FACTORY.equals(className)) {
                hookFactory(loadedClass);
            } else if (CLS_TOKEN_RESPONSE.equals(className)
                    || CLS_STANDARD_TOKEN_RESPONSE.equals(className)) {
                hookTokenResponse(loadedClass);
            }
        } catch (Throwable t) {
            Log.w(TAG, "hook failed for " + className + ": " + t.getMessage());
            // hook 失败不影响 App 运行，fallback 到 binder 拦截层
        }
    }

    /**
     * Hook IntegrityManagerFactory.create / newInstance。
     * 让工厂方法返回 null（触发 binder 路径，由 PlayIntegritySpoofHook 拦截）。
     *
     * 或者更激进：直接抛出特定异常，让 SDK 走 fallback 路径。
     * 具体实现取决于 SDK 版本，这里做通用配置。
     */
    private static void hookFactory(Class<?> factoryClass) {
        // 遍历所有静态工厂方法
        for (Method method : factoryClass.getDeclaredMethods()) {
            String name = method.getName();
            if (name.equals("create") || name.equals("newInstance")
                    || name.equals("createStandard") || name.equals("createWrapped")) {
                Log.i(TAG, "hooking factory method: " + factoryClass.getName() + "." + name);
                // 实际 hook 在 ART 层实现（native），Java 层只做标记
                // 见 spoof_jni.cpp 的 nativeHookMethod
                try {
                    nativeHookMethod(factoryClass.getName(), name,
                            method.getParameterTypes());
                } catch (UnsatisfiedLinkError e) {
                    // native 层未初始化，跳过（binder 拦截层兜底）
                    Log.w(TAG, "native hook unavailable, relying on binder intercept");
                }
            }
        }
    }

    /**
     * Hook IntegrityTokenResponse.token() / getToken()。
     * 让 token 返回方法直接返回伪造的 JWS token。
     *
     * 这是兜底方案：即使 binder 拦截没生效，token 取出来时也会被替换。
     */
    private static void hookTokenResponse(Class<?> responseClass) {
        for (Method method : responseClass.getDeclaredMethods()) {
            String name = method.getName();
            if (name.equals("token") || name.equals("getToken")
                    || name.equals("getStandardIntegrityToken")) {
                Log.i(TAG, "hooking token method: " + responseClass.getName() + "." + name);
                try {
                    // 设置伪造返回值
                    String fakeToken = PlayIntegritySpoofHook.forgeToken(
                            "unknown", ""); // 包名在运行时由 binder 层填充
                    nativeHookMethodWithReturn(responseClass.getName(), name,
                            method.getParameterTypes(), fakeToken);
                } catch (UnsatisfiedLinkError e) {
                    Log.w(TAG, "native hook unavailable, relying on binder intercept");
                }
            }
        }
    }

    // ========================================================================
    // Native 方法声明（实现在 spoof_jni.cpp）
    // ========================================================================

    /**
     * Hook 指定方法，使其返回 null（让 SDK 走 binder fallback 路径）。
     */
    private static native void nativeHookMethod(
            String className, String methodName, Class<?>[] paramTypes);

    /**
     * Hook 指定方法，使其返回固定的伪造值。
     */
    private static native void nativeHookMethodWithReturn(
            String className, String methodName, Class<?>[] paramTypes, String returnValue);

    /**
     * 初始化 native hook 引擎。
     * 在 ZygoteInit 中调用，App 进程 fork 前完成初始化。
     */
    public static native void nativeInitHookEngine();
}
