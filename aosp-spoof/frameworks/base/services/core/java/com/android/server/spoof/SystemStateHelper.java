// Copyright (C) 2026 The Android Open Source Project
//
// 系统级登录/授权状态迁移助手：
//   1) AccountManager 账户库（accounts_ce.db / accounts_de.db + WAL）
//   2) 各 App 的 appops（悬浮窗、用量统计等）与特殊权限
//      （无障碍服务、通知监听、通知策略访问）
//
// 账户库通过整库文件快照迁移：还原时先把目标机现有库改名留底，
// 再写入备份库，避免 system_server 持有的旧句柄覆盖新文件。
// 账户库由 AccountManagerService 缓存在内存，**需重启后生效**。
//
// 目标 AOSP 路径:
//   frameworks/base/services/core/java/com/android/server/spoof/SystemStateHelper.java

package com.android.server.spoof;

import android.app.AppOpsManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.FileUtils;
import android.os.SELinux;
import android.provider.Settings;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** @hide */
final class SystemStateHelper {
    private static final String TAG = "SystemStateHelper";

    static final String ACCOUNTS_ZIP_PREFIX = "system/accounts/";

    // AccountManagerService 的 CE / DE 数据库（user 0）及其 WAL/SHM
    private static final String[] ACCOUNT_DB_FILES = {
            "/data/system_ce/0/accounts_ce.db",
            "/data/system_ce/0/accounts_ce.db-wal",
            "/data/system_ce/0/accounts_ce.db-shm",
            "/data/system_de/0/accounts_de.db",
            "/data/system_de/0/accounts_de.db-wal",
            "/data/system_de/0/accounts_de.db-shm",
    };

    private static final String SEC_ACCESSIBILITY_SERVICES = "enabled_accessibility_services";
    private static final String SEC_NOTIFICATION_LISTENERS = "enabled_notification_listeners";
    private static final String SEC_NOTIFICATION_POLICY_PKGS =
            "enabled_notification_policy_access_packages";

    private SystemStateHelper() {}

    // ============ 1. AccountManager 账户库 ============

    /**
     * 把账户库文件写入备份 zip（system/accounts/<文件名>）。
     * 无文件可备份时返回 null。
     */
    static JSONObject backupAccounts(ZipOutputStream zos) {
        JSONArray files = new JSONArray();
        for (String path : ACCOUNT_DB_FILES) {
            File f = new File(path);
            if (!f.isFile() || f.length() == 0) continue;
            // 先完整读入内存，避免写 zip 中途失败留下半截 entry
            byte[] data;
            try (FileInputStream in = new FileInputStream(f)) {
                java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) baos.write(buf, 0, n);
                data = baos.toByteArray();
            } catch (Throwable t) {
                Log.w(TAG, "read account db failed: " + path + " " + t.getMessage());
                continue;
            }
            try {
                zos.putNextEntry(new ZipEntry(ACCOUNTS_ZIP_PREFIX + f.getName()));
                zos.write(data);
                zos.closeEntry();
                files.put(f.getName());
            } catch (Throwable t) {
                Log.w(TAG, "backup account db failed: " + path + " " + t.getMessage());
                break;  // zip 流状态可能已损坏，停止后续写入
            }
        }
        if (files.length() == 0) return null;
        try {
            JSONObject m = new JSONObject();
            m.put("files", files);
            m.put("backedUpAt", System.currentTimeMillis());
            return m;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 还原账户库：现有库先改名留底（.pre-restore-<ts>），再写入备份文件。
     * 返回 true 表示有文件被还原，**需要重启**才能让 AccountManagerService 重新加载。
     */
    static boolean restoreAccounts(File srcDir) {
        if (srcDir == null || !srcDir.isDirectory()) return false;
        File[] files = srcDir.listFiles();
        if (files == null || files.length == 0) return false;
        String ts = String.valueOf(System.currentTimeMillis());
        // 1. 把目标机现有的 db / wal / shm 全部挪走，避免旧句柄和旧 WAL 污染
        Map<String, File> renamed = new java.util.LinkedHashMap<>();
        for (String path : ACCOUNT_DB_FILES) {
            File f = new File(path);
            if (!f.exists()) continue;
            File old = new File(path + ".pre-restore-" + ts);
            if (f.renameTo(old)) {
                renamed.put(path, old);
            } else {
                Log.w(TAG, "rename failed: " + path);
            }
        }
        // 2. 写入备份文件
        boolean restored = false;
        for (File src : files) {
            String target = accountPathForName(src.getName());
            if (target == null) continue;
            File dst = new File(target);
            File parent = dst.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            if (copyFile(src, dst)) {
                FileUtils.setPermissions(dst, 0600, 1000, 1000);
                try {
                    SELinux.restorecon(dst);
                } catch (Throwable ignored) {
                }
                restored = true;
            }
        }
        // 2.1 一个都没写成功：回滚留底，避免账户库凭空消失
        if (!restored) {
            for (Map.Entry<String, File> e : renamed.entrySet()) {
                e.getValue().renameTo(new File(e.getKey()));
            }
            Log.w(TAG, "restoreAccounts failed, rolled back");
            return false;
        }
        if (restored) {
            // 清理更早的留底（保留本次）
            for (String dirPath : new String[]{"/data/system_ce/0", "/data/system_de/0"}) {
                File[] olds = new File(dirPath).listFiles(
                        (d, n) -> n.contains(".pre-restore-") && !n.endsWith(ts));
                if (olds != null) {
                    for (File o : olds) o.delete();
                }
            }
        }
        Log.i(TAG, "restoreAccounts restored=" + restored + " (reboot required)");
        return restored;
    }

    private static String accountPathForName(String name) {
        if (name == null) return null;
        if (name.startsWith("accounts_ce.db")) return "/data/system_ce/0/" + name;
        if (name.startsWith("accounts_de.db")) return "/data/system_de/0/" + name;
        return null;
    }

    // ============ 2. appops / 特殊权限 ============

    /** 备份各包的 appops 与特殊权限，返回 {pkg: {appops:[...], accessibility:[...], ...}}。 */
    static JSONObject backupPackageState(Context ctx, List<String> pkgs) {
        JSONObject all = new JSONObject();
        if (ctx == null || pkgs == null) return all;
        AppOpsManager aom = ctx.getSystemService(AppOpsManager.class);
        ContentResolver cr = ctx.getContentResolver();
        String accEnabled = Settings.Secure.getString(cr, SEC_ACCESSIBILITY_SERVICES);
        String listeners = Settings.Secure.getString(cr, SEC_NOTIFICATION_LISTENERS);
        String policyPkgs = Settings.Secure.getString(cr, SEC_NOTIFICATION_POLICY_PKGS);
        for (String pkg : pkgs) {
            int uid = packageUid(ctx, pkg);
            if (uid <= 0) continue;
            try {
                JSONObject st = new JSONObject();
                if (aom != null) {
                    JSONArray ops = new JSONArray();
                    List<AppOpsManager.PackageOps> po = aom.getOpsForPackage(uid, pkg, null);
                    if (po != null) {
                        for (AppOpsManager.PackageOps p : po) {
                            for (AppOpsManager.OpEntry e : p.getOps()) {
                                if (e.getMode() == AppOpsManager.MODE_DEFAULT) continue;
                                JSONObject op = new JSONObject();
                                op.put("op", AppOpsManager.opToName(e.getOp()));
                                op.put("mode", e.getMode());
                                ops.put(op);
                            }
                        }
                    }
                    if (ops.length() > 0) st.put("appops", ops);
                }
                JSONArray acc = componentsOfPackage(accEnabled, pkg, ":");
                if (acc.length() > 0) st.put("accessibility", acc);
                JSONArray nl = componentsOfPackage(listeners, pkg, ":");
                if (nl.length() > 0) st.put("notificationListeners", nl);
                if (containsLine(policyPkgs, pkg)) {
                    st.put("notificationPolicyAccess", true);
                }
                if (st.length() > 0) all.put(pkg, st);
            } catch (Throwable t) {
                Log.w(TAG, "backupPackageState skip " + pkg + ": " + t.getMessage());
            }
        }
        return all;
    }

    /**
     * 还原 appops 与特殊权限。调用方须在 App 数据还原之后执行。
     * 返回成功恢复的条目数。
     */
    static int restorePackageState(Context ctx, JSONObject state) {
        if (ctx == null || state == null) return 0;
        AppOpsManager aom = ctx.getSystemService(AppOpsManager.class);
        ContentResolver cr = ctx.getContentResolver();
        int count = 0;
        for (String pkg : keySet(state)) {
            JSONObject st = state.optJSONObject(pkg);
            if (st == null) continue;
            int uid = packageUid(ctx, pkg);
            if (uid <= 0) continue;
            JSONArray ops = st.optJSONArray("appops");
            if (ops != null && aom != null) {
                for (int i = 0; i < ops.length(); i++) {
                    JSONObject op = ops.optJSONObject(i);
                    if (op == null) continue;
                    int code = AppOpsManager.strOpToOp(op.optString("op", ""));
                    if (code < 0) continue;
                    int mode = op.optInt("mode", AppOpsManager.MODE_DEFAULT);
                    try {
                        aom.setMode(code, uid, pkg, mode);
                        count++;
                    } catch (Throwable t) {
                        try {
                            aom.setUidMode(code, uid, mode);
                            count++;
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }
            int acc = mergeSecureList(cr, SEC_ACCESSIBILITY_SERVICES,
                    st.optJSONArray("accessibility"), ":");
            if (acc > 0) {
                Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1);
                count += acc;
            }
            count += mergeSecureList(cr, SEC_NOTIFICATION_LISTENERS,
                    st.optJSONArray("notificationListeners"), ":");
            if (st.optBoolean("notificationPolicyAccess", false)) {
                count += mergeSecureList(cr, SEC_NOTIFICATION_POLICY_PKGS,
                        new JSONArray().put(pkg), "\n");
            }
        }
        Log.i(TAG, "restorePackageState count=" + count);
        return count;
    }

    // ============ 工具 ============

    private static int packageUid(Context ctx, String pkg) {
        try {
            return ctx.getPackageManager().getApplicationInfo(pkg, 0).uid;
        } catch (PackageManager.NameNotFoundException e) {
            return -1;
        }
    }

    private static Set<String> keySet(JSONObject o) {
        Set<String> keys = new LinkedHashSet<>();
        java.util.Iterator<String> it = o.keys();
        while (it.hasNext()) keys.add(it.next());
        return keys;
    }

    private static boolean containsLine(String list, String pkg) {
        if (list == null) return false;
        for (String s : list.split("\n")) {
            if (s.trim().equals(pkg)) return true;
        }
        return false;
    }

    /** 从冒号分隔的 ComponentName 列表中挑出属于 pkg 的项。 */
    private static JSONArray componentsOfPackage(String list, String pkg, String sep) {
        JSONArray arr = new JSONArray();
        if (list == null) return arr;
        for (String s : list.split(sep)) {
            String c = s.trim();
            if (c.startsWith(pkg + "/")) arr.put(c);
        }
        return arr;
    }

    /** 把 toAdd 合并进逗号/冒号/换行分隔的 Settings.Secure 字符串，返回新增条数。 */
    private static int mergeSecureList(ContentResolver cr, String key,
            JSONArray toAdd, String sep) {
        if (toAdd == null || toAdd.length() == 0) return 0;
        String existing = Settings.Secure.getString(cr, key);
        LinkedHashSet<String> set = new LinkedHashSet<>();
        if (existing != null) {
            for (String s : existing.split(sep)) {
                if (!s.isEmpty()) set.add(s);
            }
        }
        int added = 0;
        for (int i = 0; i < toAdd.length(); i++) {
            String v = toAdd.optString(i, null);
            if (v != null && !v.isEmpty() && set.add(v)) added++;
        }
        if (added > 0) {
            Settings.Secure.putString(cr, key, String.join(sep, set));
        }
        return added;
    }

    private static boolean copyFile(File src, File dst) {
        try (FileInputStream in = new FileInputStream(src);
             FileOutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return true;
        } catch (IOException e) {
            Log.w(TAG, "copy " + src + " -> " + dst + " failed: " + e.getMessage());
            return false;
        }
    }
}
