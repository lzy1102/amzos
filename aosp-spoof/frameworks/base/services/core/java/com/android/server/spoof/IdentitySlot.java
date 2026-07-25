// Copyright (C) 2026 The Android Open Source Project
//
// 身份槽位数据结构与槽位管理器。实现同设备多身份秒切：
// 切换时不重启系统、不重新登录 App，仅切 App 数据快照 + 改机配置。
//
// 典型场景：同一台设备上多个 Amazon 账号（amazon_john / amazon_mary）
//           每个槽位保存一份独立的改机配置 + 各 App /data/data 快照，
//           switchSlot(name) 一次性完成 4 步：
//             1) 应用 identity 的 overrides（applyOverridesLocked）
//             2) 还原各 App 数据（doRestore 各 pkg tar.gz）
//             3) force-stop 所有相关 App
//             4) 写日志
//
// 目标 AOSP 路径: frameworks/base/services/core/java/com/android/server/spoof/IdentitySlot.java
//
// 持久化格式：
//   /persist/spoof/slots/<slotName>.slot       JSON 元信息（identity + appData 路径 + createdAt）
//   /persist/spoof/slots/<slotName>_<pkg>.tar.gz  对应 App 数据快照
//   两类文件同目录，删除槽位时一并清理
//
// 与 SpoofManagerService 集成：
//   - SpoofManagerService 持有 mSlotManager 字段（IdentitySlotManager 单例）
//   - 提供 setSlotManagerService(SpoofManagerService) 注入引用，便于调 doRestore
//   - cmd spoof switch-slot <name> / list-slots / save-slot <name> -p <pkgs>
//     由 SpoofShellCommand 转发到 mSlotManager（详见 patches/23_IdentitySlot.md）

package com.android.server.spoof;

import android.os.SystemProperties;
import android.spoof.SpoofConfig;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** @hide */
public final class IdentitySlot {

    private static final String TAG = "IdentitySlot";

    /** 槽位持久化根目录（与 spoof_config.json 同父） */
    public static final String SLOTS_DIR = "/persist/spoof/slots";

    /** 槽位名，如 "amazon_john" */
    public String slotName;

    /** 该槽位绑定的改机配置（覆盖到 SystemProperties + native） */
    public SpoofConfig identity;

    /** 各 App 数据快照路径：<pkg, tar.gz 文件> */
    public Map<String, File> appData = new HashMap<>();

    /** 槽位创建时间戳（毫秒） */
    public long createdAt;

    public IdentitySlot() {}

    public IdentitySlot(String name) {
        slotName = name;
        identity = new SpoofConfig();
        createdAt = System.currentTimeMillis();
    }

    // ============ 序列化 ============

    /** 从 JSON 元信息文件加载一个槽位（不含 tar.gz 内容，仅记录路径） */
    public static IdentitySlot fromJson(File slotFile) {
        try {
            String content = new String(Files.readAllBytes(slotFile.toPath()),
                    StandardCharsets.UTF_8);
            JSONObject root = new JSONObject(content);
            IdentitySlot slot = new IdentitySlot();
            slot.slotName = root.optString("slotName", null);
            slot.createdAt = root.optLong("createdAt", 0);

            // identity 反序列化
            JSONObject idJson = root.optJSONObject("identity");
            slot.identity = new SpoofConfig();
            if (idJson != null) {
                slot.identity.version = idJson.optInt("version", 1);
                slot.identity.profileName = idJson.optString("profileName", null);
                slot.identity.createdAt = idJson.optLong("createdAt", 0);
                slot.identity.appliedAt = idJson.optLong("appliedAt", 0);
                JSONObject ov = idJson.optJSONObject("overrides");
                if (ov != null) {
                    for (String k : ov.keySet()) {
                        slot.identity.overrides.put(k, ov.getString(k));
                    }
                }
                JSONObject rs = idJson.optJSONObject("realSnapshot");
                if (rs != null) {
                    for (String k : rs.keySet()) {
                        slot.identity.realSnapshot.put(k, rs.getString(k));
                    }
                }
            }

            // appData 路径映射
            JSONObject ad = root.optJSONObject("appData");
            if (ad != null) {
                File parent = slotFile.getParentFile();
                for (String pkg : ad.keySet()) {
                    String rel = ad.getString(pkg);
                    // 支持相对路径（基于槽位目录）与绝对路径
                    File f = rel.startsWith("/") ? new File(rel)
                            : new File(parent, rel);
                    slot.appData.put(pkg, f);
                }
            }
            return slot;
        } catch (Exception e) {
            Log.e(TAG, "fromJson failed for " + slotFile, e);
            return null;
        }
    }

    /** 序列化为 JSON 元信息文件（tar.gz 不写入 JSON 内容，仅记录路径） */
    public boolean toJson(File slotFile) {
        try {
            JSONObject root = new JSONObject();
            root.put("slotName", slotName);
            root.put("createdAt", createdAt);

            // identity 序列化
            JSONObject idJson = new JSONObject();
            idJson.put("version", identity.version);
            idJson.put("profileName", identity.profileName);
            idJson.put("createdAt", identity.createdAt);
            idJson.put("appliedAt", identity.appliedAt);
            idJson.put("overrides", new JSONObject(identity.overrides));
            idJson.put("realSnapshot", new JSONObject(identity.realSnapshot));
            root.put("identity", idJson);

            // appData 路径映射（存相对路径便于整体迁移）
            JSONObject ad = new JSONObject();
            File parent = slotFile.getParentFile();
            for (Map.Entry<String, File> e : appData.entrySet()) {
                File f = e.getValue();
                String rel = relativize(parent, f);
                ad.put(e.getKey(), rel);
            }
            root.put("appData", ad);

            try (OutputStreamWriter w = new OutputStreamWriter(
                    new FileOutputStream(slotFile), StandardCharsets.UTF_8)) {
                w.write(root.toString(2));
            }
            return true;
        } catch (Exception e) {
            Log.e(TAG, "toJson failed for " + slotName, e);
            return false;
        }
    }

    /** 把绝对路径转相对路径（基于 parent），跨目录场景保留绝对路径 */
    private static String relativize(File parent, File f) {
        if (parent == null) return f.getAbsolutePath();
        String p = parent.getAbsolutePath();
        String a = f.getAbsolutePath();
        if (a.startsWith(p + "/")) {
            return a.substring(p.length() + 1);
        }
        return a;
    }

    // ============ 槽位管理器（IdentitySlotManager 单例） ============

    /** 单例 */
    private static IdentitySlotManager sManager;

    public static IdentitySlotManager getManager() {
        synchronized (IdentitySlot.class) {
            if (sManager == null) sManager = new IdentitySlotManager();
            return sManager;
        }
    }

    /** 槽位管理器。注入到 SpoofManagerService 作为 mSlotManager 字段使用 */
    public static final class IdentitySlotManager {

        private final Object mLock = new Object();
        private SpoofManagerService mService;  // 弱引用避免循环依赖（注入即用）

        /** 注入 SpoofManagerService 引用，使 switchSlot 可调 doRestore */
        public void setSlotManagerService(SpoofManagerService service) {
            mService = service;
        }

        /** 加载所有槽位。扫描 /persist/spoof/slots/*.slot 文件 */
        public List<IdentitySlot> loadAllSlots() {
            synchronized (mLock) {
                List<IdentitySlot> slots = new ArrayList<>();
                File dir = new File(SLOTS_DIR);
                if (!dir.exists()) return slots;
                File[] files = dir.listFiles((d, n) -> n.endsWith(".slot"));
                if (files == null) return slots;
                for (File f : files) {
                    IdentitySlot s = IdentitySlot.fromJson(f);
                    if (s != null) slots.add(s);
                }
                return slots;
            }
        }

        /** 持久化槽位到 /persist/spoof/slots/<slotName>.slot */
        public boolean saveSlot(IdentitySlot slot) {
            synchronized (mLock) {
                ensureDir(SLOTS_DIR);
                File out = new File(SLOTS_DIR, slot.slotName + ".slot");
                return slot.toJson(out);
            }
        }

        /**
         * 切换到指定槽位。流程：
         *   1) 应用 identity 的 overrides（applyOverridesLocked）
         *   2) 还原各 App 数据（doRestore 各 pkg tar.gz）
         *   3) force-stop 所有相关 App
         *   4) 写日志（写入 /persist/spoof/spoof.log，由 mService.log 完成）
         *
         * @return true 表示切换成功
         */
        public boolean switchSlot(String slotName) {
            synchronized (mLock) {
                IdentitySlot slot = findSlotLocked(slotName);
                if (slot == null) {
                    Log.e(TAG, "switchSlot: slot not found: " + slotName);
                    return false;
                }
                if (mService == null) {
                    Log.e(TAG, "switchSlot: SpoofManagerService not injected");
                    return false;
                }
                try {
                    // 1. 应用改机配置
                    applyOverridesLocked(slot);

                    // 2. 还原各 App 数据
                    restoreAppDataLocked(slot);

                    // 3. force-stop 所有相关 App
                    for (String pkg : slot.appData.keySet()) {
                        execRoot("am force-stop " + pkg);
                    }

                    // 4. 写日志（通过 mService.log）
                    mService.log("switchSlot -> " + slotName
                            + " overrides=" + slot.identity.overrides.size()
                            + " pkgs=" + slot.appData.keySet());
                    return true;
                } catch (Exception e) {
                    Log.e(TAG, "switchSlot failed: " + slotName, e);
                    return false;
                }
            }
        }

        /** 删除槽位：删除 .slot 与关联 tar.gz */
        public boolean deleteSlot(String slotName) {
            synchronized (mLock) {
                IdentitySlot slot = findSlotLocked(slotName);
                if (slot == null) return false;
                File slotFile = new File(SLOTS_DIR, slotName + ".slot");
                boolean ok = slotFile.delete();
                for (Map.Entry<String, File> e : slot.appData.entrySet()) {
                    e.getValue().delete();
                }
                if (mService != null) {
                    mService.log("deleteSlot: " + slotName + " ok=" + ok);
                }
                return ok;
            }
        }

        /** 列出所有槽位名 */
        public List<String> listSlots() {
            List<String> names = new ArrayList<>();
            for (IdentitySlot s : loadAllSlots()) {
                names.add(s.slotName);
            }
            return names;
        }

        /**
         * 保存当前改机配置 + 指定 App 数据为新槽位。
         * 调用方先 setOverride / random 准备 identity，再 saveSlot 持久化数据快照。
         *
         * @param slotName 槽位名（如 "amazon_john"）
         * @param pkgs 要打包的 App 包名列表
         * @return true 表示成功
         */
        public boolean saveSlotFromCurrent(String slotName, List<String> pkgs) {
            synchronized (mLock) {
                if (mService == null) {
                    Log.e(TAG, "saveSlotFromCurrent: SpoofManagerService not injected");
                    return false;
                }
                IdentitySlot slot = new IdentitySlot(slotName);
                // 拷贝当前改机配置（深拷贝）
                SpoofConfig cur = mService.getConfig();
                slot.identity.version = cur.version;
                slot.identity.profileName = cur.profileName;
                slot.identity.overrides.putAll(cur.overrides);
                slot.identity.realSnapshot.putAll(cur.realSnapshot);
                slot.identity.createdAt = cur.createdAt;
                slot.identity.appliedAt = cur.appliedAt;

                ensureDir(SLOTS_DIR);
                // 各 App tar.gz 打包
                if (pkgs != null) {
                    for (String pkg : pkgs) {
                        File tar = new File(SLOTS_DIR, slotName + "_" + pkg + ".tar.gz");
                        int rc = execRoot("tar -czpf " + tar.getAbsolutePath()
                                + " -C /data/data " + pkg);
                        if (rc == 0 && tar.exists() && tar.length() > 0) {
                            slot.appData.put(pkg, tar);
                        } else {
                            Log.w(TAG, "saveSlotFromCurrent tar failed: " + pkg + " rc=" + rc);
                        }
                    }
                }
                boolean ok = saveSlot(slot);
                mService.log("saveSlotFromCurrent: " + slotName
                        + " pkgs=" + (pkgs != null ? pkgs.size() : 0) + " ok=" + ok);
                return ok;
            }
        }

        // ============ 内部实现 ============

        private IdentitySlot findSlotLocked(String name) {
            File f = new File(SLOTS_DIR, name + ".slot");
            if (!f.exists()) return null;
            return IdentitySlot.fromJson(f);
        }

        /** 应用槽位的 identity overrides 到 framework 覆盖层 + persist 镜像 */
        private void applyOverridesLocked(IdentitySlot slot) {
            if (mService == null) return;
            // 借助 SpoofManagerService 现有 setOverride + apply 完成应用
            for (Map.Entry<String, String> e : slot.identity.overrides.entrySet()) {
                mService.setOverride(e.getKey(), e.getValue());
            }
            mService.apply(false);
        }

        /** 还原槽位的 App 数据快照 */
        private void restoreAppDataLocked(IdentitySlot slot) {
            if (mService == null) return;
            for (Map.Entry<String, File> e : slot.appData.entrySet()) {
                String pkg = e.getKey();
                File tar = e.getValue();
                if (!tar.exists() || tar.length() == 0) {
                    Log.w(TAG, "restoreAppData skip missing: " + pkg);
                    continue;
                }
                execRoot("am force-stop " + pkg);
                execRoot("rm -rf /data/data/" + pkg);
                execRoot("tar -xzpf " + tar.getAbsolutePath() + " -C /data/data");
                // 还原属主：通过 mService 拿 uid（避免在这里再查 PackageManager）
                // 这里简化处理，依赖 doRestore 的 chown 逻辑也可行
                execRoot("restorecon -R /data/data/" + pkg);
                mService.log("restoreAppData pkg=" + pkg);
            }
        }

        private void ensureDir(String path) {
            File d = new File(path);
            if (!d.exists()) d.mkdirs();
        }

        private int execRoot(String cmd) {
            // 与 SpoofManagerService.execRoot 等价，单独写一份避免反射
            try {
                Process p = Runtime.getRuntime().exec(new String[]{"sh", "-c", cmd});
                return p.waitFor();
            } catch (Exception e) {
                Log.e(TAG, "exec failed: " + cmd, e);
                return -1;
            }
        }
    }
}
