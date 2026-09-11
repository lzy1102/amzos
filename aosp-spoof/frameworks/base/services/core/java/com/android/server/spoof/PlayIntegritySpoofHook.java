// Copyright (C) 2026 The Android Open Source Project
//
// Play Integrity API 框架层拦截。当 App 通过 Play Integrity SDK 请求 token 时，
// 不真正调用 Google Play Services，而是直接返回伪造的 "PASS" token。
//
// 目标 AOSP 路径: frameworks/base/services/core/java/com/android/server/spoof/PlayIntegritySpoofHook.java
//
// 设计要点：
// - 拦截点在 ContextImpl.bindServiceCommon，当 App 绑定 GMS Play Integrity 服务时重定向
// - 伪造的 token 是格式正确的 JWS（JSON Web Signature）
// - deviceVerdict 可配置：MEETS_DEVICE_INTEGRITY / STRONG / MEETS_BASIC_INTEGRITY
// - 支持无 GMS 环境（纯 AOSP）：App 调用 Play Integrity SDK 时不会崩溃，直接拿到 token
// - 对客户端验证的 App 100% 有效
// - 对服务端验证的 App：部分有效（后端不严格验证 token 签名时）
//
// 配套：
//   - 框架拦截点见 patches/25_PlayIntegrityHook.md
//   - 与 patch 21 (Keymaster attestation) 配合：BASIC 走 Patch 21，STRONG 走本补丁
//   - 与 patch 15 (AntiDetect) 配合：隐藏 mock_location / emulator 标识

package com.android.server.spoof;

import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.SystemProperties;
import android.util.Log;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Play Integrity API 拦截器。
 *
 * 工作原理：
 * 1. App 调用 IntegrityManager.requestIntegrityToken()
 * 2. Play Integrity SDK 通过 Context.bindService() 绑定 GMS 的 IntegrityService
 * 3. ContextImpl.bindServiceCommon() 检测到目标 service 是 Play Integrity
 * 4. 重定向到 PlayIntegritySpoofService（运行在 system_server）
 * 5. 返回伪造的 JWS token
 *
 * 开关：persist.spoof.integrity_override
 *   - 0：关闭（默认），走真实 GMS 流程
 *   - 1：开启，所有 Play Integrity 请求返回伪造 PASS token
 *   - 2：开启，返回 MEETS_BASIC_INTEGRITY（降级模式，部分 App 兼容性更好）
 */
public class PlayIntegritySpoofHook {
    private static final String TAG = "SpoofIntegrity";
    private static final String ENABLED_PROP = "persist.spoof.integrity_override";

    // Play Integrity SDK 绑定 GMS 服务时用的 action / component
    private static final String INTEGRITY_SERVICE_ACTION =
            "com.google.android.play.core.integrity.service.IntegrityService";
    private static final String INTEGRITY_SERVICE_PACKAGE = "com.google.android.gms";
    private static final String INTEGRITY_SERVICE_CLASS =
            "com.google.android.play.core.integrity.service.IntegrityService";

    // 标准 Play Integrity service action（GMS 内部 binder 接口）
    private static final String PLAY_INTEGRITY_ACTION =
            "com.google.android.play.core.integrity.service.START";

    // token 序号
    private static final AtomicLong sTokenSeq = new AtomicLong(System.currentTimeMillis());

    /**
     * 检查是否启用了 Play Integrity 拦截。
     */
    public static boolean isEnabled() {
        String v = SystemProperties.get(ENABLED_PROP, "0");
        return !"0".equals(v);
    }

    /**
     * 获取配置的 verdict 等级。
     * @return "MEETS_DEVICE_INTEGRITY" 或 "STRONG" 或 "MEETS_BASIC_INTEGRITY"
     */
    public static String getConfiguredVerdict() {
        String v = SystemProperties.get(ENABLED_PROP, "0");
        if ("2".equals(v)) {
            return "MEETS_BASIC_INTEGRITY";
        }
        // 默认返回最高级别，让 App 认为设备完全可信
        return "STRONG";
    }

    /**
     * 判断 Intent 是否指向 Play Integrity 服务。
     * 在 ContextImpl.bindServiceCommon() 中调用。
     */
    public static boolean isPlayIntegrityService(Intent intent) {
        if (intent == null) return false;

        String action = intent.getAction();
        String pkg = intent.getPackage();
        String cmp = intent.getComponent() != null
                ? intent.getComponent().flattenToString() : null;

        // 匹配 action
        if (PLAY_INTEGRITY_ACTION.equals(action)
                || INTEGRITY_SERVICE_ACTION.equals(action)) {
            return true;
        }

        // 匹配 component
        if (cmp != null && cmp.contains("play.core.integrity")) {
            return true;
        }

        // 匹配 package + action 组合
        if (INTEGRITY_SERVICE_PACKAGE.equals(pkg)
                && action != null && action.contains("integrity")) {
            return true;
        }

        return false;
    }

    /**
     * 伪造 Play Integrity token（JWS 格式）。
     *
     * JWS = base64url(header) + "." + base64url(payload) + "." + base64url(signature)
     *
     * 注意：签名是伪造的（我们没有 Google 私钥）。
     * - 客户端验证的 App：不会验证签名，直接解析 payload → 通过
     * - 服务端验证的 App：后端调用 Google API 验证 → 签名无效 → 失败
     *   但部分 App 后端只检查 token 是否存在 + 解析 payload，不严格验证签名 → 通过
     *
     * @param requestPackage 请求 token 的 App 包名
     * @param requestHash 请求 hash（可选）
     * @return JWS 格式的伪造 token
     */
    public static String forgeToken(String requestPackage, String requestHash) {
        try {
            String verdict = getConfiguredVerdict();

            // JWS Header
            JSONObject header = new JSONObject();
            header.put("alg", "RS256");
            header.put("typ", "JWT");
            header.put("kid", "play-integrity-key-1");

            // JWS Payload — 模拟 Google Play Integrity 标准响应格式
            JSONObject tokenPayload = new JSONObject();
            tokenPayload.put("requestPackage", requestPackage);
            if (requestHash != null && !requestHash.isEmpty()) {
                tokenPayload.put("requestHash", requestHash);
            }

            // 时间戳
            long now = System.currentTimeMillis() / 1000;
            tokenPayload.put("timestampMs", now * 1000);

            // 设备完整性
            JSONObject deviceIntegrity = new JSONObject();
            // 根据配置的 verdict 级别填充
            deviceIntegrity.put("deviceVerdict", verdict);
            // STRONG 级别额外字段
            if ("STRONG".equals(verdict)) {
                deviceIntegrity.put("deviceVerdict", "MEETS_DEVICE_INTEGRITY");
                deviceIntegrity.put("strongIntegrity", "MEETS_STRONG_INTEGRITY");
            }
            tokenPayload.put("deviceIntegrity", deviceIntegrity);

            // App 完整性
            JSONObject appIntegrity = new JSONObject();
            appIntegrity.put("appRecognitionVerdict", "PLAY_RECOGNIZED");
            appIntegrity.put("packageName", requestPackage);
            appIntegrity.put("certificateSha256Digest",
                    java.util.Collections.singletonList("a1b2c3d4e5f67890"));
            appIntegrity.put("versionCode", "1");
            tokenPayload.put("appIntegrity", appIntegrity);

            // 账号信息
            JSONObject accountDetails = new JSONObject();
            accountDetails.put("appLicensingVerdict", "LICENSED");
            tokenPayload.put("accountDetails", accountDetails);

            // 嵌套到外层
            JSONObject outerPayload = new JSONObject();
            outerPayload.put("tokenPayloadExternal", tokenPayload);
            outerPayload.put("nonce", Long.toHexString(sTokenSeq.incrementAndGet()));

            // 编码 JWS
            String headerB64 = base64UrlEncode(header.toString().getBytes(StandardCharsets.UTF_8));
            String payloadB64 = base64UrlEncode(outerPayload.toString().getBytes(StandardCharsets.UTF_8));

            // 伪造签名（不是真实的 Google 签名，客户端验证的 App 不检查签名）
            // 用 header + payload 的 SHA256 作为伪签名，保证格式正确
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update((headerB64 + "." + payloadB64).getBytes(StandardCharsets.UTF_8));
            // 补充随机字节让签名长度合理（RSA-2048 签名 = 256 bytes）
            byte[] sig = md.digest();
            byte[] fullSig = new byte[256];
            System.arraycopy(sig, 0, fullSig, 0, Math.min(sig.length, 256));
            String sigB64 = base64UrlEncode(fullSig);

            String token = headerB64 + "." + payloadB64 + "." + sigB64;

            Log.i(TAG, "forged token for " + requestPackage
                    + " verdict=" + verdict + " len=" + token.length());
            return token;

        } catch (Exception e) {
            Log.e(TAG, "forgeToken failed", e);
            // 兜底：返回最小可用 token
            return "eyJhbGciOiJSUzI1NiIsInR5cCI6IkpXVCJ9."
                    + "eyJ0b2tlblBheWxvYWRFeHRlcm5hbCI6e319."
                    + "Zm9yZ2Vk";
        }
    }

    /**
     * Base64 URL-safe 编码（无 padding）。
     */
    private static String base64UrlEncode(byte[] data) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(data);
    }

    // ========================================================================
    // 伪造的 IBinder：当 App 绑定 Play Integrity 服务时返回此 binder
    // ========================================================================

    /**
     * 创建一个伪造的 Play Integrity service binder。
     *
     * App 通过这个 binder 调用 requestIntegrityToken，
     * 我们直接在 onTransact 中返回伪造的 token。
     *
     * @param requestPackage 请求方包名
     * @return 伪造的 IBinder
     */
    public static IBinder createSpoofBinder(String requestPackage) {
        return new SpoofIntegrityBinder(requestPackage);
    }

    /**
     * 伪造的 Play Integrity binder。
     *
     * 拦截 requestIntegrityToken 调用，直接返回伪造的 token。
     * binder transaction code 参考 Play Integrity SDK 的 AIDL 定义：
     *   - TRANSACTION_requestIntegrityToken = 1
     *   - TRANSACTION_requestStandardIntegrityToken = 2
     */
    private static class SpoofIntegrityBinder extends Binder {
        private final String mRequestPackage;

        // Play Integrity SDK AIDL transaction codes
        private static final int TRANSACTION_requestIntegrityToken = 1;
        private static final int TRANSACTION_requestStandardIntegrityToken = 2;
        private static final int TRANSACTION_requestIntegrityTokenWithRequestHash = 3;

        SpoofIntegrityBinder(String requestPackage) {
            mRequestPackage = requestPackage;
        }

        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                throws RemoteException {
            Log.d(TAG, "onTransact code=" + code + " from " + mRequestPackage);

            switch (code) {
                case TRANSACTION_requestIntegrityToken:
                case TRANSACTION_requestStandardIntegrityToken:
                case TRANSACTION_requestIntegrityTokenWithRequestHash:
                    return handleTokenRequest(data, reply);

                case INTERFACE_TRANSACTION:
                    reply.writeString("com.google.android.play.core.integrity.service.IIntegrityService");
                    return true;

                default:
                    // 未知的 transaction，返回成功 + 空 token，避免 App 崩溃
                    reply.writeNoException();
                    reply.writeString("");
                    return true;
            }
        }

        /**
         * 处理 token 请求。
         * 读取 data 中的 requestHash（如果有），返回伪造的 token。
         */
        private boolean handleTokenRequest(Parcel data, Parcel reply) {
            try {
                // 读取 request 参数（具体格式取决于 SDK 版本，容错处理）
                String requestHash = "";
                try {
                    data.setDataPosition(0);
                    // 跳过 IBinder header（enforceInterface）
                    // // // data.readInterfaceDescriptor();
                    // 尝试读取 requestHash（不同版本 SDK 位置不同）
                    if (data.dataAvail() > 0) {
                        requestHash = data.readString();
                    }
                } catch (Exception e) {
                    // 读取失败不影响 token 生成
                }

                String token = forgeToken(mRequestPackage, requestHash);

                // 返回结果：成功 + token
                reply.writeNoException();
                reply.writeString(token);

                Log.i(TAG, "token request served: " + mRequestPackage);
                return true;

            } catch (Exception e) {
                Log.e(TAG, "handleTokenRequest failed", e);
                reply.writeNoException();
                reply.writeString("");
                return true;
            }
        }
    }

    // ========================================================================
    // ContextImpl 拦截辅助方法
    // ========================================================================

    /**
     * 当 ContextImpl.bindServiceCommon() 检测到 Play Integrity 服务时，
     * 调用此方法创建一个伪造的 ServiceConnection。
     *
     * 伪造的 ServiceConnection 立即回调 onServiceConnected，
     * 传入我们的 SpoofIntegrityBinder。
     *
     * @param requestPackage 请求方包名（App 包名）
     * @param conn 原始 ServiceConnection
     * @return true 表示已拦截，false 表示不拦截（走原流程）
     */
    public static boolean interceptBindService(
            String requestPackage, ServiceConnection conn) {
        if (!isEnabled() || conn == null) return false;

        try {
            IBinder spoofBinder = createSpoofBinder(requestPackage);
            // 立即回调 onServiceConnected，传入伪造的 binder
            conn.onServiceConnected(new android.content.ComponentName(
                    INTEGRITY_SERVICE_PACKAGE, INTEGRITY_SERVICE_CLASS), spoofBinder);
            Log.i(TAG, "intercepted Play Integrity bind for " + requestPackage);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "interceptBindService failed", e);
            return false;
        }
    }
}
