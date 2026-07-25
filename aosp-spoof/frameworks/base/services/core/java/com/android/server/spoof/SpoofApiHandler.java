// Copyright (C) 2026 The Android Open Source Project
//
// 手机端 HTTP 服务。运行在 system_server，监听 8765 端口。
// 设计原则：手机端只做"接收器"，PC 端管理程序从 param-server 拿到完整环境信息后，
// 通过本接口一次性下发到手机。所有复杂逻辑（随机生成、参数自洽、批量管理）都在 PC 端完成。
//
// 目标 AOSP 路径: frameworks/base/services/core/java/com/android/server/spoof/SpoofApiHandler.java
// 依赖：com.sun.net.httpserver.HttpServer（Android 自带，无需第三方依赖）

package com.android.server.spoof;

import android.os.Bundle;
import android.os.SystemProperties;
import android.spoof.SpoofConfig;
import android.util.Log;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** @hide */
public final class SpoofApiHandler implements HttpHandler {

    private static final String TAG = "SpoofApiHandler";
    private static final int PORT = 8765;
    /** 鉴权密钥读取的 persist 属性名；为空时表示未启用鉴权 */
    private static final String API_KEY_PROP = "persist.spoof.api_key";

    private final SpoofManagerService mService;
    private HttpServer mServer;

    public SpoofApiHandler(SpoofManagerService service) {
        mService = service;
    }

    /** 启动 HttpServer 并注册路由；多次调用幂等 */
    public void start() {
        if (mServer != null) {
            Log.w(TAG, "start: already running on port " + PORT);
            return;
        }
        try {
            // 0 表示绑定所有网卡，PC 端可通过局域网或 USB tethering 访问
            mServer = HttpServer.create(new InetSocketAddress(PORT), 0);
            mServer.createContext("/api/", this);
            mServer.setExecutor(null); // 使用默认执行器
            mServer.start();
            Log.i(TAG, "HTTP API server started on port " + PORT);
        } catch (IOException e) {
            Log.e(TAG, "start failed on port " + PORT, e);
            mServer = null;
        }
    }

    /** 关闭 HttpServer，释放端口 */
    public void stop() {
        if (mServer != null) {
            mServer.stop(0);
            mServer = null;
            Log.i(TAG, "HTTP API server stopped");
        }
    }

    // ============ 路由分发（5 个核心端点） ============

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String method = exchange.getRequestMethod();
        try {
            // 健康检查不做鉴权，方便 PC 端探活与发现设备
            boolean isHealth = "/api/health".equals(path) && "GET".equals(method);
            if (!isHealth && !checkApiKey(exchange)) {
                sendJson(exchange, 401, errJson("unauthorized", "invalid or missing X-API-Key"));
                return;
            }
            if (isHealth) {
                handleHealth(exchange);
            } else if ("/api/device".equals(path) && "GET".equals(method)) {
                handleGetDeviceInfo(exchange);
            } else if ("/api/spoof".equals(path) && "POST".equals(method)) {
                handleSpoof(exchange);
            } else if ("/api/backup".equals(path) && "POST".equals(method)) {
                handleBackup(exchange);
            } else if ("/api/restore".equals(path) && "POST".equals(method)) {
                handleRestore(exchange);
            } else {
                sendJson(exchange, 404, errJson("not_found", path));
            }
        } catch (Exception e) {
            Log.e(TAG, "handle failed: " + method + " " + exchange.getRequestURI(), e);
            try {
                sendJson(exchange, 500, errJson("internal", e.getMessage()));
            } catch (Exception ignored) {
                // 响应已写则忽略
            }
        } finally {
            exchange.close();
        }
    }

    // ============ 1. GET /api/health：探活（不鉴权） ============

    private void handleHealth(HttpExchange exchange) throws IOException {
        SpoofConfig cfg = mService.getConfig();
        String profile = cfg.profileName != null ? cfg.profileName : "none";
        JSONObject resp = new JSONObject();
        resp.put("status", "ok");
        resp.put("profile", profile);
        sendJson(exchange, 200, resp.toString());
    }

    // ============ 2. GET /api/device：设备识别 ============

    /**
     * 返回设备识别信息，PC 端批量管理时用于识别具体设备。
     * 优先返回改机后的值（PC 端看到的是环境身份）。
     */
    private void handleGetDeviceInfo(HttpExchange exchange) throws IOException {
        JSONObject resp = new JSONObject();
        SpoofConfig cfg = mService.getConfig();
        String model = cfg.overrides.get("ro.product.model");
        if (model == null) model = SystemProperties.get("ro.product.model", "unknown");
        String serial = cfg.overrides.get("ro.serialno");
        if (serial == null) serial = SystemProperties.get("ro.serialno", "unknown");
        resp.put("serial", serial);
        resp.put("model", model);
        resp.put("profileName", cfg.profileName != null ? cfg.profileName : "unknown");
        resp.put("appliedAt", cfg.appliedAt);
        resp.put("port", PORT);
        // IP 地址（取 wlan0）
        try {
            java.net.NetworkInterface nif = java.net.NetworkInterface.getByName("wlan0");
            if (nif != null) {
                java.util.Enumeration<java.net.InetAddress> addrs = nif.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    java.net.InetAddress addr = addrs.nextElement();
                    if (addr instanceof java.net.Inet4Address) {
                        resp.put("ip", addr.getHostAddress());
                        break;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        sendJson(exchange, 200, resp.toString());
    }

    // ============ 3. POST /api/spoof：应用环境信息 ============

    /**
     * 接收从 param-server 拿到的完整环境信息，一次性应用到手机。
     *
     * 请求体示例（PC 端管理程序构造）：
     * {
     *   "overrides": {
     *     "ro.product.model": "Pixel 7",
     *     "ro.serialno": "PQ3000XX",
     *     "persist.spoof.android_id": "a1b2c3d4e5f67890",
     *     "persist.spoof.imei": "353938110000012",
     *     "persist.spoof.wifi_mac": "A4:B5:C6:D7:E8:F9",
     *     "persist.spoof.latitude": "37.7749",
     *     "persist.spoof.longitude": "-122.4194",
     *     ...75 个字段
     *   },
     *   "keystore": {"dump": true, "intercept": true},
     *   "sensor": {"enabled": true, "mode": "WALKING"},
     *   "locale": {"timezone": "America/Los_Angeles", "language": "en", "country": "US"}
     * }
     *
     * action 字段（可选）：
     *   - "apply"（默认）：应用 overrides
     *   - "reset"：清空所有覆盖，恢复真实参数（此时 overrides 等字段忽略）
     */
    private void handleSpoof(HttpExchange exchange) throws IOException {
        JSONObject req = new JSONObject(readBody(exchange));
        String action = req.optString("action", "apply");

        if ("reset".equals(action)) {
            mService.reset();
            JSONObject resp = new JSONObject();
            resp.put("ok", true);
            resp.put("action", "reset");
            sendJson(exchange, 200, resp.toString());
            return;
        }

        // 1. 应用改机参数（含经纬度，全部走 overrides）
        JSONObject overrides = req.optJSONObject("overrides");
        int overrideCount = 0;
        if (overrides != null && overrides.length() > 0) {
            Bundle b = new Bundle();
            for (String k : overrides.keySet()) {
                Object v = overrides.get(k);
                if (v != null) b.putString(k, v.toString());
            }
            mService.setConfig(b);
            mService.apply(true);
            overrideCount = overrides.length();
        }

        // 2. KeyStore 开关（可选）
        JSONObject keystore = req.optJSONObject("keystore");
        if (keystore != null) {
            if (keystore.has("dump")) {
                SystemProperties.set("persist.spoof.km_dump_keys",
                        keystore.optBoolean("dump") ? "1" : "0");
            }
            if (keystore.has("intercept")) {
                SystemProperties.set("persist.spoof.km_intercept_keys",
                        keystore.optBoolean("intercept") ? "1" : "0");
            }
            if (keystore.has("attestOverride")) {
                SystemProperties.set("persist.spoof.km_attest_override",
                        keystore.optBoolean("attestOverride") ? "1" : "0");
            }
        }

        // 3. 传感器模拟（可选）
        JSONObject sensor = req.optJSONObject("sensor");
        if (sensor != null) {
            if (sensor.has("enabled")) {
                SystemProperties.set("persist.spoof.sensor_enabled",
                        sensor.optBoolean("enabled") ? "1" : "0");
            }
            if (sensor.has("mode")) {
                String mode = sensor.optString("mode");
                if ("STILL".equals(mode) || "HANDHELD".equals(mode) || "WALKING".equals(mode)
                        || "TILTING".equals(mode) || "POCKET".equals(mode)) {
                    SystemProperties.set("persist.spoof.sensor_mode", mode);
                }
            }
        }

        // 4. 时区/语言（可选）
        JSONObject locale = req.optJSONObject("locale");
        if (locale != null) {
            String tz = locale.optString("timezone", null);
            String lang = locale.optString("language", null);
            String country = locale.optString("country", null);
            if (tz != null && !tz.isEmpty()) {
                SystemProperties.set("persist.sys.timezone", tz);
            }
            if (lang != null && !lang.isEmpty()) {
                String tag = (country != null && !country.isEmpty())
                        ? lang + "-" + country : lang;
                SystemProperties.set("persist.sys.locale", tag);
            }
        }

        JSONObject resp = new JSONObject();
        resp.put("ok", true);
        resp.put("action", "apply");
        resp.put("overrideCount", overrideCount);
        resp.put("keystore", keystore != null);
        resp.put("sensor", sensor != null);
        resp.put("locale", locale != null);
        sendJson(exchange, 200, resp.toString());
    }

    // ============ 4. POST /api/backup：备份当前环境 ============

    /**
     * 备份当前环境（身份 + App 数据 + KeyStore 密钥）到指定路径。
     * body: {"path":"/sdcard/master.spoofpkg","packages":["com.amazon.mShop.android.shopping"]}
     */
    private void handleBackup(HttpExchange exchange) throws IOException {
        JSONObject req = new JSONObject(readBody(exchange));
        String path = req.optString("path", null);
        if (path == null || path.isEmpty()) {
            sendJson(exchange, 400, errJson("bad_request", "path required"));
            return;
        }
        JSONArray pkgsArr = req.optJSONArray("packages");
        List<String> pkgs = new ArrayList<>();
        if (pkgsArr != null) {
            for (int i = 0; i < pkgsArr.length(); i++) {
                String p = pkgsArr.optString(i);
                if (p != null && !p.isEmpty()) pkgs.add(p);
            }
        }
        long size = mService.backup(path, pkgs);
        if (size < 0) {
            sendJson(exchange, 500, errJson("backup_failed", "see logcat for details"));
            return;
        }
        JSONObject resp = new JSONObject();
        resp.put("ok", true);
        resp.put("path", path);
        resp.put("size", size);
        resp.put("packages", pkgs.size());
        sendJson(exchange, 200, resp.toString());
    }

    // ============ 5. POST /api/restore：还原环境 ============

    /**
     * 从备份包还原环境（身份 + App 数据 + KeyStore 密钥）。
     * body: {"path":"/sdcard/master.spoofpkg"}
     */
    private void handleRestore(HttpExchange exchange) throws IOException {
        JSONObject req = new JSONObject(readBody(exchange));
        String path = req.optString("path", null);
        if (path == null || path.isEmpty()) {
            sendJson(exchange, 400, errJson("bad_request", "path required"));
            return;
        }
        boolean ok = mService.restore(path);
        if (ok) {
            JSONObject resp = new JSONObject();
            resp.put("ok", true);
            resp.put("path", path);
            sendJson(exchange, 200, resp.toString());
        } else {
            sendJson(exchange, 500, errJson("restore_failed", path));
        }
    }

    // ============ 工具方法 ============

    /** 读取请求体（最大 1MB 防止恶意大包） */
    private String readBody(HttpExchange exchange) throws IOException {
        InputStream is = exchange.getRequestBody();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        long total = 0;
        while ((n = is.read(buf)) > 0) {
            baos.write(buf, 0, n);
            total += n;
            if (total > 1024 * 1024) {
                throw new IOException("request body too large (>1MB)");
            }
        }
        return new String(baos.toByteArray(), StandardCharsets.UTF_8);
    }

    /** 发送 JSON 响应（统一 UTF-8 + CORS 头） */
    private void sendJson(HttpExchange exchange, int code, String json) throws IOException {
        byte[] data = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        exchange.sendResponseHeaders(code, data.length);
        OutputStream os = exchange.getResponseBody();
        os.write(data);
        os.flush();
    }

    /**
     * 校验 X-API-Key 头。密钥从 persist.spoof.api_key 读取；
     * 为空则视为未启用鉴权直接放行（方便首次部署调试，正式环境务必设置密钥）。
     */
    private boolean checkApiKey(HttpExchange exchange) {
        String expected = SystemProperties.get(API_KEY_PROP, "");
        if (expected == null || expected.isEmpty()) {
            return true; // 未配置密钥，开放模式
        }
        String provided = exchange.getRequestHeaders().getFirst("X-API-Key");
        return provided != null && expected.equals(provided);
    }

    /** 构造标准错误响应 JSON */
    private static String errJson(String error, String message) {
        JSONObject o = new JSONObject();
        try {
            o.put("error", error);
            o.put("message", message != null ? message : "");
        } catch (Exception ignored) {
        }
        return o.toString();
    }
}
