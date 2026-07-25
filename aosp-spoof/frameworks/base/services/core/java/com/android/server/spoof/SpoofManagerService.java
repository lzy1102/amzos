// Copyright (C) 2026 The Android Open Source Project
//
// 改机系统服务。运行在 system_server，提供 Binder 接口供系统 App 与 cmd spoof 调用。
// 职责：加载/持久化配置、应用覆盖到 framework、随机生成、备份/还原环境。
//
// 目标 AOSP 路径: frameworks/base/services/core/java/com/android/server/spoof/SpoofManagerService.java
//
// 配套：
//   - 注册点见 patches/SystemServer.java.patch
//   - ro.* 运行时更新依赖 native 库 libspoof_jni（见 native/spoof_jni.cpp）
//   - SELinux 见 system/sepolicy/private/spoof_server.te

package com.android.server.spoof;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.FileDescriptor;
import android.os.RemoteException;
import android.os.ResultReceiver;
import android.os.ShellCallback;
import android.os.SystemProperties;
import android.spoof.ISpoofManager;
import android.spoof.SpoofConfig;
import android.spoof.SpoofOverride;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** @hide */
public final class SpoofManagerService extends ISpoofManager.Stub {

    private static final String TAG = "SpoofManagerService";

    // persist 分区目录（survive factory reset）
    private static final String SPOOF_DIR = "/persist/spoof";
    private static final String CONFIG_FILE = SPOOF_DIR + "/spoof_config.json";
    private static final String PROFILES_FILE = "/system/etc/spoof/profiles.json";
    private static final String LOG_FILE = SPOOF_DIR + "/spoof.log";
    private static final String BACKUP_DIR = SPOOF_DIR + "/backups";
    private static final int MAX_BACKUPS = 5;

    // 需要拦截的属性白名单（ro.* 只读 + 动态标识）
    private static final String[] SPOOFED_KEYS = {
            "ro.product.model", "ro.product.brand", "ro.product.manufacturer",
            "ro.product.device", "ro.product.name",
            "ro.build.fingerprint", "ro.build.display.id", "ro.build.description",
            "ro.build.id", "ro.build.tags", "ro.build.type", "ro.build.product",
            "ro.boot.hardware", "ro.hardware", "ro.board.platform",
            "ro.bootloader", "ro.build.bootloader",
            "ro.product.cpu.abi", "ro.product.cpu.abilist",
            "ro.serialno", "ro.boot.serialno",
            "ro.sf.lcd_density",
            // 动态标识（非 system property，由各 framework 拦截点查询 persist.spoof.* 镜像）
            "persist.spoof.android_id",
            "persist.spoof.imei", "persist.spoof.imei2",
            "persist.spoof.meid", "persist.spoof.imsi",
            "persist.spoof.iccid", "persist.spoof.line1",
            "persist.spoof.wifi_mac"
    };

    private final Context mContext;
    private final Object mLock = new Object();
    private SpoofConfig mConfig;
    private List<JSONObject> mProfiles;   // 机型指纹库缓存
    private final Random mRandom = new Random();

    static {
        try {
            System.loadLibrary("spoof_jni");
        } catch (UnsatisfiedLinkError e) {
            Log.w(TAG, "libspoof_jni not loaded, ro.* runtime update disabled: " + e.getMessage());
        }
    }

    /** native: 更新共享内存中的属性值（含 ro.*），仅 system_server 域可用 */
    private static native boolean nativeUpdateProperty(String key, String value);

    public SpoofManagerService(Context context) {
        mContext = context;
        ensureDir(SPOOF_DIR);
        ensureDir(BACKUP_DIR);
        mConfig = loadConfig();
        // 启动时立即应用一次，使开机即带改机值
        applyOverridesLocked(false);
        log("SpoofManagerService started, overrides=" + mConfig.overrides.size());
    }

    // ============ ISpoofManager 实现 ============

    @Override
    public SpoofConfig getConfig() {
        synchronized (mLock) {
            return cloneConfig(mConfig);
        }
    }

    @Override
    public void setConfig(Bundle overrides) {
        enforceManage();
        synchronized (mLock) {
            mConfig.overrides.clear();
            for (String key : overrides.keySet()) {
                Object v = overrides.get(key);
                if (v != null) mConfig.overrides.put(key, v.toString());
            }
        }
        log("setConfig: " + overrides.size() + " entries");
    }

    @Override
    public void setOverride(String key, String value) {
        enforceManage();
        synchronized (mLock) {
            if (value == null) {
                mConfig.overrides.remove(key);
            } else {
                mConfig.overrides.put(key, value);
            }
        }
        log("setOverride " + key + "=" + value);
    }

    @Override
    public void clearOverride(String key) {
        enforceManage();
        synchronized (mLock) {
            mConfig.overrides.remove(key);
        }
    }

    @Override
    public boolean apply(boolean persist) {
        enforceManage();
        synchronized (mLock) {
            applyOverridesLocked(persist);
            mConfig.appliedAt = System.currentTimeMillis();
            if (persist) saveConfigLocked();
            log("apply persist=" + persist + " size=" + mConfig.overrides.size());
            return true;
        }
    }

    @Override
    public String randomGenerate(String profile) {
        enforceManage();
        synchronized (mLock) {
            try {
                ensureProfilesLoaded();
                if (mProfiles.isEmpty()) {
                    Log.w(TAG, "no profiles available");
                    return null;
                }
                JSONObject chosen;
                if (profile == null || profile.isEmpty()) {
                    chosen = mProfiles.get(mRandom.nextInt(mProfiles.size()));
                } else {
                    chosen = findProfile(profile);
                    if (chosen == null) {
                        Log.w(TAG, "profile not found: " + profile);
                        return null;
                    }
                }
                Map<String, String> map = profileToOverrides(chosen);
                // 首次启用改机时记录真实快照
                if (mConfig.realSnapshot.isEmpty()) {
                    snapshotReal();
                }
                mConfig.overrides.clear();
                mConfig.overrides.putAll(map);
                mConfig.profileName = chosen.optString("name");
                mConfig.createdAt = System.currentTimeMillis();
                log("randomGenerate profile=" + mConfig.profileName);
                return mConfig.profileName;
            } catch (Exception e) {
                Log.e(TAG, "randomGenerate failed", e);
                return null;
            }
        }
    }

    @Override
    public void reset() {
        enforceManage();
        synchronized (mLock) {
            mConfig.overrides.clear();
            mConfig.profileName = null;
            applyOverridesLocked(false);
            // 删除持久化配置
            new File(CONFIG_FILE).delete();
            // 清除 persist.spoof.* 镜像
            for (String k : SPOOFED_KEYS) {
                if (k.startsWith("persist.spoof.")) {
                    SystemProperties.set(k, "");
                }
            }
            log("reset: all overrides cleared");
        }
    }

    @Override
    public long backup(String path, List<String> pkgs) {
        enforceManage();
        synchronized (mLock) {
            File out = new File(path != null ? path
                    : BACKUP_DIR + "/" + System.currentTimeMillis() + ".spoofpkg");
            ensureDir(out.getParent());
            long size = doBackup(out, pkgs);
            log("backup -> " + out + " size=" + size + " pkgs=" + pkgs);
            rotateBackups();
            return size;
        }
    }

    @Override
    public boolean restore(String path) {
        enforceManage();
        synchronized (mLock) {
            boolean ok = doRestore(path);
            log("restore <- " + path + " ok=" + ok);
            return ok;
        }
    }

    @Override
    public List<String> listProfiles() {
        synchronized (mLock) {
            try {
                ensureProfilesLoaded();
                List<String> names = new ArrayList<>();
                for (JSONObject p : mProfiles) {
                    names.add(p.optString("name"));
                }
                return names;
            } catch (Exception e) {
                return new ArrayList<>();
            }
        }
    }

    @Override
    public String getRealValue(String key) {
        synchronized (mLock) {
            if (mConfig.realSnapshot.containsKey(key)) {
                return mConfig.realSnapshot.get(key);
            }
            // 未快照则现读真实值（仅对 system property 有效）
            return SystemProperties.get(key, "");
        }
    }

    // ============ Shell 命令（adb shell cmd spoof ...） ============

    @Override
    public void onShellCommand(FileDescriptor in, FileDescriptor out, FileDescriptor err,
            String[] args, ShellCallback callback, ResultReceiver resultReceiver) {
        new SpoofShellCommand(this).exec(
                this, in, out, err, args, callback, resultReceiver);
    }

    // ============ 内部实现 ============

    private void enforceManage() {
        // 签名级权限：仅系统签名 App 与 shell(uid 2000) 可调用
        mContext.enforceCallingOrSelfPermission(android.Manifest.permission.MANAGE_SPOOF, TAG);
        // 允许 shell（cmd spoof 通过 shell 权限运行）
        if (android.os.Binder.getCallingUid() == android.os.Process.SHELL_UID
                || android.os.Binder.getCallingUid() == android.os.Process.ROOT_UID) {
            return;
        }
    }

    /** 把内存覆盖写入 framework 覆盖层 + persist 镜像 + native ro.* 更新 */
    private void applyOverridesLocked(boolean persist) {
        // 首次记录真实快照
        if (mConfig.realSnapshot.isEmpty() && !mConfig.overrides.isEmpty()) {
            snapshotReal();
        }
        // 1. 进程内覆盖层
        SpoofOverride.setAll(mConfig.overrides);
        SpoofOverride.markInitialized();
        // 2. persist.spoof.<key> 镜像（供其他进程的拦截点读取）
        for (Map.Entry<String, String> e : mConfig.overrides.entrySet()) {
            String mirrorKey = mirrorKey(e.getKey());
            SystemProperties.set(mirrorKey, e.getValue());
        }
        // 3. 尝试 native 更新真实 ro.* 属性（让 getprop 也返回改机值）
        for (Map.Entry<String, String> e : mConfig.overrides.entrySet()) {
            if (e.getKey().startsWith("ro.")) {
                try {
                    nativeUpdateProperty(e.getKey(), e.getValue());
                } catch (UnsatisfiedLinkError ignored) {
                    // 未加载 native 库，ro.* 仅在 buildinfo.sh 阶段生效
                }
            }
        }
        if (persist) {
            saveConfigLocked();
        }
    }

    private String mirrorKey(String realKey) {
        return "persist.spoof." + realKey.replace('.', '_');
    }

    /** 记录当前真实属性快照 */
    private void snapshotReal() {
        for (String k : SPOOFED_KEYS) {
            if (k.startsWith("ro.")) {
                mConfig.realSnapshot.put(k, SystemProperties.get(k, ""));
            }
        }
    }

    private void ensureProfilesLoaded() throws IOException, JSONException {
        if (mProfiles != null) return;
        mProfiles = new ArrayList<>();
        File f = new File(PROFILES_FILE);
        if (!f.exists()) {
            Log.w(TAG, "profiles.json not found at " + PROFILES_FILE);
            return;
        }
        String content = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        JSONObject root = new JSONObject(content);
        JSONArray arr = root.optJSONArray("profiles");
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            mProfiles.add(arr.getJSONObject(i));
        }
    }

    private JSONObject findProfile(String name) throws JSONException {
        for (JSONObject p : mProfiles) {
            if (name.equals(p.optString("name"))) return p;
        }
        return null;
    }

    /** 把一个 profile JSON 转为 overrides 映射 */
    private Map<String, String> profileToOverrides(JSONObject p) throws JSONException {
        Map<String, String> map = new HashMap<>();
        putIf(map, p, "model", "ro.product.model");
        putIf(map, p, "brand", "ro.product.brand");
        putIf(map, p, "manufacturer", "ro.product.manufacturer");
        putIf(map, p, "device", "ro.product.device");
        putIf(map, p, "name", "ro.product.name");
        putIf(map, p, "fingerprint", "ro.build.fingerprint");
        putIf(map, p, "display_id", "ro.build.display.id");
        putIf(map, p, "description", "ro.build.description");
        putIf(map, p, "build_id", "ro.build.id");
        putIf(map, p, "tags", "ro.build.tags");
        putIf(map, p, "type", "ro.build.type");
        putIf(map, p, "product", "ro.build.product");
        putIf(map, p, "hardware", "ro.hardware");
        putIf(map, p, "board", "ro.board.platform");
        putIf(map, p, "bootloader", "ro.bootloader");
        putIf(map, p, "cpu_abi", "ro.product.cpu.abi");
        putIf(map, p, "cpu_abilist", "ro.product.cpu.abilist");
        putIf(map, p, "lcd_density", "ro.sf.lcd_density");
        // 序列号：从模板生成随机但合法的
        String serialTpl = p.optString("serialno_template", "RF8N#######");
        map.put("ro.serialno", randomSerial(serialTpl));
        map.put("ro.boot.serialno", map.get("ro.serialno"));
        return map;
    }

    private void putIf(Map<String, String> map, JSONObject p, String jsonKey, String propKey)
            throws JSONException {
        if (p.has(jsonKey) && !p.isNull(jsonKey)) {
            map.put(propKey, p.getString(jsonKey));
        }
    }

    private String randomSerial(String template) {
        StringBuilder sb = new StringBuilder(template.length());
        for (char c : template.toCharArray()) {
            if (c == '#') {
                sb.append(Integer.toHexString(mRandom.nextInt(16)).toUpperCase());
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    // ============ 持久化 ============

    private SpoofConfig loadConfig() {
        SpoofConfig cfg = new SpoofConfig();
        File f = new File(CONFIG_FILE);
        if (!f.exists()) return cfg;
        try {
            String content = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            JSONObject root = new JSONObject(content);
            cfg.version = root.optInt("version", 1);
            cfg.profileName = root.optString("profileName", null);
            cfg.createdAt = root.optLong("createdAt", 0);
            cfg.appliedAt = root.optLong("appliedAt", 0);
            JSONObject ov = root.optJSONObject("overrides");
            if (ov != null) {
                for (String k : ov.keySet()) cfg.overrides.put(k, ov.getString(k));
            }
            JSONObject rs = root.optJSONObject("realSnapshot");
            if (rs != null) {
                for (String k : rs.keySet()) cfg.realSnapshot.put(k, rs.getString(k));
            }
        } catch (Exception e) {
            Log.e(TAG, "loadConfig failed", e);
        }
        return cfg;
    }

    private void saveConfigLocked() {
        try {
            JSONObject root = new JSONObject();
            root.put("version", mConfig.version);
            root.put("profileName", mConfig.profileName);
            root.put("createdAt", mConfig.createdAt);
            root.put("appliedAt", mConfig.appliedAt);
            root.put("overrides", new JSONObject(mConfig.overrides));
            root.put("realSnapshot", new JSONObject(mConfig.realSnapshot));
            try (OutputStreamWriter w = new OutputStreamWriter(
                    new FileOutputStream(CONFIG_FILE), StandardCharsets.UTF_8)) {
                w.write(root.toString(2));
            }
        } catch (Exception e) {
            Log.e(TAG, "saveConfig failed", e);
        }
    }

    private SpoofConfig cloneConfig(SpoofConfig src) {
        SpoofConfig c = new SpoofConfig();
        c.version = src.version;
        c.profileName = src.profileName;
        c.overrides.putAll(src.overrides);
        c.realSnapshot.putAll(src.realSnapshot);
        c.createdAt = src.createdAt;
        c.appliedAt = src.appliedAt;
        return c;
    }

    // ============ 备份/还原 ============

    private long doBackup(File out, List<String> pkgs) {
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(out))) {
            // 1. manifest
            JSONObject manifest = new JSONObject();
            manifest.put("version", 1);
            manifest.put("createdAt", System.currentTimeMillis());
            manifest.put("profileName", mConfig.profileName);
            JSONArray pkgArr = new JSONArray();
            if (pkgs != null) {
                for (String p : pkgs) pkgArr.put(p);
            }
            manifest.put("packages", pkgArr);
            writeZipEntry(zos, "manifest.json", manifest.toString(2));
            // 2. 改机配置
            JSONObject cfgJson = new JSONObject();
            cfgJson.put("version", mConfig.version);
            cfgJson.put("profileName", mConfig.profileName);
            cfgJson.put("overrides", new JSONObject(mConfig.overrides));
            cfgJson.put("realSnapshot", new JSONObject(mConfig.realSnapshot));
            writeZipEntry(zos, "config.json", cfgJson.toString(2));
            // 3. 各 App 数据（root tar）
            if (pkgs != null) {
                for (String pkg : pkgs) {
                    if (!isPackageInstalled(pkg)) {
                        log("backup skip not-installed: " + pkg);
                        continue;
                    }
                    File tmp = File.createTempFile("spoof_" + pkg, ".tar.gz");
                    tmp.deleteOnExit();
                    int rc = execRoot("tar -czpf " + tmp.getAbsolutePath()
                            + " -C /data/data " + pkg);
                    if (rc == 0 && tmp.exists() && tmp.length() > 0) {
                        addFileToZip(zos, pkg + ".tar.gz", tmp);
                    } else {
                        log("backup tar failed for " + pkg + " rc=" + rc);
                    }
                    tmp.delete();
                }
            }
            zos.finish();
            return out.length();
        } catch (Exception e) {
            Log.e(TAG, "doBackup failed", e);
            return -1;
        }
    }

    private boolean doRestore(String path) {
        File f = new File(path);
        if (!f.exists()) {
            Log.e(TAG, "restore file not found: " + path);
            return false;
        }
        try (ZipInputStream zis = new ZipInputStream(Files.newInputStream(f.toPath()))) {
            JSONObject cfgJson = null;
            Map<String, File> pkgTmp = new HashMap<>();
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                String name = entry.getName();
                if ("config.json".equals(name)) {
                    cfgJson = new JSONObject(readAll(zis));
                } else if (name.endsWith(".tar.gz")) {
                    String pkg = name.substring(0, name.length() - ".tar.gz".length());
                    File tmp = File.createTempFile("restore_" + pkg, ".tar.gz");
                    tmp.deleteOnExit();
                    try (FileOutputStream fos = new FileOutputStream(tmp)) {
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = zis.read(buf)) > 0) fos.write(buf, 0, n);
                    }
                    pkgTmp.put(pkg, tmp);
                }
                zis.closeEntry();
            }
            if (cfgJson == null) {
                Log.e(TAG, "restore: no config.json in archive");
                return false;
            }
            // 1. 还原改机配置
            mConfig.overrides.clear();
            JSONObject ov = cfgJson.optJSONObject("overrides");
            if (ov != null) {
                for (String k : ov.keySet()) mConfig.overrides.put(k, ov.getString(k));
            }
            mConfig.profileName = cfgJson.optString("profileName", null);
            applyOverridesLocked(true);
            // 2. 还原 App 数据
            for (Map.Entry<String, File> e : pkgTmp.entrySet()) {
                String pkg = e.getKey();
                if (!isPackageInstalled(pkg)) {
                    log("restore skip not-installed: " + pkg);
                    e.getValue().delete();
                    continue;
                }
                execRoot("am force-stop " + pkg);
                // 获取包的 uid 用于还原属主
                int uid = getPackageUid(pkg);
                execRoot("rm -rf /data/data/" + pkg);
                execRoot("tar -xzpf " + e.getValue().getAbsolutePath() + " -C /data/data");
                if (uid > 0) {
                    execRoot("chown -R " + uid + ":" + uid + " /data/data/" + pkg);
                }
                execRoot("restorecon -R /data/data/" + pkg);
                e.getValue().delete();
                log("restore pkg=" + pkg + " uid=" + uid);
            }
            return true;
        } catch (Exception e) {
            Log.e(TAG, "doRestore failed", e);
            return false;
        }
    }

    private void rotateBackups() {
        File dir = new File(BACKUP_DIR);
        File[] files = dir.listFiles((d, n) -> n.endsWith(".spoofpkg"));
        if (files == null || files.length <= MAX_BACKUPS) return;
        // 按修改时间升序，删除最旧的
        java.util.Arrays.sort(files, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        for (int i = 0; i < files.length - MAX_BACKUPS; i++) {
            files[i].delete();
        }
    }

    // ============ 工具方法 ============

    private boolean isPackageInstalled(String pkg) {
        try {
            mContext.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private int getPackageUid(String pkg) {
        try {
            ApplicationInfo ai = mContext.getPackageManager()
                    .getApplicationInfo(pkg, 0);
            return ai.uid;
        } catch (PackageManager.NameNotFoundException e) {
            return -1;
        }
    }

    private int execRoot(String cmd) {
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"sh", "-c", cmd});
            return p.waitFor();
        } catch (Exception e) {
            Log.e(TAG, "exec failed: " + cmd, e);
            return -1;
        }
    }

    private void ensureDir(String path) {
        File d = new File(path);
        if (!d.exists()) d.mkdirs();
    }

    private void writeZipEntry(ZipOutputStream zos, String name, String content) throws IOException {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(content.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }

    private void addFileToZip(ZipOutputStream zos, String name, File file) throws IOException {
        zos.putNextEntry(new ZipEntry(name));
        Files.copy(file.toPath(), zos);
        zos.closeEntry();
    }

    private String readAll(java.io.InputStream is) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) baos.write(buf, 0, n);
        return new String(baos.toByteArray(), StandardCharsets.UTF_8);
    }

    /** 落地日志：追加写入 /persist/spoof/spoof.log */
    private void log(String msg) {
        String line = android.text.format.DateFormat.format(
                "yyyy-MM-dd HH:mm:ss", System.currentTimeMillis()) + " " + msg + "\n";
        Log.i(TAG, msg);
        try (OutputStreamWriter w = new OutputStreamWriter(
                new FileOutputStream(LOG_FILE, true), StandardCharsets.UTF_8)) {
            w.write(line);
        } catch (IOException e) {
            Log.w(TAG, "log write failed", e);
        }
    }
}
