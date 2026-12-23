// Copyright (C) 2026 The Android Open Source Project
//
// KeyStore 服务端拦截层。在 system_server 的 KeyStoreService 拦截 App 的
// getKey/getEntry 调用：当镜像目录 /persist/spoof/keystore/<uid>/<alias>.key
// 存在时（由 Patch 21 Keymaster HAL 在 generateKey/importKey 时 dump 明文），
// 直接根据元数据 algorithm 构造软件密钥返回，绕过 TEE 派生，实现跨设备
// KeyStore 密钥迁移。
//
// 仅在 persist.spoof.km_intercept_keys=1 时生效，默认关闭。
// 未命中或解析失败返回 null，让原 KeyStore 逻辑继续走 TEE。
//
// 覆盖范围：
// - getKey / get：软件密钥（AES/HMAC/RSA/EC），无用户认证要求，
//   因此生物识别门控（setUserAuthenticationRequired）的密钥也可用。
// - getCertificate / getCertificateChain：读取可选的 .cert / .chain 文件。
// - StrongBox：密钥材料永不出安全芯片，无法导出迁移；只能靠
//   attestation 拦截（Patch 25/26）让服务端接受新设备的证书链。
//
// 目标 AOSP 路径: frameworks/base/services/core/java/com/android/server/spoof/KeystoreSpoofHook.java
//
// 集成点：frameworks/base/keystore/java/android/security/KeyStore.java 的
// getKey(String alias, char[] pwd) 入口（或 get(String alias)），通过
// Binder.getCallingUid() 取 callerUid，调 interceptGetKey(callerUid, alias)。
// 详见 patches/24_KeystoreIntercept.md。

package com.android.server.spoof;

import android.os.SystemProperties;
import android.util.Log;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.Key;
import java.security.KeyFactory;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** @hide */
public final class KeystoreSpoofHook {
    private static final String TAG = "KeystoreSpoofHook";

    // Keymaster HAL dump 根目录（与 Patch 21 SpoofKeymasterDumper.cpp 一致）
    private static final String DUMP_ROOT = "/persist/spoof/keystore";

    // 拦截总开关，默认关闭
    private static final String PROP_INTERCEPT = "persist.spoof.km_intercept_keys";

    private KeystoreSpoofHook() {}

    /**
     * 拦截 App 的 getKey/getEntry 调用。
     * 命中镜像文件时构造软件密钥返回；未命中或解析失败返回 null，
     * 让原 KeyStore 逻辑继续走 TEE。
     *
     * @param callerUid 调用方 UID（通常通过 Binder.getCallingUid() 取得）
     * @param alias     App 在 KeyStore 中使用的 alias
     * @return 命中时返回软件密钥；否则返回 null
     */
    public static Key interceptGetKey(int callerUid, String alias) {
        if (!isEnabled()) return null;
        if (callerUid <= 0 || alias == null || alias.isEmpty()) return null;
        try {
            String safe = sanitizeAlias(alias);
            File uidDir = new File(DUMP_ROOT, String.valueOf(callerUid));
            File keyFile = new File(uidDir, safe + ".key");
            File metaFile = new File(uidDir, safe + ".meta.json");
            if (!keyFile.exists() || !metaFile.exists()) {
                return null;  // 未命中镜像，走原 TEE 逻辑
            }

            byte[] encoded = Files.readAllBytes(keyFile.toPath());
            if (encoded == null || encoded.length == 0) return null;

            JSONObject meta = readMeta(metaFile);
            if (meta == null) {
                Log.w(TAG, "meta parse failed, skip: uid=" + callerUid + " alias=" + alias);
                return null;
            }
            String algorithm = meta.optString("algorithm", null);
            if (algorithm == null || algorithm.isEmpty()) {
                Log.w(TAG, "meta without algorithm, skip: uid=" + callerUid + " alias=" + alias);
                return null;
            }

            Key key = buildKey(algorithm, encoded, meta);
            if (key != null) {
                Log.i(TAG, "intercept hit: uid=" + callerUid + " alias=" + alias
                        + " algo=" + algorithm + " len=" + encoded.length);
            }
            return key;
        } catch (Throwable t) {
            // 任何异常都吞掉，不破坏原 KeyStore 流程
            Log.w(TAG, "interceptGetKey failed uid=" + callerUid
                    + " alias=" + alias + ": " + t.getMessage());
            return null;
        }
    }

    /** 是否存在该 alias 的镜像（密钥或证书）。 */
    public static boolean interceptContainsAlias(int callerUid, String alias) {
        if (!isEnabled() || callerUid <= 0 || alias == null || alias.isEmpty()) return false;
        try {
            String safe = sanitizeAlias(alias);
            File uidDir = new File(DUMP_ROOT, String.valueOf(callerUid));
            return new File(uidDir, safe + ".key").exists()
                    || new File(uidDir, safe + ".cert").exists();
        } catch (Throwable t) {
            return false;
        }
    }

    /** 拦截 getCertificate：返回 <alias>.cert / .chain 中的第一张证书。 */
    public static X509Certificate interceptGetCertificate(int callerUid, String alias) {
        List<X509Certificate> chain = interceptGetCertificateChain(callerUid, alias);
        return chain.isEmpty() ? null : chain.get(0);
    }

    /**
     * 拦截 getCertificateChain：优先读 <alias>.chain（多段 DER 或 PEM），
     * 否则退回单个 <alias>.cert。文件不存在时返回空列表，走原 TEE 逻辑。
     */
    public static List<X509Certificate> interceptGetCertificateChain(
            int callerUid, String alias) {
        List<X509Certificate> out = new ArrayList<>();
        if (!isEnabled() || callerUid <= 0 || alias == null || alias.isEmpty()) return out;
        try {
            String safe = sanitizeAlias(alias);
            File uidDir = new File(DUMP_ROOT, String.valueOf(callerUid));
            File chainFile = new File(uidDir, safe + ".chain");
            File certFile = new File(uidDir, safe + ".cert");
            byte[] data = null;
            if (chainFile.exists()) {
                data = Files.readAllBytes(chainFile.toPath());
            } else if (certFile.exists()) {
                data = Files.readAllBytes(certFile.toPath());
            }
            if (data == null || data.length == 0) return out;
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            Collection<? extends java.security.cert.Certificate> certs =
                    cf.generateCertificates(new ByteArrayInputStream(data));
            for (java.security.cert.Certificate c : certs) {
                if (c instanceof X509Certificate) out.add((X509Certificate) c);
            }
        } catch (Throwable t) {
            Log.w(TAG, "interceptGetCertificateChain failed uid=" + callerUid
                    + " alias=" + alias + ": " + t.getMessage());
        }
        return out;
    }

    private static boolean isEnabled() {
        return "1".equals(SystemProperties.get(PROP_INTERCEPT, "0"));
    }

    /** 读取并解析 meta.json；失败返回 null */
    private static JSONObject readMeta(File metaFile) {
        try {
            byte[] data = Files.readAllBytes(metaFile.toPath());
            return new JSONObject(new String(data, StandardCharsets.UTF_8));
        } catch (Exception e) {
            Log.w(TAG, "readMeta failed: " + e.getMessage());
            return null;
        }
    }

    /**
     * 按 algorithm 构造软件密钥。
     * - AES  → SecretKeySpec(encoded, "AES")
     * - HMAC → SecretKeySpec(encoded, "HmacSHA" + bits)
     * - RSA  → KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec)
     * - EC   → KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec)
     *
     * bits 优先取 meta.size * 8，缺失时退回 encoded.length * 8。
     */
    // javax.crypto 不在 services.core 编译 classpath；运行时经反射加载。
    private static Key newSecretKeySpec(byte[] encoded, String algo) {
        try {
            java.lang.reflect.Constructor<?> ctor = Class
                .forName("javax.crypto.spec.SecretKeySpec")
                .getConstructor(byte[].class, String.class);
            return (Key) ctor.newInstance(encoded, algo);
        } catch (RuntimeException re) {
            throw re;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    /** digest 元数据（SHA256 等）→ JCE 的 HMAC 算法名，未知时按位数回退。 */
    private static String hmacAlgorithm(String digest, int bits) {
        String d = digest != null ? digest.toUpperCase() : "";
        if (d.startsWith("SHA-")) d = d.substring(4);
        else if (d.startsWith("SHA")) d = d.substring(3);
        if (!d.isEmpty() && d.matches("[0-9]+")) return "HmacSHA" + d;
        return "HmacSHA" + bits;
    }

    private static Key buildKey(String algorithm, byte[] encoded, JSONObject meta) {
        try {
            switch (algorithm.toUpperCase()) {
                case "AES":
                    return newSecretKeySpec(encoded, "AES");
                case "HMAC": {
                    // meta.size 是字节数；digest 决定 HmacSHA1/256/512
                    int size = meta.optInt("size", 0);
                    if (size <= 0) size = encoded.length;
                    return newSecretKeySpec(encoded,
                            hmacAlgorithm(meta.optString("digest", ""), size * 8));
                }
                case "RSA":
                    return KeyFactory.getInstance("RSA")
                            .generatePrivate(new PKCS8EncodedKeySpec(encoded));
                case "EC":
                    return KeyFactory.getInstance("EC")
                            .generatePrivate(new PKCS8EncodedKeySpec(encoded));
                default:
                    Log.w(TAG, "unsupported algorithm: " + algorithm);
                    return null;
            }
        } catch (Exception e) {
            Log.w(TAG, "buildKey failed algo=" + algorithm + ": " + e.getMessage());
            return null;
        }
    }

    /**
     * alias 文件名清洗。与 Patch 21 SpoofKeymasterDumper.cpp::sanitize_alias 保持一致：
     * 仅保留 [A-Za-z0-9_.-]，其余字符转 _xx。
     */
    private static String sanitizeAlias(String alias) {
        StringBuilder sb = new StringBuilder(alias.length());
        for (int i = 0; i < alias.length(); i++) {
            char c = alias.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '_' || c == '-' || c == '.') {
                sb.append(c);
            } else {
                sb.append(String.format("_%02x", (int) c & 0xff));
            }
        }
        return sb.toString();
    }
}
