// Copyright (C) 2026 The Android Open Source Project
//
// PC 端 HTTP 管理 API 路由处理。运行在 system_server，监听 8765 端口。
// 为 PC 端批量管理改机配置提供 RESTful 接口，无需每次走 ADB。
//
// 目标 AOSP 路径: frameworks/base/services/core/java/com/android/server/spoof/SpoofApiHandler.java
// 依赖：com.sun.net.httpserver.HttpServer（Android 自带，无需第三方依赖）

package com.android.server.spoof;

import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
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

    // ============ 路由分发 ============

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
            } else if ("/api/profile".equals(path) && "GET".equals(method)) {
                handleGetProfile(exchange);
            } else if ("/api/spoof".equals(path) && "POST".equals(method)) {
                handleSpoof(exchange);
            } else if ("/api/random".equals(path) && "POST".equals(method)) {
                handleRandom(exchange);
            } else if ("/api/reset".equals(path) && "POST".equals(method)) {
                handleReset(exchange);
            } else if ("/api/backup".equals(path) && "POST".equals(method)) {
                handleBackup(exchange);
            } else if ("/api/restore".equals(path) && "POST".equals(method)) {
                handleRestore(exchange);
            } else if ("/api/apps".equals(path) && "GET".equals(method)) {
                handleListApps(exchange);
            } else if ("/api/locale".equals(path)) {
                if ("GET".equals(method)) {
                    handleGetLocale(exchange);
                } else if ("POST".equals(method)) {
                    handleSetLocale(exchange);
                } else {
                    sendJson(exchange, 405, errJson("method_not_allowed", path));
                }
            } else if ("/api/slots".equals(path) && "GET".equals(method)) {
                handleListSlots(exchange);
            } else if ("/api/slots/save".equals(path) && "POST".equals(method)) {
                handleSaveSlot(exchange);
            } else if ("/api/slots/switch".equals(path) && "POST".equals(method)) {
                handleSwitchSlot(exchange);
            } else if ("/api/slots/delete".equals(path) && "POST".equals(method)) {
                handleDeleteSlot(exchange);
            } else if ("/api/keystore".equals(path) && "GET".equals(method)) {
                handleGetKeystoreStatus(exchange);
            } else if ("/api/keystore".equals(path) && "POST".equals(method)) {
                handleSetKeystoreStatus(exchange);
            } else if ("/api/sensor".equals(path)) {
                if ("GET".equals(method)) {
                    handleGetSensor(exchange);
                } else if ("POST".equals(method)) {
                    handleSetSensor(exchange);
                } else {
                    sendJson(exchange, 405, errJson("method_not_allowed", path));
                }
            } else if ("/api/device".equals(path) && "GET".equals(method)) {
                handleGetDeviceInfo(exchange);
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

    // ============ 各路由实现 ============

    /** GET /api/health：探活，附带当前 profile 名 */
    private void handleHealth(HttpExchange exchange) throws IOException {
        SpoofConfig cfg = mService.getConfig();
        String profile = cfg.profileName != null ? cfg.profileName : "pixel_7";
        JSONObject resp = new JSONObject();
        try {
            resp.put("status", "ok");
            resp.put("profile", profile);
        } catch (Exception ignored) {
        }
        sendJson(exchange, 200, resp.toString());
    }

    /** GET /api/profile：返回当前改机配置（含 overrides / 真实快照 / 时间戳） */
    private void handleGetProfile(HttpExchange exchange) throws IOException {
        SpoofConfig cfg = mService.getConfig();
        JSONObject resp = new JSONObject();
        try {
            resp.put("profileName", cfg.profileName);
            resp.put("createdAt", cfg.createdAt);
            resp.put("appliedAt", cfg.appliedAt);
            resp.put("overrideCount", cfg.overrides.size());
            resp.put("overrides", new JSONObject(cfg.overrides));
            resp.put("realSnapshot", new JSONObject(cfg.realSnapshot));
        } catch (Exception e) {
            Log.w(TAG, "build profile json failed", e);
        }
        sendJson(exchange, 200, resp.toString());
    }

    /**
     * POST /api/spoof：应用配置。
     *   {"profileId":"pixel_7"}       —— 按 profile 随机生成后应用
     *   {"overrides":{"ro.product.model":"Pixel 7"}} —— 直接设置覆盖
     */
    private void handleSpoof(HttpExchange exchange) throws IOException {
        JSONObject req = new JSONObject(readBody(exchange));
        String profileId = req.optString("profileId", null);
        JSONObject overrides = req.optJSONObject("overrides");
        if (profileId != null && !profileId.isEmpty()) {
            String chosen = mService.randomGenerate(profileId);
            mService.apply(true);
            JSONObject resp = new JSONObject();
            resp.put("ok", true);
            resp.put("profile", chosen);
            resp.put("source", "profile");
            sendJson(exchange, 200, resp.toString());
        } else if (overrides != null) {
            Bundle b = new Bundle();
            for (String k : overrides.keySet()) {
                Object v = overrides.get(k);
                if (v != null) b.putString(k, v.toString());
            }
            mService.setConfig(b);
            mService.apply(true);
            JSONObject resp = new JSONObject();
            resp.put("ok", true);
            resp.put("count", overrides.length());
            resp.put("source", "overrides");
            sendJson(exchange, 200, resp.toString());
        } else {
            sendJson(exchange, 400, errJson("bad_request", "profileId or overrides required"));
        }
    }

    /** POST /api/random：随机生成（可选 body {"profile":"pixel_7"}） */
    private void handleRandom(HttpExchange exchange) throws IOException {
        String profile = null;
        String body = readBody(exchange);
        if (body != null && !body.isEmpty()) {
            try {
                profile = new JSONObject(body).optString("profile", null);
            } catch (Exception ignored) {
                // 容忍空 body 或非法 JSON，按完全随机处理
            }
        }
        String chosen = mService.randomGenerate(profile);
        if (chosen == null) {
            sendJson(exchange, 500, errJson("random_failed", "no profiles or profile not found"));
        } else {
            JSONObject resp = new JSONObject();
            resp.put("ok", true);
            resp.put("profile", chosen);
            sendJson(exchange, 200, resp.toString());
        }
    }

    /** POST /api/reset：清空所有覆盖并还原真实值 */
    private void handleReset(HttpExchange exchange) throws IOException {
        mService.reset();
        JSONObject resp = new JSONObject();
        resp.put("ok", true);
        resp.put("message", "all overrides cleared");
        sendJson(exchange, 200, resp.toString());
    }

    /** POST /api/backup：备份配置 + 选定 App 数据。body: {"path":"...","packages":[...]} */
    private void handleBackup(HttpExchange exchange) throws IOException {
        JSONObject req = new JSONObject(readBody(exchange));
        String path = req.optString("path", null);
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

    /** POST /api/restore：从备份包还原。body: {"path":"/sdcard/bak.spoofpkg"} */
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

    /** GET /api/apps：列出已安装第三方 App（package + label + sourceDir） */
    private void handleListApps(HttpExchange exchange) throws IOException {
        JSONArray arr = new JSONArray();
        try {
            PackageManager pm = mService.getContext().getPackageManager();
            List<ApplicationInfo> apps = pm.getInstalledApplications(PackageManager.GET_META_DATA);
            for (ApplicationInfo ai : apps) {
                // 仅返回第三方 App（排除系统应用）
                if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0) continue;
                JSONObject o = new JSONObject();
                o.put("package", ai.packageName);
                String label = pm.getApplicationLabel(ai).toString();
                o.put("label", label != null ? label : ai.packageName);
                o.put("sourceDir", ai.sourceDir != null ? ai.sourceDir : "");
                arr.put(o);
            }
        } catch (Exception e) {
            Log.e(TAG, "list apps failed", e);
        }
        JSONObject resp = new JSONObject();
        resp.put("count", arr.length());
        resp.put("apps", arr);
        sendJson(exchange, 200, resp.toString());
    }

    /** GET /api/locale：返回当前时区与语言 */
    private void handleGetLocale(HttpExchange exchange) throws IOException {
        JSONObject resp = new JSONObject();
        try {
            resp.put("timezone", java.util.TimeZone.getDefault().getID());
            resp.put("language", java.util.Locale.getDefault().getLanguage());
            resp.put("country", java.util.Locale.getDefault().getCountry());
        } catch (Exception ignored) {
        }
        sendJson(exchange, 200, resp.toString());
    }

    /** POST /api/locale：设置时区/语言。body: {"timezone":"Asia/Shanghai","language":"zh","country":"CN"} */
    private void handleSetLocale(HttpExchange exchange) throws IOException {
        JSONObject req = new JSONObject(readBody(exchange));
        String tz = req.optString("timezone", null);
        String lang = req.optString("language", null);
        String country = req.optString("country", null);
        if (tz != null && !tz.isEmpty()) {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone(tz));
            SystemProperties.set("persist.sys.timezone", tz);
        }
        if (lang != null && !lang.isEmpty()) {
            java.util.Locale loc = (country != null && !country.isEmpty())
                    ? new java.util.Locale(lang, country)
                    : new java.util.Locale(lang);
            java.util.Locale.setDefault(loc);
            // 同步到 persist，重启后仍生效
            SystemProperties.set("persist.sys.locale", loc.toLanguageTag());
        }
        JSONObject resp = new JSONObject();
        resp.put("ok", true);
        sendJson(exchange, 200, resp.toString());
    }

    // ============ 身份槽位 / KeyStore / 传感器 / 设备信息 ============

    /** GET /api/slots：列出所有身份槽位 */
    private void handleListSlots(HttpExchange exchange) throws IOException {
        List<String> slots = mService.listSlots();
        JSONObject resp = new JSONObject();
        resp.put("count", slots.size());
        resp.put("slots", new JSONArray(slots));
        sendJson(exchange, 200, resp.toString());
    }

    /**
     * POST /api/slots/save：保存当前身份为槽位
     * body: {"slotName":"amazon_john","packages":["com.amazon.mShop.android.shopping"]}
     */
    private void handleSaveSlot(HttpExchange exchange) throws IOException {
        JSONObject req = new JSONObject(readBody(exchange));
        String slotName = req.optString("slotName", null);
        if (slotName == null || slotName.isEmpty()) {
            sendJson(exchange, 400, errJson("bad_request", "slotName required"));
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
        boolean ok = mService.saveSlot(slotName, pkgs);
        JSONObject resp = new JSONObject();
        resp.put("ok", ok);
        resp.put("slotName", slotName);
        resp.put("packages", pkgs.size());
        sendJson(exchange, ok ? 200 : 500, resp.toString());
    }

    /** POST /api/slots/switch：切换到指定槽位（免重启，App 数据一起切换） */
    private void handleSwitchSlot(HttpExchange exchange) throws IOException {
        JSONObject req = new JSONObject(readBody(exchange));
        String slotName = req.optString("slotName", null);
        if (slotName == null || slotName.isEmpty()) {
            sendJson(exchange, 400, errJson("bad_request", "slotName required"));
            return;
        }
        boolean ok = mService.switchSlot(slotName);
        JSONObject resp = new JSONObject();
        resp.put("ok", ok);
        resp.put("slotName", slotName);
        sendJson(exchange, ok ? 200 : 500, resp.toString());
    }

    /** POST /api/slots/delete：删除槽位 */
    private void handleDeleteSlot(HttpExchange exchange) throws IOException {
        JSONObject req = new JSONObject(readBody(exchange));
        String slotName = req.optString("slotName", null);
        if (slotName == null || slotName.isEmpty()) {
            sendJson(exchange, 400, errJson("bad_request", "slotName required"));
            return;
        }
        boolean ok = mService.deleteSlot(slotName);
        JSONObject resp = new JSONObject();
        resp.put("ok", ok);
        resp.put("slotName", slotName);
        sendJson(exchange, ok ? 200 : 500, resp.toString());
    }

    /**
     * GET /api/keystore：查询 KeyStore dump/拦截状态
     * 返回: {"dumpEnabled":true,"interceptEnabled":true,"dumpedKeys":5}
     */
    private void handleGetKeystoreStatus(HttpExchange exchange) throws IOException {
        JSONObject resp = new JSONObject();
        resp.put("dumpEnabled", "1".equals(SystemProperties.get("persist.spoof.km_dump_keys", "0")));
        resp.put("interceptEnabled", "1".equals(SystemProperties.get("persist.spoof.km_intercept_keys", "0")));
        resp.put("attestOverride", "1".equals(SystemProperties.get("persist.spoof.km_attest_override", "0")));
        // 统计已 dump 的密钥数
        java.io.File ksDir = new java.io.File("/persist/spoof/keystore");
        int dumpedKeys = 0;
        if (ksDir.exists()) {
            java.io.File[] subs = ksDir.listFiles();
            if (subs != null) {
                for (java.io.File sub : subs) {
                    if (sub.isDirectory()) {
                        java.io.File[] files = sub.listFiles((d, name) -> name.endsWith(".key"));
                        if (files != null) dumpedKeys += files.length;
                    }
                }
            }
        }
        resp.put("dumpedKeys", dumpedKeys);
        sendJson(exchange, 200, resp.toString());
    }

    /**
     * POST /api/keystore：控制 KeyStore dump/拦截开关
     * body: {"dump":true,"intercept":true,"attestOverride":true}
     * 任一字段可省略，仅设置提供的字段
     */
    private void handleSetKeystoreStatus(HttpExchange exchange) throws IOException {
        JSONObject req = new JSONObject(readBody(exchange));
        StringBuilder changes = new StringBuilder();
        if (req.has("dump")) {
            SystemProperties.set("persist.spoof.km_dump_keys", req.optBoolean("dump") ? "1" : "0");
            changes.append("dump=").append(req.optBoolean("dump")).append(",");
        }
        if (req.has("intercept")) {
            SystemProperties.set("persist.spoof.km_intercept_keys", req.optBoolean("intercept") ? "1" : "0");
            changes.append("intercept=").append(req.optBoolean("intercept")).append(",");
        }
        if (req.has("attestOverride")) {
            SystemProperties.set("persist.spoof.km_attest_override", req.optBoolean("attestOverride") ? "1" : "0");
            changes.append("attestOverride=").append(req.optBoolean("attestOverride")).append(",");
        }
        JSONObject resp = new JSONObject();
        resp.put("ok", true);
        resp.put("changes", changes.length() > 0 ? changes.substring(0, changes.length() - 1) : "none");
        resp.put("note", "keymaster HAL dump changes need reboot to take effect");
        sendJson(exchange, 200, resp.toString());
    }

    /**
     * GET /api/sensor：查询传感器模拟状态
     * 返回: {"enabled":true,"mode":"WALKING","availableModes":["STILL","HANDHELD","WALKING","TILTING","POCKET"]}
     */
    private void handleGetSensor(HttpExchange exchange) throws IOException {
        JSONObject resp = new JSONObject();
        String enabled = SystemProperties.get("persist.spoof.sensor_enabled", "0");
        String mode = SystemProperties.get("persist.spoof.sensor_mode", "STILL");
        resp.put("enabled", "1".equals(enabled));
        resp.put("mode", mode);
        resp.put("availableModes", new JSONArray()
                .put("STILL").put("HANDHELD").put("WALKING").put("TILTING").put("POCKET"));
        sendJson(exchange, 200, resp.toString());
    }

    /**
     * POST /api/sensor：控制传感器模拟
     * body: {"enabled":true,"mode":"WALKING"}
     */
    private void handleSetSensor(HttpExchange exchange) throws IOException {
        JSONObject req = new JSONObject(readBody(exchange));
        if (req.has("enabled")) {
            SystemProperties.set("persist.spoof.sensor_enabled", req.optBoolean("enabled") ? "1" : "0");
        }
        if (req.has("mode")) {
            String mode = req.optString("mode");
            // 白名单校验
            if ("STILL".equals(mode) || "HANDHELD".equals(mode) || "WALKING".equals(mode)
                    || "TILTING".equals(mode) || "POCKET".equals(mode)) {
                SystemProperties.set("persist.spoof.sensor_mode", mode);
            } else {
                sendJson(exchange, 400, errJson("bad_request", "invalid mode: " + mode));
                return;
            }
        }
        JSONObject resp = new JSONObject();
        resp.put("ok", true);
        sendJson(exchange, 200, resp.toString());
    }

    /**
     * GET /api/device：返回设备识别信息（PC 端批量管理时用于识别具体设备）
     * 返回: {"serial":"PQ3000XX","model":"Pixel 7","profileName":"pixel_7","ip":"192.168.1.100","port":8765}
     */
    private void handleGetDeviceInfo(HttpExchange exchange) throws IOException {
        JSONObject resp = new JSONObject();
        // 优先返回改机后的值（PC 端看到的是环境身份）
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
        // KeyStore 状态摘要
        resp.put("keystoreDumped", "1".equals(SystemProperties.get("persist.spoof.km_dump_keys", "0")));
        resp.put("keystoreIntercepted", "1".equals(SystemProperties.get("persist.spoof.km_intercept_keys", "0")));
        sendJson(exchange, 200, resp.toString());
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
