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
