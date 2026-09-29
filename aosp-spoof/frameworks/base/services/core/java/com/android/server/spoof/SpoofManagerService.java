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
import android.app.ActivityManager;
import android.os.Bundle;
import java.io.FileDescriptor;
import java.util.Set;
import android.os.FileUtils;
import android.os.RemoteException;
import android.os.ResultReceiver;
import android.os.SELinux;
import android.os.ShellCallback;
import android.os.SystemProperties;
import android.spoof.ISpoofManager;
import android.spoof.SensorFrame;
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

    // 持久目录：真机 /persist/spoof（factory reset 不丢），模拟器无 /persist 时回退 /data/system/spoof
    private static final String SPOOF_DIR = resolveSpoofDir();

    private static String resolveSpoofDir() {
        try {
            File persist = new File("/persist");
            if (persist.isDirectory() && persist.canWrite()) {
                return "/persist/spoof";
            }
        } catch (Throwable ignored) {
        }
        return "/data/system/spoof";
    }
    private static final String CONFIG_FILE = SPOOF_DIR + "/spoof_config.json";
    private static final String PROFILES_FILE = "/system/etc/spoof/profiles.json";
    private static final String LOG_FILE = SPOOF_DIR + "/spoof.log";
    static final String BACKUP_DIR = SPOOF_DIR + "/backups";
    static final String TMP_DIR = SPOOF_DIR + "/tmp";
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

    /** 反检测固定镜像：App 域读取这些属性时返回安全值（不随 profile 变化） */
    private static final Map<String, String> FORCED_MIRRORS = new java.util.LinkedHashMap<>();
    static {
        FORCED_MIRRORS.put("ro.debuggable", "0");
        FORCED_MIRRORS.put("ro.secure", "1");
        FORCED_MIRRORS.put("ro.boot.verifiedbootstate", "green");
        FORCED_MIRRORS.put("ro.boot.flash.locked", "1");
        FORCED_MIRRORS.put("ro.boot.vbmeta.device_state", "locked");
        FORCED_MIRRORS.put("ro.boot.veritymode", "enforcing");
        FORCED_MIRRORS.put("ro.warranty_bit", "0");
    }

    /** 历史版本遗留的明文镜像属性（迁移时清除） */
    private static final String[] LEGACY_PLAIN_KEYS = {
            "persist.spoof.km_dump_keys", "persist.spoof.km_intercept_keys",
            "persist.spoof.km_attest_override", "persist.spoof.sensor_enabled",
            "persist.spoof.sensor_mode", "persist.spoof.integrity_override",
            "persist.spoof.integrity_net_intercept", "persist.spoof.integrity_native_intercept",
            "persist.spoof.anti_hook_enabled", "persist.spoof.gaid_enabled",
            "persist.spoof.gaid_id", "persist.spoof.gaid_pkg", "persist.spoof.gaid_lat",
    };

    private final Context mContext;
    private final Object mLock = new Object();
    private SpoofConfig mConfig;
    private volatile String mLastBackupPath;
    private List<JSONObject> mProfiles;   // 机型指纹库缓存
    private final Random mRandom = new Random();
    private SpoofHttpServer mHttpServer;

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
        ensureDir(IdentitySlot.SLOTS_DIR);
        mConfig = loadConfig();
        // 启动时立即应用一次，使开机即带改机值
        applyOverridesLocked(false);
        mHttpServer = new SpoofHttpServer(mContext, this);
        mHttpServer.start();
        // 初始化身份槽位管理器（同设备多身份秒切）
        IdentitySlot.getManager().setSlotManagerService(this);
        applySystemDefaults();
        log("SpoofManagerService started, overrides=" + mConfig.overrides.size());
    }

    /** 开机自动配置：跳过 SetupWizard + 三键导航 */
    private void applySystemDefaults() {
        try {
            android.provider.Settings.Global.putInt(
                    mContext.getContentResolver(),
                    android.provider.Settings.Global.DEVICE_PROVISIONED, 1);
            android.provider.Settings.Secure.putInt(
                    mContext.getContentResolver(),
                    "setup_wizard_has_run", 1);
            android.provider.Settings.Secure.putInt(
                    mContext.getContentResolver(),
                    "navigation_mode", 0);
            log("system defaults applied: provisioned=1, setup_wizard=1, nav_mode=0");
        } catch (Exception e) {
            log("applySystemDefaults failed: " + e.getMessage());
        }
    }

    /** 供 IdentitySlotManager 调用：以当前身份保存 App 数据到指定槽位 */
    boolean saveSlotData(String slotName, List<String> pkgs) {
        synchronized (mLock) {
            return IdentitySlot.getManager().saveSlotFromCurrent(slotName, pkgs);
        }
    }

    /** 切换身份槽位：应用对应 identity + 还原 App 数据 + force-stop（免重启） */
    @Override
    public boolean switchSlot(String slotName) {
        enforceManage();
        synchronized (mLock) {
            return IdentitySlot.getManager().switchSlot(slotName);
        }
    }

    @Override
    public List<String> listSlots() {
        return IdentitySlot.getManager().listSlots();
    }

    @Override
    public boolean saveSlot(String slotName, List<String> pkgs) {
        enforceManage();
        synchronized (mLock) {
            return IdentitySlot.getManager().saveSlotFromCurrent(slotName, pkgs);
        }
    }

    @Override
    public boolean deleteSlot(String slotName) {
        enforceManage();
        return IdentitySlot.getManager().deleteSlot(slotName);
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
            // 先清除当前所有镜像属性（按逻辑 key 计算哈希名）
            for (String k : mConfig.overrides.keySet()) {
                SpoofOverride.setMirror(k, "");
                if (!k.startsWith("persist.spoof.")) {
                    SpoofOverride.setMirror("persist.spoof." + k.replace('.', '_'), "");
                }
            }
            for (String k : FORCED_MIRRORS.keySet()) {
                SpoofOverride.setMirror(k, "");
            }
            mConfig.overrides.clear();
            mConfig.profileName = null;
            SpoofOverride.clearAll();
            applyOverridesLocked(false);
            // 删除持久化配置
            new File(CONFIG_FILE).delete();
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
            if (size < 0 && path != null && path.startsWith("/sdcard")) {
                File fallback = new File(BACKUP_DIR, out.getName());
        ensureDir(BACKUP_DIR);
        ensureDir(TMP_DIR);
                long fallbackSize = doBackup(fallback, pkgs);
                if (fallbackSize > 0) {
                    out = fallback;
                    size = fallbackSize;
                    log("backup fallback -> " + out);
                }
            }
            mLastBackupPath = size > 0 ? out.getAbsolutePath() : null;
            log("backup -> " + out + " size=" + size + " pkgs=" + pkgs);
            rotateBackups();
            return size;
        }
    }

    String lastBackupPath() {
        return mLastBackupPath;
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

    // ============ 传感器数据模拟 ============

    private final SensorSpoofer mSensorSpoofer = new SensorSpoofer();

    @Override
    public SensorFrame generateSensorFrame(int sensorType) {
        return mSensorSpoofer.generateFrame(sensorType);
    }

    @Override
    public void setSensorEnabled(boolean enabled) {
        enforceManage();
        SpoofOverride.setMirror("persist.spoof.sensor_enabled", enabled ? "1" : "0");
        mSensorSpoofer.setEnabled(enabled);
        log("sensor_enabled=" + enabled);
    }

    @Override
    public void setSensorActivityMode(int mode) {
        enforceManage();
        SensorSpoofer.ActivityMode[] modes = SensorSpoofer.ActivityMode.values();
        if (mode >= 0 && mode < modes.length) {
            mSensorSpoofer.setActivityMode(modes[mode]);
            log("sensor_activity_mode=" + modes[mode]);
        }
    }

    @Override
    public void injectSensorTouchImpulse() {
        mSensorSpoofer.injectTouchImpulse();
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
        mContext.enforceCallingOrSelfPermission("android.permission.MANAGE_SPOOF", TAG);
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
        // 2. 镜像属性（名 = persist.vdpm.<fnv64>，值 = XOR+Base64），供其他进程拦截点读取
        for (Map.Entry<String, String> e : mConfig.overrides.entrySet()) {
            try {
                SpoofOverride.setMirror(e.getKey(), e.getValue());
                // 兼容读取侧沿用 persist.spoof.<normalized> 逻辑名
                if (!e.getKey().startsWith("persist.spoof.")) {
                    SpoofOverride.setMirror("persist.spoof." + e.getKey().replace('.', '_'),
                            e.getValue());
                }
                // 清除历史版本遗留的明文镜像
                if (!e.getKey().startsWith("persist.spoof.")) {
                    SystemProperties.set("persist.spoof." + e.getKey().replace('.', '_'), "");
                }
            } catch (Throwable t) {
                Log.w(TAG, "skip mirror " + e.getKey() + ": " + t.getMessage());
            }
        }
        // 2.0 清除历史遗留的控制类明文属性
        for (String k : LEGACY_PLAIN_KEYS) {
            try {
                SystemProperties.set(k, "");
            } catch (Throwable ignored) {
            }
        }
        // 2.1 反检测固定镜像
        for (Map.Entry<String, String> e : FORCED_MIRRORS.entrySet()) {
            try {
                SpoofOverride.setMirror(e.getKey(), e.getValue());
            } catch (Throwable ignored) {
            }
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
            // 1. manifest v4（含 accounts + keystore + 纯 Java 数据区）
            JSONObject manifest = new JSONObject();
            manifest.put("version", 4);
            manifest.put("createdAt", System.currentTimeMillis());
            manifest.put("profileName", mConfig.profileName);
            JSONArray pkgArr = new JSONArray();
            if (pkgs != null) {
                for (String p : pkgs) pkgArr.put(p);
            }
            manifest.put("packages", pkgArr);
            manifest.put("backupScope", new JSONArray().put("ce").put("de").put("ext").put("keystore"));
            // 1.1 账号提取（v2 新增）：从各 App 数据库抽取登录 email
            JSONObject accounts = new JSONObject();
            if (pkgs != null && !pkgs.isEmpty()) {
                try {
                    Map<String, JSONObject> extracted = AccountExtractor.extractAll(pkgs);
                    if (extracted != null) {
                        for (Map.Entry<String, JSONObject> e : extracted.entrySet()) {
                            if (e.getValue() != null) accounts.put(e.getKey(), e.getValue());
                        }
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "AccountExtractor failed, skip accounts: " + t.getMessage());
                }
            }
            manifest.put("accounts", accounts);
            // 1.2 KeyStore 密钥 dump（v3 新增）：调 KeystoreDumper 打包到临时目录
            JSONObject keystoreManifest = new JSONObject();
            File ksTmpDir = null;
            if (pkgs != null && !pkgs.isEmpty()) {
                try {
                    ksTmpDir = Files.createTempDirectory(new File(TMP_DIR).toPath(), "spoof_ks_").toFile();
                    ksTmpDir.deleteOnExit();
                    JSONObject ksResult = KeystoreDumper.dumpAllPackages(
                            pkgs, mContext.getPackageManager(), ksTmpDir);
                    if (ksResult != null) {
                        keystoreManifest = ksResult;
                        // 把 ksTmpDir 下每个 <pkg>/ 子目录加入 zip
                        File[] pkgDirs = ksTmpDir.listFiles(File::isDirectory);
                        if (pkgDirs != null) {
                            for (File pkgDir : pkgDirs) {
                                File[] keyFiles = pkgDir.listFiles();
                                if (keyFiles == null) continue;
                                for (File kf : keyFiles) {
                                    addFileToZip(zos,
                                            "keystore/" + pkgDir.getName() + "/" + kf.getName(),
                                            kf);
                                }
                            }
                        }
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "KeystoreDumper failed, skip keystore: " + t.getMessage());
                }
            }
            manifest.put("keystore", keystoreManifest);
            writeZipEntry(zos, "manifest.json", manifest.toString(2));
            // 2. 改机配置（环境与物理设备解耦：仅备份 overrides，不含 realSnapshot）
            // realSnapshot 是当前物理设备的真实硬件参数，仅用于本设备 reset 恢复，
            // 不应跨设备传播——否则会污染目标设备的真实参数快照。
            // 环境内的身份信息全部由 param-server 生成，与物理设备无关。
            JSONObject cfgJson = new JSONObject();
            cfgJson.put("version", mConfig.version);
            cfgJson.put("profileName", mConfig.profileName);
            cfgJson.put("overrides", new JSONObject(mConfig.overrides));
            writeZipEntry(zos, "config.json", cfgJson.toString(2));
            // 3. 各 App 数据（CE + DE + ext 三区，经 perfhald 以 root 打包）
            if (pkgs != null) {
                for (String pkg : pkgs) {
                    if (!isPackageInstalled(pkg)) {
                        log("backup skip not-installed: " + pkg);
                        continue;
                    }
                    addPkgTarViaDaemon(zos, pkg + "_ce.tar.gz", "/data/user/0", pkg);
                    addPkgTarViaDaemon(zos, pkg + "_de.tar.gz", "/data/user_de/0", pkg);
                    addPkgTarViaDaemon(zos, pkg + "_ext.tar.gz",
                            "/data/media/0/Android/data", pkg);
                }
            }
            // 4. 清理 keystore 临时目录
            if (ksTmpDir != null) {
                try {
                    java.util.Optional.of(ksTmpDir).ifPresent(d -> {
                        File[] sub = d.listFiles();
                        if (sub != null) for (File s : sub) deleteTree(s);
                        d.delete();
                    });
                } catch (Throwable ignored) {}
            }
            zos.finish();
            return out.length();
        } catch (Exception e) {
            Log.e(TAG, "doBackup failed", e);
            return -1;
        }
    }

    /** 递归删除文件树（清理临时目录用；不跟随软链） */
    private void deleteTree(File f) {
        if (f == null) return;
        try {
            if (Files.isSymbolicLink(f.toPath())) {
                f.delete();
                return;
            }
        } catch (Throwable ignored) {
        }
        if (!f.exists()) {
            f.delete();
            return;
        }
        if (f.isDirectory()) {
            File[] sub = f.listFiles();
            if (sub != null) for (File s : sub) deleteTree(s);
        }
        f.delete();
    }

    /** 通过 perfhald（root）把某目录下的包打成 tar.gz 并加入 zip */
    private void addPkgTarViaDaemon(ZipOutputStream zos, String zipName, String parentDir,
            String pkg) {
        File tar = new File(TMP_DIR, zipName);
        String resp = callDaemon("TAR " + parentDir + " " + pkg + " " + tar.getAbsolutePath());
        if (resp == null || !resp.startsWith("OK")) {
            log("backup skip " + parentDir + "/" + pkg + ": " + resp);
            tar.delete();
            return;
        }
        try {
            addFileToZip(zos, zipName, tar);
        } catch (IOException e) {
            Log.w(TAG, "backup add tar failed: " + zipName, e);
        } finally {
            tar.delete();
        }
    }

    /** 通过 perfhald（root）把 tar.gz 解到目标目录并 chown 给目标 uid */
    private void restorePkgTarViaDaemon(File tar, String parentDir, String pkg, int uid) {
        if (tar == null || !tar.exists()) return;
        try {
            String resp = callDaemon("UNTAR " + tar.getAbsolutePath() + " " + parentDir
                    + " " + pkg + " " + uid);
            if (resp == null || !resp.startsWith("OK")) {
                Log.w(TAG, "restore daemon untar failed: " + pkg + " -> " + parentDir
                        + ": " + resp);
            }
        } finally {
            tar.delete();
        }
    }

    /** 与 perfhald 通信（抽象 unix socket，行协议） */
    private String callDaemon(String cmd) {
        try (android.net.LocalSocket socket = new android.net.LocalSocket()) {
            socket.connect(new android.net.LocalSocketAddress("perfhald"));
            java.io.OutputStream os = socket.getOutputStream();
            os.write((cmd + "\n").getBytes(StandardCharsets.UTF_8));
            os.flush();
            java.io.BufferedReader reader = new java.io.BufferedReader(
                    new java.io.InputStreamReader(socket.getInputStream(),
                            StandardCharsets.UTF_8));
            return reader.readLine();
        } catch (Throwable t) {
            Log.w(TAG, "daemon call failed: " + cmd, t);
            return null;
        }
    }

    /** 从 <pkg>_ce.tar.gz / <pkg>.tar.gz 还原 pkg 名 */
    private String stripTarSuffix(String zipName) {
        if (zipName.endsWith("_ce.tar.gz")) {
            return zipName.substring(0, zipName.length() - "_ce.tar.gz".length());
        }
        if (zipName.endsWith("_de.tar.gz")) {
            return zipName.substring(0, zipName.length() - "_de.tar.gz".length());
        }
        if (zipName.endsWith("_ext.tar.gz")) {
            return zipName.substring(0, zipName.length() - "_ext.tar.gz".length());
        }
        return zipName.substring(0, zipName.length() - ".tar.gz".length());
    }

    private static void copyStream(java.io.InputStream in, java.io.OutputStream out)
            throws IOException {
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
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
            JSONObject manifestJson = null;
            // 区分 CE/DE/ext 三区 + v1 兼容（无后缀的 <pkg>.tar.gz 视为 CE）
            Map<String, File> ceTmp = new HashMap<>();
            Map<String, File> deTmp = new HashMap<>();
            Map<String, File> extTmp = new HashMap<>();
            // v3: keystore/<pkg>/<file> 收集
            Map<String, List<File>> ksTmp = new HashMap<>();
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                String name = entry.getName();
                if ("config.json".equals(name)) {
                    cfgJson = new JSONObject(readAll(zis));
                } else if ("manifest.json".equals(name)) {
                    manifestJson = new JSONObject(readAll(zis));
                } else if (name.startsWith("keystore/")) {
                    // v3 keystore 镜像：keystore/<pkg>/<file>
                    String[] parts = name.split("/");
                    if (parts.length != 3) continue;
                    String pkg = parts[1];
                    File tmp = File.createTempFile("restore_ks_" + pkg + "_", "", new File(TMP_DIR));
                    tmp.deleteOnExit();
                    try (FileOutputStream fos = new FileOutputStream(tmp)) {
                        copyStream(zis, fos);
                    }
                    ksTmp.computeIfAbsent(pkg, k -> new ArrayList<>()).add(tmp);
                } else if (name.endsWith(".tar.gz")) {
                    String pkg = stripTarSuffix(name);
                    File tmp = File.createTempFile("restore_" + pkg, ".tar.gz", new File(TMP_DIR));
                    tmp.deleteOnExit();
                    try (FileOutputStream fos = new FileOutputStream(tmp)) {
                        copyStream(zis, fos);
                    }
                    if (name.endsWith("_ce.tar.gz")) {
                        ceTmp.put(pkg, tmp);
                    } else if (name.endsWith("_de.tar.gz")) {
                        deTmp.put(pkg, tmp);
                    } else if (name.endsWith("_ext.tar.gz")) {
                        extTmp.put(pkg, tmp);
                    } else {
                        // v1 格式：<pkg>.tar.gz 视为 CE
                        ceTmp.put(pkg, tmp);
                    }
                }
                zis.closeEntry();
            }
            if (cfgJson == null) {
                Log.e(TAG, "restore: no config.json in archive");
                return false;
            }
            // 1. 还原改机配置（native hook 立即生效，无需重启）
            // 仅还原 overrides（环境身份信息），不还原 realSnapshot。
            // realSnapshot 是物理设备的真实参数，每个设备各保留自己的，
            // 不跨设备传播——保证环境与物理设备解耦。
            mConfig.overrides.clear();
            JSONObject ov = cfgJson.optJSONObject("overrides");
            if (ov != null) {
                for (String k : ov.keySet()) mConfig.overrides.put(k, ov.getString(k));
            }
            mConfig.profileName = cfgJson.optString("profileName", null);
            // 防御性跳过 realSnapshot：即使旧版备份包里有也不还原
            applyOverridesLocked(true);
            // 2. 还原 App 数据（CE + DE + ext 三区，经 perfhald 以 root 解包）
            Set<String> pkgs = new java.util.HashSet<>();
            pkgs.addAll(ceTmp.keySet());
            pkgs.addAll(deTmp.keySet());
            pkgs.addAll(extTmp.keySet());
            pkgs.addAll(ksTmp.keySet());
            for (String pkg : pkgs) {
                if (!isPackageInstalled(pkg)) {
                    log("restore skip not-installed: " + pkg);
                    deleteTmp(ceTmp.remove(pkg), deTmp.remove(pkg), extTmp.remove(pkg));
                    List<File> ksFiles = ksTmp.remove(pkg);
                    if (ksFiles != null) {
                        for (File kf : ksFiles) kf.delete();
                    }
                    continue;
                }
                forceStopPkg(pkg);
                clearAppData(pkg);
                int uid = getPackageUid(pkg);
                restorePkgTarViaDaemon(ceTmp.remove(pkg), "/data/user/0", pkg, uid);
                restorePkgTarViaDaemon(deTmp.remove(pkg), "/data/user_de/0", pkg, uid);
                restorePkgTarViaDaemon(extTmp.remove(pkg),
                        "/data/media/0/Android/data", pkg, uid);
                // v3: KeyStore 镜像还原到 SPOOF_DIR/keystore/<uid>/
                // 按 pkg 名备份 → 按目标设备 uid 还原，避免跨设备 uid 漂移
                restoreKeystoreMirror(ksTmp.remove(pkg), uid, pkg);
                log("restore pkg=" + pkg + " uid=" + uid);
            }
            // 3. 还原后自动填充账号（v2 新增，加速重登）
            triggerAutoLogin(manifestJson);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "doRestore failed", e);
            return false;
        }
    }

    /** 把 zip 内 keystore/<pkg>/<files> 还原到 SPOOF_DIR/keystore/<targetUid>/ */
    private void restoreKeystoreMirror(List<File> files, int targetUid, String pkg) {
        if (files == null || files.isEmpty() || targetUid <= 0) return;
        String destDir = SPOOF_DIR + "/keystore/" + targetUid;
        ensureDir(destDir);
        for (File tmp : files) {
            File dest = new File(destDir, tmp.getName());
            try (java.io.FileInputStream in = new java.io.FileInputStream(tmp);
                    FileOutputStream fos = new FileOutputStream(dest)) {
                copyStream(in, fos);
            } catch (IOException e) {
                Log.w(TAG, "restore keystore file failed: " + tmp.getName(), e);
                tmp.delete();
                continue;
            }
            FileUtils.setPermissions(dest, 0600, 1000, 1000);
            try {
                SELinux.restorecon(dest);
            } catch (Throwable ignored) {
            }
            tmp.delete();
        }
        log("restore keystore pkg=" + pkg + " uid=" + targetUid + " count=" + files.size());
    }

    private void forceStopPkg(String pkg) {
        try {
            ActivityManager am = mContext.getSystemService(ActivityManager.class);
            if (am != null) am.forceStopPackage(pkg);
        } catch (Throwable t) {
            Log.w(TAG, "force-stop failed: " + pkg, t);
        }
    }

    /** 让 installd 清空并重建 App 数据目录（保证 SELinux 标签正确），同步等待完成 */
    private void clearAppData(String pkg) {
        final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
        android.content.pm.IPackageDataObserver observer =
                new android.content.pm.IPackageDataObserver.Stub() {
                    @Override
                    public void onRemoveCompleted(String packageName, boolean succeeded) {
                        latch.countDown();
                    }
                };
        try {
            android.content.pm.IPackageManager pm = android.app.AppGlobals.getPackageManager();
            if (pm != null) {
                pm.clearApplicationUserData(pkg, observer, mContext.getUserId());
                latch.await(15, java.util.concurrent.TimeUnit.SECONDS);
            }
        } catch (Throwable t) {
            Log.w(TAG, "clear app data failed: " + pkg, t);
        }
    }

    private void deleteTmp(File... files) {
        if (files == null) return;
        for (File f : files) {
            if (f != null) f.delete();
        }
    }

    /** v2 备份还原后，根据 manifest.accounts 自动填充 email 加速重登。 */
    private void triggerAutoLogin(JSONObject manifest) {
        if (manifest == null) return;
        JSONObject accounts = manifest.optJSONObject("accounts");
        if (accounts == null || accounts.length() == 0) return;
        for (String pkg : accounts.keySet()) {
            JSONObject acct = accounts.optJSONObject(pkg);
            if (acct == null) continue;
            String email = acct.optString("email", null);
            if (email == null || email.isEmpty()) continue;
            if (!isPackageInstalled(pkg)) continue;
            // 异步触发，避免阻塞还原主流程
            try {
                boolean ok = AutoLoginHelper.autoFillAfterRestore(pkg, email);
                log("autoLogin pkg=" + pkg + " ok=" + ok);
            } catch (Throwable t) {
                Log.w(TAG, "autoLogin failed: " + pkg + " " + t.getMessage());
            }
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

    /** 落地日志：追加写入 /persist/spoof/spoof.log（package-private，供 IdentitySlot 调用） */
    void log(String msg) {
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
