// Copyright (C) 2026 The Android Open Source Project
//
// Play Integrity 网络层拦截器。当 App 把 Play Integrity token 发给自己的后端
// 验证时，在 AOSP 网络栈拦截这个请求，直接返回伪造的"验证通过"响应。
//
// 目标 AOSP 路径: frameworks/base/services/core/java/com/android/server/spoof/IntegrityNetInterceptor.java
//
// 设计要点：
// - 不需要逆向每个 App 的验证 API 端点
// - 通过请求特征自动识别 Play Integrity 验证请求：
//   1) 请求体含 JWS token（eyJ 开头的 base64 字符串）
//   2) 请求体含 "integrity" / "attestation" / "device_verdict" 等关键词
//   3) URL 含 verify / integrity / attestation / safety 等关键词
// - 在 AOSP 网络栈拦截，绕过 App 层的 SSL Pinning
// - 返回通用的"验证通过" JSON 响应
//
// 拦截层位：
//   App → OkHttp → SSL → Socket → [SocketImpl / NativeSocket] ← AOSP 在这里拦截
//                                                         ↓
//                                                   不真正发到 App 后端
//                                                   返回伪造的成功响应
//
// 配套：
//   - SDK 层 hook 见 PlayIntegrityClassHook.java（解决客户端验证）
//   - Binder 层拦截见 PlayIntegritySpoofHook.java（解决服务绑定）
//   - 本文件解决服务端验证：App → 后端的验证请求被拦截

package com.android.server.spoof;

import android.os.SystemProperties;
import android.util.Log;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Play Integrity 网络层拦截器。
 *
 * 工作原理：
 * 1. App 从 SDK 拿到 token（已被 Patch 25 伪造）
 * 2. App 把 token 发给自己的后端验证（HTTPS POST）
 * 3. AOSP 网络栈拦截这个请求
 * 4. 识别为 Play Integrity 验证请求（通过 token 格式 + URL 特征）
 * 5. 返回伪造的"验证通过"响应
 *
 * 开关：persist.spoof.integrity_net_intercept
 *   0 = 关闭（默认）
 *   1 = 开启，拦截所有 Play Integrity 验证请求
 *
 * 拦截范围：所有 App 的网络请求，按特征匹配，不影响无关请求。
 */
public class IntegrityNetInterceptor {
    private static final String TAG = "SpoofNetInt";

    private static final String ENABLED_PROP = "persist.spoof.integrity_net_intercept";

    // JWS token 格式特征：eyJ 开头（base64 编码的 {"alg":...}）
    private static final Pattern JWS_PATTERN = Pattern.compile(
            "eyJ[a-zA-Z0-9_-]+\\.[a-zA-Z0-9_-]+\\.[a-zA-Z0-9_-]+");

    // URL 特征关键词（验证端点常见路径）
    private static final Set<String> URL_KEYWORDS = new HashSet<>(Arrays.asList(
            "verify", "integrity", "attestation", "safety", "device-check",
            "device_check", "play-integrity", "play_integrity",
            "safetynet", "device-verification", "risk-assessment"
    ));

    // 请求体特征关键词
    private static final Set<String> BODY_KEYWORDS = new HashSet<>(Arrays.asList(
            "integrity", "attestation", "deviceVerdict", "device_verdict",
            "integrityToken", "integrity_token", "playIntegrity",
            "safetyNet", "safety_net", "nonce", "challenge"
    ));

    /**
     * 检查是否启用网络层拦截。
     */
    public static boolean isEnabled() {
        return "1".equals(SystemProperties.get(ENABLED_PROP, "0"));
    }

    /**
     * 判断 HTTP 请求是否是 Play Integrity 验证请求。
     *
     * 匹配条件（满足任意一条即拦截）：
     * 1. 请求体含 JWS token + URL 含验证关键词
     * 2. 请求体含 integrity/attestation 等关键词
     * 3. URL 含 play-integrity/verify-integrity 等强特征
     *
     * @param url 请求 URL
     * @param method HTTP 方法（POST/GET 等）
     * @param requestBody 请求体内容（可能为空）
     * @return true 表示是 Play Integrity 验证请求，需要拦截
     */
    public static boolean isIntegrityVerificationRequest(
            String url, String method, byte[] requestBody) {
        if (!isEnabled()) return false;

        String urlLower = url != null ? url.toLowerCase() : "";
        String bodyStr = requestBody != null && requestBody.length > 0
                ? new String(requestBody, StandardCharsets.UTF_8) : "";
        String bodyLower = bodyStr.toLowerCase();

        // 条件 1：请求体含 JWS token + URL 含验证关键词
        boolean hasJws = JWS_PATTERN.matcher(bodyStr).find();
        boolean urlHasKeyword = containsAny(urlLower, URL_KEYWORDS);
        if (hasJws && urlHasKeyword) {
            Log.d(TAG, "matched: JWS in body + keyword in URL: " + url);
            return true;
        }

        // 条件 2：请求体含 integrity/attestation 等关键词（POST 请求）
        if ("POST".equalsIgnoreCase(method) && containsAny(bodyLower, BODY_KEYWORDS)) {
            Log.d(TAG, "matched: integrity keyword in body: " + url);
            return true;
        }

        // 条件 3：URL 含强特征组合（双重确认，避免误伤）
        if (urlLower.contains("play-integrity") || urlLower.contains("play_integrity")
                || urlLower.contains("verify-integrity")
                || urlLower.contains("device-attestation")) {
            Log.d(TAG, "matched: strong URL pattern: " + url);
            return true;
        }

        return false;
    }

    // ============ per-App 响应模板 ============

    private static final String TEMPLATE_FILE = "/persist/spoof/net_templates.json";
    private static volatile String sCachedTemplateJson = null;
    private static volatile long sTemplateLoadTime = 0;
    private static final long TEMPLATE_TTL_MS = 60_000;  // 60 秒缓存

    /**
     * 加载 per-App 模板配置文件。
     * 文件格式：
     * {
     *   "com.paypay.app": {
     *     "response": "{\"result\":0,\"device_verified\":true}",
     *     "urlPattern": "paypay\\.com/.*verify"
     *   }
     * }
     */
    private static String loadTemplates() {
        long now = System.currentTimeMillis();
        if (sCachedTemplateJson != null && (now - sTemplateLoadTime) < TEMPLATE_TTL_MS) {
            return sCachedTemplateJson;  // 用缓存
        }
        try {
            java.io.File f = new java.io.File(TEMPLATE_FILE);
            if (!f.exists()) {
                sCachedTemplateJson = null;
                return null;
            }
            byte[] data = new byte[(int) f.length()];
            try (java.io.FileInputStream fis = new java.io.FileInputStream(f)) {
                fis.read(data);
            }
            sCachedTemplateJson = new String(data, StandardCharsets.UTF_8);
            sTemplateLoadTime = now;
            Log.i(TAG, "loaded per-App templates from " + TEMPLATE_FILE);
            return sCachedTemplateJson;
        } catch (Exception e) {
            Log.w(TAG, "load templates failed: " + e.getMessage());
            return null;
        }
    }

    /**
     * 查找指定包名的 per-App 模板。
     * 返回该 App 的自定义伪造响应 JSON，找不到返回 null（用通用模板）。
     */
    private static String findPerAppTemplate(String packageName) {
        String json = loadTemplates();
        if (json == null || packageName == null) return null;
        try {
            JSONObject all = new JSONObject(json);
            JSONObject tpl = all.optJSONObject(packageName);
            if (tpl != null) {
                return tpl.optString("response", null);
            }
        } catch (Exception e) {
            Log.w(TAG, "parse template failed: " + e.getMessage());
        }
        return null;
    }

    /**
     * 设置当前 App 包名（App 启动时由 Zygote 调用）。
     * 同时把 per-App 模板下发给 native 层。
     */
    public static void onAppProcessStarted(String packageName) {
        try {
            nativeSetCurrentPackage(packageName);
            String tmpl = findPerAppTemplate(packageName);
            if (tmpl != null) {
                nativeSetResponseTemplate(tmpl);
                Log.i(TAG, "applied per-App template for " + packageName);
            } else {
                // 清空 native 模板，用通用响应
                nativeSetResponseTemplate("");
            }
        } catch (UnsatisfiedLinkError e) {
            // native 层未加载，Java 层仍可用通用模板
        }
    }

    /**
     * 生成伪造的"验证通过"响应。
     *
     * 优先使用 per-App 模板，找不到用通用响应。
     * 通用 JSON 覆盖大部分 App 后端的验证结果格式：
     * {
     *   "status": "pass",
     *   "result": "valid",
     *   "deviceIntegrity": "STRONG",
     *   "deviceVerdict": "MEETS_DEVICE_INTEGRITY",
     *   "isValid": true,
     *   "verified": true,
     *   "code": 0,
     *   "message": "success"
     * }
     *
     * @return 伪造的响应体字节数组
     */
    public static byte[] forgeVerificationResponse() {
        // 优先使用 per-App 模板
        String perApp = findPerAppTemplate(getCurrentPackage());
        if (perApp != null && !perApp.isEmpty()) {
            Log.i(TAG, "using per-App template for " + getCurrentPackage());
            return perApp.getBytes(StandardCharsets.UTF_8);
        }

        // 用通用模板
        try {
            JSONObject resp = new JSONObject();
            // 通用状态字段（覆盖不同 App 后端的字段命名）
            resp.put("status", "pass");
            resp.put("result", "valid");
            resp.put("code", 0);
            resp.put("message", "success");

            // 设备完整性字段
            String verdict = PlayIntegrityClassHook.getConfiguredVerdict();
            resp.put("deviceIntegrity", verdict);
            resp.put("deviceVerdict", "MEETS_DEVICE_INTEGRITY");
            resp.put("integrityLevel", "STRONG");
            resp.put("verdict", "PASS");

            // 布尔型验证结果
            resp.put("isValid", true);
            resp.put("verified", true);
            resp.put("success", true);
            resp.put("passed", true);

            // App 完整性
            resp.put("appIntegrity", "PLAY_RECOGNIZED");
            resp.put("appRecognitionVerdict", "PLAY_RECOGNIZED");

            // 账号
            resp.put("appLicensingVerdict", "LICENSED");

            String json = resp.toString();
            Log.i(TAG, "forged verification response (generic): " + json);
            return json.getBytes(StandardCharsets.UTF_8);
        } catch (Exception e) {
            Log.e(TAG, "forge response failed", e);
            return "{\"status\":\"pass\",\"isValid\":true}".getBytes(StandardCharsets.UTF_8);
        }
    }

    /**
     * 获取当前 App 包名（由 onAppProcessStarted 设置）。
     */
    private static String getCurrentPackage() {
        try {
            return nativeGetCurrentPackage();
        } catch (UnsatisfiedLinkError e) {
            return "unknown";
        }
    }

    /**
     * 生成伪造的 HTTP 响应（含状态行 + 头 + 体）。
     *
     * @return 完整的 HTTP 响应字节流
     */
    public static byte[] forgeHttpResponse() {
        byte[] body = forgeVerificationResponse();
        String header = "HTTP/1.1 200 OK\r\n"
                + "Content-Type: application/json\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Connection: close\r\n"
                + "\r\n";
        byte[] headerBytes = header.getBytes(StandardCharsets.UTF_8);
        byte[] result = new byte[headerBytes.length + body.length];
        System.arraycopy(headerBytes, 0, result, 0, headerBytes.length);
        System.arraycopy(body, 0, result, headerBytes.length, body.length);
        return result;
    }

    /**
     * 辅助：字符串是否包含集合中任意关键词。
     */
    private static boolean containsAny(String text, Set<String> keywords) {
        if (text == null || text.isEmpty()) return false;
        for (String kw : keywords) {
            if (text.contains(kw)) return true;
        }
        return false;
    }

    // ========================================================================
    // Native 方法声明（实现在 com_android_server_spof_IntegrityNetInterceptor.cpp）
    // ========================================================================

    /**
     * 初始化 native 层网络拦截（hook libc 的 send/recv/write 等）。
     */
    public static native boolean nativeInitNativeIntercept();

    /**
     * 设置当前 App 包名（用于 per-App 模板查找）。
     */
    public static native void nativeSetCurrentPackage(String packageName);

    /**
     * 设置 per-App 伪造响应模板。
     * 传空字符串表示清空模板，用通用响应。
     */
    public static native void nativeSetResponseTemplate(String templateJson);

    /**
     * 获取当前 App 包名。
     */
    public static native String nativeGetCurrentPackage();

    /**
     * 刷新开关状态（属性变更后调用）。
     */
    public static native void nativeRefreshState();
}
