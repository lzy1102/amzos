package com.collector.app;

import android.app.ActivityManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import androidx.annotation.NonNull;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import android.hardware.Sensor;
import android.hardware.SensorManager;

/**
 * 设备信息采集器：将真机读取到的属性整理成 param-server 期望的 Profile JSON。
 *
 * <p>输出结构对应 param-server/internal/model/profile.go 的 Profile。</p>
 *
 * 字段优先级：Build 常量 &gt; SystemProperties.get &gt; getprop 命令。
 * 敏感字段（IMEI、MAC）失败时返回空串并打印日志，不抛异常。
 */
public class DeviceCollector {

    private static final String TAG = "DeviceCollector";

    /** getprop 缓存，避免多次执行命令 */
    private static Map<String, String> sPropCache;

    private final Context ctx;
    private final LogSink log;

    public DeviceCollector(@NonNull Context ctx, @NonNull LogSink log) {
        this.ctx = ctx.getApplicationContext();
        this.log = log;
    }

    /** 同步采集所有信息并返回 Profile JSON */
    public JSONObject collect() {
        sPropCache = null; // 重置缓存
        JSONObject profile = new JSONObject();
        try {
            // 1. 顶层
            String brand = safe(Build.BRAND);
            String model = safe(Build.MODEL);
            String profileId = brand.toLowerCase(Locale.ROOT) + "_" + model.replace(' ', '_') + "_real";
            put(profile, "profileId", profileId);
            put(profile, "displayName", buildDisplayName(brand, model));
            put(profile, "source", "real_device_uploaded");

            // 2. build 块
            JSONObject build = new JSONObject();
            put(build, "model", model);
            put(build, "brand", brand);
            put(build, "manufacturer", safe(Build.MANUFACTURER));
            put(build, "device", safe(Build.DEVICE));
            put(build, "name", safe(Build.PRODUCT));
            put(build, "board", safe(Build.BOARD));
            put(profile, "build", build);

            // 3. hardware 块
            JSONObject hw = new JSONObject();
            put(hw, "boot_hardware", getProp("ro.boot.hardware"));
            put(hw, "hardware", safe(Build.HARDWARE));
            put(hw, "bootloader", safe(Build.BOOTLOADER));
            put(hw, "bootloader_build", getProp("ro.build.bootloader"));
            if (TextUtils.isEmpty(hw.optString("bootloader_build"))) {
                put(hw, "bootloader_build", safe(Build.BOOTLOADER));
            }
            put(profile, "hardware", hw);

            // 4. cpu 块
            JSONObject cpu = new JSONObject();
            put(cpu, "abi", safe(firstOrNull(Build.SUPPORTED_ABIS)));
            put(cpu, "abilist", TextUtils.join(",", Build.SUPPORTED_ABIS));
            put(cpu, "abilist32", TextUtils.join(",", Build.SUPPORTED_32_BIT_ABIS));
            put(cpu, "abilist64", TextUtils.join(",", Build.SUPPORTED_64_BIT_ABIS));
            put(cpu, "arm64_features", getProp("ro.arm64.features"));
            put(cpu, "arm64_variant", getProp("ro.arm64.variant"));
            put(cpu, "arm_features", getProp("ro.dalvik.vm.isa.arm.features"));
            put(cpu, "arm_variant", getProp("ro.dalvik.vm.isa.arm.variant"));
            put(profile, "cpu", cpu);

            // 5. build_info 块
            JSONObject bi = new JSONObject();
            put(bi, "fingerprint", safe(Build.FINGERPRINT));
            put(bi, "display_id", safe(Build.DISPLAY));
            put(bi, "description", getProp("ro.build.description"));
            put(bi, "id", safe(Build.ID));
            put(bi, "tags", safe(Build.TAGS));
            put(bi, "type", safe(Build.TYPE));
            put(bi, "product", safe(Build.PRODUCT));
            put(bi, "user", safe(Build.USER));
            put(bi, "host", safe(Build.HOST));
            // Build.TIME 单位为毫秒，param-server 期望秒
            put(bi, "date_utc", Build.TIME / 1000L);
            put(bi, "version_codename", safe(Build.VERSION.CODENAME));
            put(bi, "version_incremental", safe(Build.VERSION.INCREMENTAL));
            put(bi, "version_release", safe(Build.VERSION.RELEASE));
            put(bi, "version_sdk", Build.VERSION.SDK_INT);
            put(profile, "build_info", bi);

            // 6. screen 块
            JSONObject screen = new JSONObject();
            DisplayMetrics dm = new DisplayMetrics();
            WindowManager wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
            if (wm != null) {
                wm.getDefaultDisplay().getRealMetrics(dm);
            } else {
                dm.setTo(ctx.getResources().getDisplayMetrics());
            }
            put(screen, "lcd_density", dm.densityDpi);
            int layoutSize = (ctx.getResources().getConfiguration().screenLayout
                    & Configuration.SCREENLAYOUT_SIZE_MASK);
            put(screen, "layout_size", layoutSize);
            put(profile, "screen", screen);

            // 7. hardware_features 块
            JSONObject features = new JSONObject();
            put(features, "battery", collectBattery());
            put(features, "memory", collectMemory());
            put(features, "data_block", collectStorage());
            put(features, "sensors", collectSensors());
            put(profile, "hardware_features", features);

            // 8. wifi_oui + tac_codes
            String wifiMac = readWifiMac();
            if (wifiMac != null && wifiMac.length() >= 8) {
                String oui = wifiMac.substring(0, 8).toUpperCase(Locale.ROOT);
                put(profile, "wifi_oui", oui);
            } else {
                put(profile, "wifi_oui", "");
            }
            // 采集 App 通常不写 TAC，交给服务端兜底
            put(profile, "tac_codes", new JSONArray());

            log.i(TAG, "采集完成: " + profileId);
        } catch (Exception e) {
            log.e(TAG, "采集异常: " + e.getMessage(), e);
        }
        return profile;
    }

    /** 返回当前真机 WiFi MAC（可能因 Android 版本限制返回 02:00:00:...） */
    public String readWifiMac() {
        try {
            WifiManager wm = (WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                WifiInfo info = wm.getConnectionInfo();
                if (info != null) {
                    String mac = info.getMacAddress();
                    if (!TextUtils.isEmpty(mac) && !"02:00:00:00:00:00".equals(mac)) {
                        return mac;
                    }
                }
            }
        } catch (Exception e) {
            log.w(TAG, "读取 WiFi MAC 失败: " + e.getMessage());
        }
        return null;
    }

    /** 返回当前真机蓝牙 MAC */
    public String readBluetoothMac() {
        try {
            BluetoothManager bm = (BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE);
            if (bm != null) {
                BluetoothAdapter adapter = bm.getAdapter();
                if (adapter != null) {
                    String mac = adapter.getAddress();
                    if (!TextUtils.isEmpty(mac) && !"02:00:00:00:00:00".equals(mac)) {
                        return mac;
                    }
                }
            }
        } catch (Exception e) {
            log.w(TAG, "读取蓝牙 MAC 失败: " + e.getMessage());
        }
        return null;
    }

    // ---------------- 私有采集方法 ----------------

    private JSONObject collectBattery() {
        JSONObject bat = new JSONObject();
        try {
            IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
            Intent battery = ctx.registerReceiver(null, filter);
            if (battery != null) {
                String tech = battery.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY);
                if (tech == null) tech = "Li-ion";
                put(bat, "technology", tech);

                // 设计容量（μAh → mAh）
                BatteryManager bm = (BatteryManager) ctx.getSystemService(Context.BATTERY_SERVICE);
                long chargeCounter = bm != null ? bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER) : Long.MIN_VALUE;
                if (chargeCounter > 0) {
                    put(bat, "capacity_mah", chargeCounter / 1000);
                } else {
                    // 兜底：从 /sys/class/power_supply/battery/charge_full
                    int fallback = readChargeFullMah();
                    put(bat, "capacity_mah", fallback > 0 ? fallback : 0);
                }

                int voltageMv = battery.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1);
                if (voltageMv > 0) {
                    put(bat, "typical_voltage", voltageMv); // 单位 mV
                }
                put(bat, "capacity_source", "real_device_uploaded");
            }
        } catch (Exception e) {
            log.w(TAG, "电池采集异常: " + e.getMessage());
        }
        return bat;
    }

    private JSONObject collectMemory() {
        JSONObject mem = new JSONObject();
        try {
            ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
                am.getMemoryInfo(info);
                put(mem, "total_bytes", info.totalMem);
                put(mem, "total_gb", round2(info.totalMem / 1024.0 / 1024.0 / 1024.0));
            }
        } catch (Exception e) {
            log.w(TAG, "内存采集异常: " + e.getMessage());
        }
        return mem;
    }

    private JSONObject collectStorage() {
        JSONObject blk = new JSONObject();
        try {
            StatFs stat = new StatFs(Environment.getDataDirectory().getAbsolutePath());
            long total = stat.getTotalBytes();
            put(blk, "total_bytes", total);
            put(blk, "total_gb", round2(total / 1024.0 / 1024.0 / 1024.0));
        } catch (Exception e) {
            log.w(TAG, "存储采集异常: " + e.getMessage());
        }
        return blk;
    }

    private JSONArray collectSensors() {
        JSONArray arr = new JSONArray();
        try {
            SensorManager sm = (SensorManager) ctx.getSystemService(Context.SENSOR_SERVICE);
            if (sm == null) return arr;
            List<Sensor> list = sm.getSensorList(Sensor.TYPE_ALL);
            for (Sensor s : list) {
                JSONObject o = new JSONObject();
                put(o, "name", s.getName());
                put(o, "type", s.getType());
                put(o, "vendor", s.getVendor());
                arr.put(o);
            }
            log.i(TAG, "传感器数量: " + list.size());
        } catch (Exception e) {
            log.w(TAG, "传感器采集异常: " + e.getMessage());
        }
        return arr;
    }

    // ---------------- 辅助 ----------------

    private String buildDisplayName(String brand, String model) {
        if (TextUtils.isEmpty(brand) && TextUtils.isEmpty(model)) return "Unknown Device";
        return TextUtils.isEmpty(brand)
                ? model
                : (TextUtils.isEmpty(model) ? brand : capitalize(brand) + " " + model);
    }

    private String capitalize(String s) {
        if (s == null || s.isEmpty()) return s;
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private String firstOrNull(String[] arr) {
        return arr != null && arr.length > 0 ? arr[0] : "";
    }

    private String safe(String s) {
        return s == null ? "" : s;
    }

    private double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    /** 反射调用 SystemProperties.get，避免硬依赖隐藏 API */
    private String getProp(String key) {
        if (sPropCache == null) sPropCache = new HashMap<>();
        if (sPropCache.containsKey(key)) return sPropCache.get(key);

        String value = "";
        try {
            Class<?> cls = Class.forName("android.os.SystemProperties");
            java.lang.reflect.Method m = cls.getMethod("get", String.class);
            value = (String) m.invoke(null, key);
            if (value == null) value = "";
        } catch (Exception ignored) {
            // 兜底：执行 getprop
            value = execGetProp(key);
        }
        sPropCache.put(key, value);
        return value;
    }

    /** 通过 getprop 命令读取属性（兜底方案） */
    private String execGetProp(String key) {
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"getprop", key});
            BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String line = br.readLine();
            p.waitFor();
            return line == null ? "" : line.trim();
        } catch (Exception e) {
            return "";
        }
    }

    /** 读取 /sys/class/power_supply/battery/charge_full（单位 μAh） */
    private int readChargeFullMah() {
        File f = new File("/sys/class/power_supply/battery/charge_full");
        if (!f.exists()) f = new File("/sys/class/power_supply/bms/charge_full");
        if (!f.exists()) return 0;
        try (BufferedReader br = new BufferedReader(new InputStreamReader(new java.io.FileInputStream(f)))) {
            String line = br.readLine();
            if (line != null) {
                long v = Long.parseLong(line.trim());
                return (int) (v / 1000); // μAh → mAh
            }
        } catch (Exception ignored) {}
        return 0;
    }

    private void put(JSONObject o, String k, Object v) {
        try { o.put(k, v); } catch (Exception ignored) {}
    }

    /** 日志输出接口 */
    public interface LogSink {
        void i(String tag, String msg);
        void w(String tag, String msg);
        void e(String tag, String msg, Throwable t);
    }
}
