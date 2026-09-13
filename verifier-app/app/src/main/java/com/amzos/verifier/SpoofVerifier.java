package com.amzos.verifier;

import android.content.ContentResolver;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.provider.Settings;
import android.telephony.TelephonyManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.FileReader;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

public final class SpoofVerifier {

    public static final String TAG = "SpoofVerifier";

    public interface Reader {
        String read() throws Throwable;
    }

    public static final class Row {
        public final String key;
        public final String label;
        public final String value;

        Row(String key, String label, String value) {
            this.key = key;
            this.label = label;
            this.value = value;
        }
    }

    public static final class Section {
        public final String title;
        public final List<Row> rows = new ArrayList<>();

        Section(String title) {
            this.title = title;
        }

        Section add(String key, String label, String value) {
            rows.add(new Row(key, label, value));
            return this;
        }
    }

    private SpoofVerifier() {
    }

    public static List<Section> collect(Context context) {
        List<Section> list = new ArrayList<>();
        list.add(serviceSection());
        list.add(buildSection());
        list.add(systemSection(context));
        list.add(telephonySection(context));
        list.add(wifiSection(context));
        list.add(bluetoothSection(context));
        list.add(sensorSection(context));
        list.add(networkSection(context));
        list.add(locationSection(context));
        list.add(batterySection(context));
        return list;
    }

    public static JSONObject toJson(List<Section> sections) {
        JSONObject root = new JSONObject();
        try {
            root.put("package", "com.amzos.verifier");
            root.put("collected_at", System.currentTimeMillis());
            JSONArray arr = new JSONArray();
            for (Section section : sections) {
                JSONObject sec = new JSONObject();
                sec.put("section", section.title);
                JSONObject values = new JSONObject();
                for (Row row : section.rows) {
                    values.put(row.key, row.value);
                }
                sec.put("values", values);
                arr.put(sec);
            }
            root.put("sections", arr);
        } catch (Throwable ignored) {
        }
        return root;
    }

    private static Section serviceSection() {
        Section s = new Section("改机服务");
        s.add("service.spoof", "spoof 服务", safe(() -> {
            Class<?> sm = Class.forName("android.os.ServiceManager");
            Object binder = sm.getMethod("getService", String.class).invoke(null, "spoof");
            return binder == null ? "未注册" : "已注册";
        }));
        return s;
    }

    private static Section buildSection() {
        Section s = new Section("Build 属性");
        s.add("ro.build.model", "Build.MODEL", String.valueOf(Build.MODEL));
        s.add("ro.build.brand", "Build.BRAND", String.valueOf(Build.BRAND));
        s.add("ro.build.device", "Build.DEVICE", String.valueOf(Build.DEVICE));
        s.add("ro.build.product", "Build.PRODUCT", String.valueOf(Build.PRODUCT));
        s.add("ro.build.manufacturer", "Build.MANUFACTURER", String.valueOf(Build.MANUFACTURER));
        s.add("ro.build.hardware", "Build.HARDWARE", String.valueOf(Build.HARDWARE));
        s.add("ro.build.board", "Build.BOARD", String.valueOf(Build.BOARD));
        s.add("ro.build.fingerprint", "Build.FINGERPRINT", String.valueOf(Build.FINGERPRINT));
        s.add("ro.build.id", "Build.ID", String.valueOf(Build.ID));
        s.add("ro.build.display", "Build.DISPLAY", String.valueOf(Build.DISPLAY));
        s.add("ro.build.tags", "Build.TAGS", String.valueOf(Build.TAGS));
        s.add("ro.build.type", "Build.TYPE", String.valueOf(Build.TYPE));
        s.add("ro.build.user", "Build.USER", String.valueOf(Build.USER));
        s.add("ro.build.host", "Build.HOST", String.valueOf(Build.HOST));
        s.add("ro.bootloader", "Build.BOOTLOADER", String.valueOf(Build.BOOTLOADER));
        s.add("ro.build.radio", "Build.RADIO", String.valueOf(Build.RADIO));
        s.add("ro.build.version.release", "Build.VERSION.RELEASE", String.valueOf(Build.VERSION.RELEASE));
        s.add("ro.build.version.sdk", "Build.VERSION.SDK_INT", String.valueOf(Build.VERSION.SDK_INT));
        s.add("ro.build.version.incremental", "Build.VERSION.INCREMENTAL", String.valueOf(Build.VERSION.INCREMENTAL));
        s.add("ro.build.version.codename", "Build.VERSION.CODENAME", String.valueOf(Build.VERSION.CODENAME));
        s.add("ro.build.version.base_os", "Build.VERSION.BASE_OS", String.valueOf(Build.VERSION.BASE_OS));
        s.add("ro.build.time", "Build.TIME", String.valueOf(Build.TIME));
        s.add("ro.product.cpu.abi", "Build.CPU_ABI", String.valueOf(Build.CPU_ABI));
        s.add("ro.product.cpu.abilist", "Build.SUPPORTED_ABIS", join(Build.SUPPORTED_ABIS));
        s.add("ro.serialno", "Build.SERIAL", safe(() -> Build.getSerial()));
        return s;
    }

    private static Section systemSection(Context context) {
        Section s = new Section("系统标识");
        ContentResolver cr = context.getContentResolver();
        s.add("android_id", "Android ID", safe(() -> Settings.Secure.getString(cr, Settings.Secure.ANDROID_ID)));
        s.add("boot_id", "Boot ID", safe(() -> readFile("/proc/sys/kernel/random/boot_id")));
        s.add("kernel.version", "内核版本", safe(() -> System.getProperty("os.version")));
        s.add("timezone", "时区", safe(() -> TimeZone.getDefault().getID()));
        s.add("language", "语言", safe(() -> Locale.getDefault().getLanguage()));
        s.add("locale", "Locale", safe(() -> Locale.getDefault().toString()));
        s.add("locale_country", "Locale 国家", safe(() -> context.getResources().getConfiguration().getLocales().get(0).getCountry()));
        s.add("http.agent", "User-Agent", safe(() -> System.getProperty("http.agent")));
        s.add("device.name", "设备名", safe(() -> Settings.Global.getString(cr, Settings.Global.DEVICE_NAME)));
        return s;
    }

    private static Section telephonySection(Context context) {
        Section s = new Section("电话 / SIM");
        TelephonyManager tm = (TelephonyManager) context.getSystemService(Context.TELEPHONY_SERVICE);
        if (tm == null) {
            s.add("simstate", "SIM State", "TelephonyManager 不可用");
            return s;
        }
        s.add("imei", "IMEI1", safe(() -> tm.getImei(0)));
        s.add("imei2", "IMEI2", safe(() -> tm.getImei(1)));
        s.add("meid", "MEID", safe(tm::getMeid));
        s.add("subscriberid", "SubscriberId (IMSI)", safe(tm::getSubscriberId));
        s.add("simserialnumber", "Sim Serial (ICCID)", safe(tm::getSimSerialNumber));
        s.add("line1", "Line1 Number", safe(tm::getLine1Number));
        s.add("simoperator", "Sim Operator", safe(tm::getSimOperator));
        s.add("simoperatorname", "Sim Operator Name", safe(tm::getSimOperatorName));
        s.add("simcountryiso", "Sim Country Iso", safe(tm::getSimCountryIso));
        s.add("networkoperator", "Network Operator", safe(tm::getNetworkOperator));
        s.add("networkoperatorname", "Network Operator Name", safe(tm::getNetworkOperatorName));
        s.add("networkcountryiso", "Network Country Iso", safe(tm::getNetworkCountryIso));
        s.add("networktype", "Network Type", safe(() -> networkTypeName(tm.getNetworkType()) + " (" + tm.getNetworkType() + ")"));
        s.add("datanetworktype", "Data Network Type", safe(() -> networkTypeName(tm.getDataNetworkType())));
        s.add("voicenetworktype", "Voice Network Type", safe(() -> networkTypeName(tm.getVoiceNetworkType())));
        s.add("networkclass", "Network Class", safe(() -> String.valueOf(networkClass(tm.getNetworkType()))));
        s.add("phonetype", "Phone Type", safe(() -> phoneTypeName(tm.getPhoneType())));
        s.add("roaming", "Roaming", safe(() -> String.valueOf(tm.isNetworkRoaming())));
        s.add("simstate", "SIM State", safe(() -> simStateName(tm.getSimState())));
        s.add("phonecount", "SIM 卡数量", safe(() -> String.valueOf(tm.getPhoneCount())));
        s.add("cell", "Cell (LAC/CID)", safe(() -> {
            android.telephony.CellLocation cl = tm.getCellLocation();
            if (cl instanceof android.telephony.gsm.GsmCellLocation) {
                android.telephony.gsm.GsmCellLocation gsm = (android.telephony.gsm.GsmCellLocation) cl;
                return gsm.getLac() + "/" + gsm.getCid();
            }
            return cl == null ? "" : cl.toString();
        }));
        return s;
    }

    private static Section locationSection(Context context) {
        Section s = new Section("定位");
        android.location.LocationManager lm =
                (android.location.LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) {
            s.add("location.gps", "GPS 位置", "LocationManager 不可用");
            return s;
        }
        s.add("location.gps", "GPS 位置", safe(() -> formatLocation(lm.getLastKnownLocation(android.location.LocationManager.GPS_PROVIDER))));
        s.add("location.network", "Network 位置", safe(() -> formatLocation(lm.getLastKnownLocation(android.location.LocationManager.NETWORK_PROVIDER))));
        return s;
    }

    private static String formatLocation(android.location.Location location) {
        if (location == null) {
            return "（无）";
        }
        return location.getLatitude() + ", " + location.getLongitude()
                + "  acc=" + location.getAccuracy() + "m mock=" + location.isFromMockProvider();
    }

    private static Section batterySection(Context context) {
        Section s = new Section("电池");
        android.os.BatteryManager bm =
                (android.os.BatteryManager) context.getSystemService(Context.BATTERY_SERVICE);
        if (bm != null) {
            s.add("battery.capacity", "Capacity (%)",
                    safe(() -> String.valueOf(bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY))));
            s.add("battery.charge_counter", "Charge Counter (uAh)",
                    safe(() -> String.valueOf(bm.getLongProperty(android.os.BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER))));
        } else {
            s.add("battery.capacity", "Capacity (%)", "BatteryManager 不可用");
        }
        android.content.Intent battery = context.registerReceiver(null,
                new android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED));
        if (battery != null) {
            s.add("battery.technology", "Technology", safe(() -> battery.getStringExtra(android.os.BatteryManager.EXTRA_TECHNOLOGY)));
            s.add("battery.level", "Level", safe(() -> battery.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) + "%"));
            s.add("battery.voltage", "Voltage (mV)", safe(() -> String.valueOf(battery.getIntExtra(android.os.BatteryManager.EXTRA_VOLTAGE, -1))));
            s.add("battery.temperature", "Temperature (0.1C)", safe(() -> String.valueOf(battery.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, -1))));
        }
        return s;
    }

    private static Section wifiSection(Context context) {
        Section s = new Section("WiFi");
        WifiManager wm = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        WifiInfo info = null;
        if (wm != null) {
            try {
                info = wm.getConnectionInfo();
            } catch (Throwable ignored) {
            }
        }
        final WifiInfo wi = info;
        s.add("wifi_enabled", "WiFi 开关", wm == null ? "" : String.valueOf(wm.isWifiEnabled()));
        s.add("wifi_ssid", "SSID", safe(() -> wi == null ? "" : wi.getSSID()));
        s.add("wifi_bssid", "BSSID", safe(() -> wi == null ? "" : wi.getBSSID()));
        s.add("wifi_mac", "WifiInfo MAC", safe(() -> wi == null ? "" : wi.getMacAddress()));
        s.add("wifi_ip", "IP", safe(() -> wi == null ? "" : ipFromInt(wi.getIpAddress())));
        s.add("wifi_link_speed", "Link Speed", safe(() -> wi == null ? "" : wi.getLinkSpeed() + " Mbps"));
        s.add("wifi_rssi", "RSSI", safe(() -> wi == null ? "" : String.valueOf(wi.getRssi())));
        s.add("wifi_frequency", "Frequency", safe(() -> wi == null ? "" : wi.getFrequency() + " MHz"));
        s.add("wifi_hidden_ssid", "Hidden SSID", safe(() -> wi == null ? "" : String.valueOf(wi.getHiddenSSID())));
        s.add("wlan0_mac", "wlan0 网卡 MAC", safe(SpoofVerifier::wlan0Mac));
        return s;
    }

    private static Section bluetoothSection(Context context) {
        Section s = new Section("蓝牙");
        android.bluetooth.BluetoothAdapter adapter = null;
        try {
            android.bluetooth.BluetoothManager bm =
                    (android.bluetooth.BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
            if (bm != null) {
                adapter = bm.getAdapter();
            }
        } catch (Throwable ignored) {
        }
        final android.bluetooth.BluetoothAdapter ba = adapter;
        s.add("bt_name", "蓝牙名称", safe(() -> ba == null ? "" : ba.getName()));
        s.add("bt_mac", "蓝牙 MAC", safe(() -> ba == null ? "" : ba.getAddress()));
        s.add("bt_enabled", "蓝牙开关", safe(() -> ba == null ? "" : String.valueOf(ba.isEnabled())));
        s.add("bt_bonded", "已配对设备数", safe(() -> ba == null ? "" : String.valueOf(ba.getBondedDevices().size())));
        return s;
    }

    private static Section sensorSection(Context context) {
        Section s = new Section("传感器");
        android.hardware.SensorManager sm =
                (android.hardware.SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        if (sm == null) {
            s.add("sensor.count", "传感器数量", "");
            return s;
        }
        List<android.hardware.Sensor> all = sm.getSensorList(android.hardware.Sensor.TYPE_ALL);
        s.add("sensor.count", "传感器数量", String.valueOf(all.size()));
        s.add("sensor.accel.name", "加速度计", sensorName(sm, android.hardware.Sensor.TYPE_ACCELEROMETER));
        s.add("sensor.gyro.name", "陀螺仪", sensorName(sm, android.hardware.Sensor.TYPE_GYROSCOPE));
        s.add("sensor.mag.name", "磁场", sensorName(sm, android.hardware.Sensor.TYPE_MAGNETIC_FIELD));
        s.add("sensor.light.name", "光线", sensorName(sm, android.hardware.Sensor.TYPE_LIGHT));
        s.add("sensor.proximity.name", "距离", sensorName(sm, android.hardware.Sensor.TYPE_PROXIMITY));
        s.add("sensor.step.name", "计步器", sensorName(sm, android.hardware.Sensor.TYPE_STEP_COUNTER));
        s.add("sensor.accel.live", "加速度计读数", "等待传感器数据");
        s.add("sensor.gyro.live", "陀螺仪读数", "等待传感器数据");
        s.add("sensor.mag.live", "磁场读数", "等待传感器数据");
        return s;
    }

    private static Section networkSection(Context context) {
        Section s = new Section("网络");
        ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        s.add("net.transport", "活动网络", safe(() -> networkTransport(cm)));
        s.add("net.metered", "计费网络", safe(() -> cm == null ? "" : String.valueOf(cm.isActiveNetworkMetered())));
        return s;
    }

    private static String networkTransport(ConnectivityManager cm) throws Exception {
        if (cm == null) {
            return "";
        }
        Network network = cm.getActiveNetwork();
        if (network == null) {
            return "无连接";
        }
        NetworkCapabilities caps = cm.getNetworkCapabilities(network);
        if (caps == null) {
            return "无能力信息";
        }
        List<String> types = new ArrayList<>();
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
            types.add("WIFI");
        }
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
            types.add("CELLULAR");
        }
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
            types.add("ETHERNET");
        }
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
            types.add("VPN");
        }
        if (types.isEmpty()) {
            types.add("未知");
        }
        return join(types.toArray(new String[0]));
    }

    private static String sensorName(android.hardware.SensorManager sm, int type) {
        android.hardware.Sensor sensor = sm.getDefaultSensor(type);
        return sensor == null ? "（无）" : sensor.getName();
    }

    private static String networkTypeName(int type) {
        switch (type) {
            case TelephonyManager.NETWORK_TYPE_GPRS:
                return "GPRS";
            case TelephonyManager.NETWORK_TYPE_EDGE:
                return "EDGE";
            case TelephonyManager.NETWORK_TYPE_UMTS:
                return "UMTS";
            case TelephonyManager.NETWORK_TYPE_CDMA:
                return "CDMA";
            case TelephonyManager.NETWORK_TYPE_EVDO_0:
                return "EVDO_0";
            case TelephonyManager.NETWORK_TYPE_EVDO_A:
                return "EVDO_A";
            case TelephonyManager.NETWORK_TYPE_1xRTT:
                return "1xRTT";
            case TelephonyManager.NETWORK_TYPE_HSDPA:
                return "HSDPA";
            case TelephonyManager.NETWORK_TYPE_HSUPA:
                return "HSUPA";
            case TelephonyManager.NETWORK_TYPE_HSPA:
                return "HSPA";
            case TelephonyManager.NETWORK_TYPE_IDEN:
                return "IDEN";
            case TelephonyManager.NETWORK_TYPE_EVDO_B:
                return "EVDO_B";
            case TelephonyManager.NETWORK_TYPE_LTE:
                return "LTE";
            case TelephonyManager.NETWORK_TYPE_EHRPD:
                return "EHRPD";
            case TelephonyManager.NETWORK_TYPE_HSPAP:
                return "HSPAP";
            case TelephonyManager.NETWORK_TYPE_GSM:
                return "GSM";
            case TelephonyManager.NETWORK_TYPE_TD_SCDMA:
                return "TD_SCDMA";
            case TelephonyManager.NETWORK_TYPE_IWLAN:
                return "IWLAN";
            case TelephonyManager.NETWORK_TYPE_NR:
                return "NR";
            default:
                return "UNKNOWN_" + type;
        }
    }

    private static int networkClass(int type) {
        switch (type) {
            case TelephonyManager.NETWORK_TYPE_GPRS:
            case TelephonyManager.NETWORK_TYPE_EDGE:
            case TelephonyManager.NETWORK_TYPE_CDMA:
            case TelephonyManager.NETWORK_TYPE_1xRTT:
            case TelephonyManager.NETWORK_TYPE_IDEN:
            case TelephonyManager.NETWORK_TYPE_GSM:
                return 1;
            case TelephonyManager.NETWORK_TYPE_UMTS:
            case TelephonyManager.NETWORK_TYPE_EVDO_0:
            case TelephonyManager.NETWORK_TYPE_EVDO_A:
            case TelephonyManager.NETWORK_TYPE_HSDPA:
            case TelephonyManager.NETWORK_TYPE_HSUPA:
            case TelephonyManager.NETWORK_TYPE_HSPA:
            case TelephonyManager.NETWORK_TYPE_EVDO_B:
            case TelephonyManager.NETWORK_TYPE_EHRPD:
            case TelephonyManager.NETWORK_TYPE_HSPAP:
            case TelephonyManager.NETWORK_TYPE_TD_SCDMA:
                return 2;
            case TelephonyManager.NETWORK_TYPE_LTE:
            case TelephonyManager.NETWORK_TYPE_IWLAN:
                return 3;
            case TelephonyManager.NETWORK_TYPE_NR:
                return 4;
            default:
                return 0;
        }
    }

    private static String phoneTypeName(int type) {
        switch (type) {
            case TelephonyManager.PHONE_TYPE_GSM:
                return "GSM";
            case TelephonyManager.PHONE_TYPE_CDMA:
                return "CDMA";
            case TelephonyManager.PHONE_TYPE_SIP:
                return "SIP";
            default:
                return "NONE";
        }
    }

    private static String simStateName(int state) {
        switch (state) {
            case TelephonyManager.SIM_STATE_ABSENT:
                return "ABSENT";
            case TelephonyManager.SIM_STATE_READY:
                return "READY";
            case TelephonyManager.SIM_STATE_PIN_REQUIRED:
                return "PIN_REQUIRED";
            case TelephonyManager.SIM_STATE_PUK_REQUIRED:
                return "PUK_REQUIRED";
            case TelephonyManager.SIM_STATE_NETWORK_LOCKED:
                return "NETWORK_LOCKED";
            case TelephonyManager.SIM_STATE_NOT_READY:
                return "NOT_READY";
            case TelephonyManager.SIM_STATE_PERM_DISABLED:
                return "PERM_DISABLED";
            case TelephonyManager.SIM_STATE_CARD_IO_ERROR:
                return "CARD_IO_ERROR";
            case TelephonyManager.SIM_STATE_CARD_RESTRICTED:
                return "CARD_RESTRICTED";
            default:
                return "UNKNOWN(" + state + ")";
        }
    }

    private static String wlan0Mac() throws Exception {
        Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
        if (ifaces == null) {
            return "";
        }
        for (NetworkInterface ni : Collections.list(ifaces)) {
            if (!"wlan0".equals(ni.getName())) {
                continue;
            }
            byte[] mac = ni.getHardwareAddress();
            if (mac == null) {
                return "";
            }
            StringBuilder sb = new StringBuilder();
            for (byte b : mac) {
                sb.append(String.format(Locale.US, "%02X:", b));
            }
            if (sb.length() > 0) {
                sb.setLength(sb.length() - 1);
            }
            return sb.toString();
        }
        return "";
    }

    private static String ipFromInt(int ip) {
        return (ip & 0xFF) + "." + ((ip >> 8) & 0xFF) + "." + ((ip >> 16) & 0xFF) + "." + ((ip >> 24) & 0xFF);
    }

    private static String readFile(String path) throws Exception {
        BufferedReader reader = new BufferedReader(new FileReader(path));
        try {
            return reader.readLine();
        } finally {
            reader.close();
        }
    }

    private static String join(String[] arr) {
        if (arr == null || arr.length == 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (String item : arr) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(item);
        }
        return sb.toString();
    }

    private static String safe(Reader reader) {
        try {
            String value = reader.read();
            return value == null ? "" : value;
        } catch (Throwable t) {
            return "err: " + t.getClass().getSimpleName();
        }
    }
}
