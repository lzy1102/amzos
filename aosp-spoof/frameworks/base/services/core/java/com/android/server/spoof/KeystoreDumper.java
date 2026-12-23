// Copyright (C) 2026 The Android Open Source Project
//
// KeyStore 镜像备份器。备份阶段把 /persist/spoof/keystore/<callerUid>/ 下
// 所有 .key 与 .meta.json 文件打包到指定目录的 <pkg>/ 子目录，写入
// .spoofpkg 的 keystore/<pkg>/ 路径，供跨设备还原时还原到目标机的
// /persist/spoof/keystore/<uid>/。
//
// 失败返回 null，不抛异常——备份流程不应被单个 App 提取失败中断。
//
// 目标 AOSP 路径: frameworks/base/services/core/java/com/android/server/spoof/KeystoreDumper.java
//
// 集成点：SpoofManagerService.doBackup 末尾调用
//   KeystoreDumper.dumpAllPackages(pkgs, pm, keystoreTmpDir)
// 把 keystoreTmpDir 下内容打入 .spoofpkg 的 keystore/<pkg>/ 路径。
// 详见 patches/24_KeystoreIntercept.md。

package com.android.server.spoof;

import android.content.pm.PackageManager;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** @hide */
public final class KeystoreDumper {
    private static final String TAG = "KeystoreDumper";

    // Keymaster HAL dump 根目录（与 Patch 21 一致）
    private static final String DUMP_ROOT = "/persist/spoof/keystore";

    private KeystoreDumper() {}

    /**
     * 打包指定 callerUid 下所有镜像密钥到 outDir/<pkg>/。
     *
     * @param callerUid 调用方 UID（即 App UID）
     * @param pkg       包名，用作输出子目录名
     * @param outDir    输出根目录（不存在则创建）
     * @return manifest JSON：
     *         {"pkg":..., "aliases":["alias1","alias2"], "dumpedAt":<ts>}
     *         失败返回 null
     */
    public static JSONObject dumpPackage(int callerUid, String pkg, File outDir) {
        if (callerUid <= 0 || pkg == null || pkg.isEmpty() || outDir == null) return null;
        File srcDir = new File(DUMP_ROOT, String.valueOf(callerUid));
        if (!srcDir.exists() || !srcDir.isDirectory()) {
            Log.w(TAG, "dumpPackage: no dump dir for uid=" + callerUid);
            return null;
        }
        File[] keys = srcDir.listFiles((d, name) -> name.endsWith(".key"));
        if (keys == null || keys.length == 0) {
            Log.w(TAG, "dumpPackage: empty dump dir for uid=" + callerUid);
            return null;
        }

        File destDir = new File(outDir, pkg);
        if (!destDir.exists() && !destDir.mkdirs()) {
            Log.w(TAG, "dumpPackage: cannot create outDir " + destDir);
            return null;
        }

        List<String> aliases = new ArrayList<>();
        long dumpedAt = System.currentTimeMillis();
        try {
            for (File keyFile : keys) {
                String keyName = keyFile.getName();
                final String base = keyName.substring(0, keyName.length() - ".key".length());
                File metaFile = new File(srcDir, base + ".meta.json");
                if (!copyFile(keyFile, new File(destDir, base + ".key"))) {
                    Log.w(TAG, "copy key failed: " + keyFile);
                    continue;
                }
                if (metaFile.exists()) {
                    copyFile(metaFile, new File(destDir, base + ".meta.json"));
                }
                // 同 alias 的其它产物（.cert / .chain 等）一并打包，
                // 供 KeystoreSpoofHook.interceptGetCertificate 使用。
                File[] extras = srcDir.listFiles((d, n) -> n.startsWith(base + ".")
                        && !n.equals(base + ".key") && !n.equals(base + ".meta.json"));
                if (extras != null) {
                    for (File extra : extras) {
                        copyFile(extra, new File(destDir, extra.getName()));
                    }
                }
                aliases.add(base);
            }
        } catch (Throwable t) {
            Log.w(TAG, "dumpPackage failed uid=" + callerUid + " pkg=" + pkg
                    + ": " + t.getMessage());
            return null;
        }

        if (aliases.isEmpty()) return null;

        JSONObject manifest = new JSONObject();
        try {
            manifest.put("pkg", pkg);
            manifest.put("aliases", new JSONArray(aliases));
            manifest.put("dumpedAt", dumpedAt);
            manifest.put("source", "keymaster_hal_dump");
        } catch (Exception e) {
            Log.w(TAG, "build manifest failed: " + e.getMessage());
            return null;
        }
        return manifest;
    }

    /**
     * 批量打包：通过 PackageManager 反查各 pkg 的 uid，逐个调 dumpPackage。
     *
     * @param pkgs   要备份的包名列表
     * @param pm     PackageManager（用于查 uid）
     * @param outDir 输出根目录
     * @return 全局 manifest JSON：{pkg1: manifest, pkg2: manifest, ...}；
     *         无任何命中时返回 null
     */
    public static JSONObject dumpAllPackages(List<String> pkgs, PackageManager pm, File outDir) {
        if (pkgs == null || pkgs.isEmpty() || pm == null || outDir == null) return null;
        if (!outDir.exists() && !outDir.mkdirs()) {
            Log.w(TAG, "dumpAllPackages: cannot create outDir " + outDir);
            return null;
        }
        JSONObject all = new JSONObject();
        for (String pkg : pkgs) {
            try {
                int uid = pm.getApplicationInfo(pkg, 0).uid;
                JSONObject m = dumpPackage(uid, pkg, outDir);
                if (m != null) {
                    all.put(pkg, m);
                }
            } catch (Throwable t) {
                // 单个 pkg 失败不影响其他
                Log.w(TAG, "dumpAllPackages skip " + pkg + ": " + t.getMessage());
            }
        }
        return all.length() > 0 ? all : null;
    }

    /** 文件复制，目标父目录需已存在；失败返回 false */
    private static boolean copyFile(File src, File dst) {
        try (FileInputStream in = new FileInputStream(src);
             FileOutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return true;
        } catch (IOException e) {
            Log.w(TAG, "copyFile " + src + " -> " + dst + " failed: " + e.getMessage());
            return false;
        }
    }
}
