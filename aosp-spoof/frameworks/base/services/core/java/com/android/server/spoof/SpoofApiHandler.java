// Copyright (C) 2026 The Android Open Source Project
//
// 手机端 HTTP 服务。运行在 system_server，监听 8765 端口。
// 设计原则：手机端只做"接收器"，PC 端管理程序从 param-server 拿到完整环境信息后，
// 通过本接口一次性下发到手机。所有复杂逻辑（随机生成、参数自洽、批量管理）都在 PC 端完成。
//
// 安全说明：本服务不鉴权。设备部署在内网/局域网，由网络层（防火墙/VLAN）隔离公网访问。
// 8765 端口仅对受信 PC 端管理程序开放，不暴露到公网。
//
// 目标 AOSP 路径: frameworks/base/services/core/java/com/android/server/spoof/SpoofApiHandler.java
// 依赖：com.sun.net.httpserver.HttpServer（Android 自带，无需第三方依赖）

package com.android.server.spoof;

import android.os.Bundle;
import android.os.SystemProperties;
import android.spoof.SpoofConfig;
import android.util.Log;


import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/** @hide */
public final class SpoofApiHandler {

    private static final String TAG = "SpoofApiHandler";
    private static final int PORT = 8765;

    private final SpoofManagerService mService;
    private java.net.ServerSocket mServerSocket;
    private Thread mAcceptThread;
    private volatile boolean mRunning;

    public SpoofApiHandler(SpoofManagerService service) {
        mService = service;
    }

    public void start() {
        if (mRunning) {
            Log.w(TAG, "start: already running on port " + PORT);
            return;
        }
        try {
            mServerSocket = new java.net.ServerSocket();
            mServerSocket.setReuseAddress(true);
            mServerSocket.bind(new java.net.InetSocketAddress(PORT));
            mRunning = true;
            mAcceptThread = new Thread(() -> {
                while (mRunning) {
                    try {
                        java.net.Socket socket = mServerSocket.accept();
                        new Thread(() -> handleSocket(socket)).start();
                    } catch (IOException e) {
                        if (mRunning) Log.e(TAG, "accept failed", e);
                    }
                }
            }, "SpoofApiHandler-accept");
            mAcceptThread.setDaemon(true);
            mAcceptThread.start();
            Log.i(TAG, "HTTP API server started on port " + PORT);
        } catch (IOException e) {
            Log.e(TAG, "start failed on port " + PORT, e);
            mServerSocket = null;
            mRunning = false;
        }
    }

    public void stop() {
        mRunning = false;
        if (mServerSocket != null) {
            try { mServerSocket.close(); } catch (IOException ignored) {}
            mServerSocket = null;
        }
        Log.i(TAG, "HTTP API server stopped");
    }

    // ============ 路由分发（5 个核心端点） ============

    private void handleSocket(java.net.Socket socket) {
        try {
            java.io.InputStream in = socket.getInputStream();
            java.io.OutputStream out = socket.getOutputStream();
            // ISO_8859_1：保证请求体（可能为二进制 .spoofpkg）逐字节无损往返
            java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.ISO_8859_1));
            String requestLine = reader.readLine();
            if (requestLine == null || requestLine.isEmpty()) { socket.close(); return; }
            String[] parts = requestLine.split(" ");
            if (parts.length < 2) { socket.close(); return; }
            String method = parts[0];
            String rawPath = parts[1];
            String path = rawPath;
            String query = null;
            int qIdx = rawPath.indexOf('?');
            if (qIdx >= 0) { path = rawPath.substring(0, qIdx); query = rawPath.substring(qIdx + 1); }
            java.util.Map<String, java.util.List<String>> reqHeaders = new java.util.HashMap<>();
            String line;
            int contentLength = 0;
            String contentType = null;
            while ((line = reader.readLine()) != null && !line.isEmpty()) {
                int colon = line.indexOf(':');
                if (colon > 0) {
                    String k = line.substring(0, colon).trim();
                    String v = line.substring(colon + 1).trim();
                    reqHeaders.computeIfAbsent(k, kk -> new java.util.ArrayList<>()).add(v);
                    if (k.equalsIgnoreCase("Content-Length")) { try { contentLength = Integer.parseInt(v); } catch (NumberFormatException ignored) {} }
                    if (k.equalsIgnoreCase("Content-Type")) contentType = v;
                }
            }
            byte[] body = new byte[0];
            if (contentLength > 0) {
                char[] cbuf = new char[contentLength];
                int read = 0;
                while (read < contentLength) { int n = reader.read(cbuf, read, contentLength - read); if (n < 0) break; read += n; }
                body = new String(cbuf, 0, read).getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
            }
            SimpleExchange exchange = new SimpleExchange(method, path, query, reqHeaders, contentType, body, out, socket);
            try {
                if ("/ping".equals(path) && "GET".equals(method)) handleHealth(exchange);
                else if ("/info".equals(path) && "GET".equals(method)) handleGetDeviceInfo(exchange);
                else if ("/create".equals(path) && "POST".equals(method)) handleCreate(exchange);
                else if ("/backup".equals(path) && "POST".equals(method)) handleBackup(exchange);
                else if ("/restore".equals(path) && "POST".equals(method)) handleRestore(exchange);
                else if ("/download".equals(path) && "GET".equals(method)) handleDownload(exchange);
                else sendJson(exchange, 404, errJson("not_found", path));
            } catch (Exception e) {
                Log.e(TAG, "handle failed: " + method + " " + rawPath, e);
                try { sendJson(exchange, 500, errJson("internal", e.getMessage())); } catch (Exception ignored) {}
            } finally { exchange.close(); }
        } catch (Exception e) { Log.e(TAG, "handleSocket failed", e); try { socket.close(); } catch (IOException ignored) {} }
    }

    // ============ 1. GET /ping：探活 ============

    private void handleHealth(SimpleExchange exchange) throws Exception {
        SpoofConfig cfg = mService.getConfig();
        String profile = cfg.profileName != null ? cfg.profileName : "none";
        JSONObject resp = new JSONObject();
        resp.put("status", "ok");
        resp.put("profile", profile);
        sendJson(exchange, 200, resp.toString());
    }

    // ============ 2. GET /info：设备识别 ============

    /**
     * 返回设备识别信息，PC 端批量管理时用于识别具体设备。
     * 优先返回改机后的值（PC 端看到的是环境身份）。
     */
    private void handleGetDeviceInfo(SimpleExchange exchange) throws Exception {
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

    // ============ 3. POST /create：新建环境 ============

    /**
     * 接收从 param-server 拿到的完整环境信息，一次性应用到手机，新建一个环境。
     *
     * 请求体支持两种格式：
     *
     * 格式 A（扁平直传，推荐）：param-server 返回的 JSON 原样传入
     *   curl -X POST http://<device-ip>:8765/create -d '@params.json'
     *   {"ro.product.model":"Pixel 7","imei":"...","latitude":37.7749,...}
     *
     * 格式 B（结构化，需附加 keystore/sensor/locale 时用）：
     *   {
     *     "overrides": {"ro.product.model":"Pixel 7","imei":"...",...},
     *     "keystore": {"dump":true,"intercept":true},
     *     "sensor": {"enabled":true,"mode":"WALKING"},
     *     "locale": {"timezone":"America/Los_Angeles","language":"en","country":"US"}
     *   }
     *
     * action 字段（可选）：
     *   - "apply"（默认）：应用 overrides，新建环境
     *   - "reset"：清空所有覆盖，恢复真实参数（此时 overrides 等字段忽略）
     */
    private void handleCreate(SimpleExchange exchange) throws Exception {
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

        // 1. 应用改机参数（含经纬度）
        //    两种传参方式：
        //    A) 结构化：{"overrides":{...}, "keystore":{...}, "sensor":{...}}
        //    B) 扁平直传：{"ro.product.model":"Pixel 7","imei":"...",...}（param-server 原样）
        JSONObject overrides = req.optJSONObject("overrides");
        if (overrides == null) {
            // 扁平模式：整个 JSON 当 overrides，排除控制键
            overrides = new JSONObject();
            for (String k : req.keySet()) {
                if (!"action".equals(k) && !"keystore".equals(k)
                        && !"sensor".equals(k) && !"locale".equals(k)
                        && !"integrityLevel".equals(k) && !"gaid".equals(k)
                        && !"timezone".equals(k) && !"language".equals(k)
                        && !"locale_country".equals(k)) {
                    overrides.put(k, req.get(k));
                }
            }
        }
        int overrideCount = 0;
        if (overrides.length() > 0) {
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
                android.spoof.SpoofOverride.setMirror("persist.spoof.km_dump_keys",
                        keystore.optBoolean("dump") ? "1" : "0");
            }
            if (keystore.has("intercept")) {
                android.spoof.SpoofOverride.setMirror("persist.spoof.km_intercept_keys",
                        keystore.optBoolean("intercept") ? "1" : "0");
            }
            if (keystore.has("attestOverride")) {
                android.spoof.SpoofOverride.setMirror("persist.spoof.km_attest_override",
                        keystore.optBoolean("attestOverride") ? "1" : "0");
            }
        }

        // 3. 传感器模拟（可选）
        JSONObject sensor = req.optJSONObject("sensor");
        if (sensor != null) {
            if (sensor.has("enabled")) {
                android.spoof.SpoofOverride.setMirror("persist.spoof.sensor_enabled",
                        sensor.optBoolean("enabled") ? "1" : "0");
            }
            if (sensor.has("mode")) {
                String mode = sensor.optString("mode");
                if ("STILL".equals(mode) || "HANDHELD".equals(mode) || "WALKING".equals(mode)
                        || "TILTING".equals(mode) || "POCKET".equals(mode)) {
                    android.spoof.SpoofOverride.setMirror("persist.spoof.sensor_mode", mode);
                }
            }
        }

        // 4. 时区/语言/国家码（可选）
        //    来源优先级：扁平直传（param-server 自动派生）> locale 对象（手动配置）
        //    param-server 调用 mmdb 后返回 timezone/language/locale_country 三个扁平字段，
        //    与代理 IP / 坐标完全自洽，调用方零配置。
        String tz = req.optString("timezone", null);
        String lang = req.optString("language", null);
        String localeCountry = req.optString("locale_country", null);

        JSONObject locale = req.optJSONObject("locale");
        if (locale != null) {
            // 结构化 locale 对象（手动覆盖）
            if (tz == null || tz.isEmpty()) {
                tz = locale.optString("timezone", null);
            }
            if (lang == null || lang.isEmpty()) {
                lang = locale.optString("language", null);
            }
            if (localeCountry == null || localeCountry.isEmpty()) {
                localeCountry = locale.optString("country", null);
            }
        }
        if (tz != null && !tz.isEmpty()) {
            SystemProperties.set("persist.sys.timezone", tz);
        }
        if (lang != null && !lang.isEmpty()) {
            String tag = (localeCountry != null && !localeCountry.isEmpty())
                    ? lang + "-" + localeCountry : lang;
            SystemProperties.set("persist.sys.locale", tag);
        }

        // 5. Play Integrity 拦截（一个字段控制全部四层）
        // integrityLevel:
        //   0 = 关闭
        //   1 = 标准（①② binder + SDK hook），适合电商/社交
        //   2 = 增强（①②③ + Java 网络拦截），适合支付 App
        //   3 = 最大（①②③④ + native 网络拦截），适合加固支付 App（默认推荐）
        int integrityLevel = req.optInt("integrityLevel", 0);
        if (integrityLevel > 0 || req.has("integrityLevel")) {
            // 根据一个 level 自动设置所有子开关
            // level >= 1: 开启 ①② binder + SDK hook
            android.spoof.SpoofOverride.setMirror("persist.spoof.integrity_override",
                    integrityLevel >= 1 ? "1" : "0");
            // level >= 2: 开启 ③ Java 网络拦截
            android.spoof.SpoofOverride.setMirror("persist.spoof.integrity_net_intercept",
                    integrityLevel >= 2 ? "1" : "0");
            // level >= 3: 开启 ④ native 网络拦截
            boolean nativeOn = integrityLevel >= 3;
            android.spoof.SpoofOverride.setMirror("persist.spoof.integrity_native_intercept",
                    nativeOn ? "1" : "0");
            if (nativeOn) {
                try {
                    com.android.server.spoof.IntegrityNetInterceptor
                            .nativeInitNativeIntercept();
                    com.android.server.spoof.IntegrityNetInterceptor
                            .nativeRefreshState();
                } catch (UnsatisfiedLinkError e) {
                    // native 库未加载，跳过
                }
            }

            // level >= 2: 自动开启反 Hook 检测（应对 Adjust/Singular/Kochava 的 Xposed/Zygisk 检测）
            // 与 Patch 28 联动：隐藏 Magisk/Xposed/Zygisk 痕迹
            boolean antiHookOn = integrityLevel >= 2;
            android.spoof.SpoofOverride.setMirror("persist.spoof.anti_hook_enabled",
                    antiHookOn ? "1" : "0");
        }

        // 6. GAID 伪造（归因平台核心依赖：AppsFlyer/Adjust/Singular 等）
        //    param-server 生成 UUID v4 格式的 gaid，下发到设备后通过 property 持久化
        //    GaidSpoofHook 在 App 进程拦截 bindService，返回伪造 GAID
        String gaid = req.optString("gaid", null);
        if (gaid != null && !gaid.isEmpty()) {
            android.spoof.SpoofOverride.setMirror("persist.spoof.gaid_enabled", "1");
            android.spoof.SpoofOverride.setMirror("persist.spoof.gaid_id", gaid);
            // LAT (Limit Ad Tracking) 默认关闭，归因 SDK 才能拿到 ID
            android.spoof.SpoofOverride.setMirror("persist.spoof.gaid_lat", "0");
            Log.i(TAG, "GAID spoof enabled: " + gaid.substring(0, 8) + "-***");
        }

        JSONObject resp = new JSONObject();
        resp.put("ok", true);
        resp.put("action", "apply");
        resp.put("overrideCount", overrideCount);
        resp.put("keystore", keystore != null);
        resp.put("sensor", sensor != null);
        resp.put("locale", (locale != null)
                || (tz != null && !tz.isEmpty())
                || (lang != null && !lang.isEmpty()));
        resp.put("integrityLevel", integrityLevel);
        resp.put("gaid", gaid != null);
        sendJson(exchange, 200, resp.toString());
    }

    // ============ 4. POST /backup：备份当前环境 ============

    /**
     * 备份当前环境（身份 + App 数据 + KeyStore 密钥）到指定路径。
     * body: {"path":"/sdcard/master.spoofpkg","packages":["com.amazon.mShop.android.shopping"]}
     */
    private void handleBackup(SimpleExchange exchange) throws Exception {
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
        String actualPath = mService.lastBackupPath();
        resp.put("path", actualPath != null ? actualPath : path);
        resp.put("size", size);
        resp.put("packages", pkgs.size());
        sendJson(exchange, 200, resp.toString());
    }

    // ============ 5. POST /restore：上传并还原环境 ============

    /**
     * 上传备份文件并还原环境（身份 + App 数据 + KeyStore 密钥）。
     * 
     * 两种调用方式：
     * 
     * 方式 A（文件上传，推荐）：直接上传 .spoofpkg 文件
     *   curl -X POST http://<device-ip>:8765/restore -F "file=@master.spoofpkg"
     *   或 curl -X POST http://<device-ip>:8765/restore --data-binary @master.spoofpkg
     * 
     * 方式 B（指定路径，兼容旧版）：使用手机上已存在的文件
     *   {"path":"/sdcard/master.spoofpkg"}
     */
    private void handleRestore(SimpleExchange exchange) throws Exception {
        String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
        String path = SpoofManagerService.BACKUP_DIR + "/upload_"
                + System.currentTimeMillis() + ".spoofpkg";

        if (contentType != null && contentType.startsWith("multipart/form-data")) {
            path = saveMultipartFile(exchange, path);
            if (path == null) {
                sendJson(exchange, 400, errJson("bad_request", "file upload failed"));
                return;
            }
        } else if (contentType != null && (contentType.startsWith("application/octet-stream") 
                || contentType.startsWith("application/x-www-form-urlencoded"))) {
            byte[] body = readBodyBytes(exchange);
            if (body == null || body.length == 0) {
                sendJson(exchange, 400, errJson("bad_request", "empty body"));
                return;
            }
            java.io.FileOutputStream fos = new java.io.FileOutputStream(path);
            fos.write(body);
            fos.close();
        } else {
            JSONObject req = new JSONObject(readBody(exchange));
            String reqPath = req.optString("path", null);
            if (reqPath != null && !reqPath.isEmpty()) {
                path = reqPath;
            } else {
                sendJson(exchange, 400, errJson("bad_request", "path required or file upload required"));
                return;
            }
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

    /** 保存 multipart/form-data 上传的文件 */
    private String saveMultipartFile(SimpleExchange exchange, String destPath) throws Exception {
        String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
        String boundary = null;
        if (contentType != null) {
            int idx = contentType.indexOf("boundary=");
            if (idx >= 0) {
                boundary = "--" + contentType.substring(idx + 9);
            }
        }
        if (boundary == null) return null;

        byte[] body = readBodyBytes(exchange);
        String bodyStr = new String(body, StandardCharsets.UTF_8);
        int start = bodyStr.indexOf("filename=\"");
        if (start < 0) start = bodyStr.indexOf("filename='");
        if (start < 0) return null;
        start += 10;
        int end = bodyStr.indexOf("\"", start);
        if (end < 0) end = bodyStr.indexOf("'", start);
        if (end < 0) return null;

        int contentStart = bodyStr.indexOf("\r\n\r\n", end);
        if (contentStart < 0) contentStart = bodyStr.indexOf("\n\n", end);
        if (contentStart < 0) return null;
        contentStart += 4;

        int contentEnd = bodyStr.indexOf(boundary, contentStart);
        if (contentEnd < 0) return null;

        java.io.FileOutputStream fos = new java.io.FileOutputStream(destPath);
        fos.write(body, contentStart, contentEnd - contentStart);
        fos.close();
        return destPath;
    }

    /** 读取请求体为字节数组（最大 50MB） */
    private byte[] readBodyBytes(SimpleExchange exchange) throws Exception {
        InputStream is = exchange.getRequestBody();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        long total = 0;
        while ((n = is.read(buf)) > 0) {
            baos.write(buf, 0, n);
            total += n;
            if (total > 50 * 1024 * 1024) {
                throw new IOException("file too large (>50MB)");
            }
        }
        return baos.toByteArray();
    }

    // ============ 6. GET /download：下载备份文件 ============

    /**
     * 下载手机上的备份文件到 PC。
     * URL 参数：path=/sdcard/master.spoofpkg
     * 
     * 示例：curl http://<device-ip>:8765/download?path=/sdcard/master.spoofpkg -o master.spoofpkg
     */
    private void handleDownload(SimpleExchange exchange) throws Exception {
        String path = exchange.getRequestURI().getQuery();
        if (path == null || !path.startsWith("path=")) {
            sendJson(exchange, 400, errJson("bad_request", "path parameter required"));
            return;
        }
        path = path.substring(5);
        if (path.isEmpty()) {
            sendJson(exchange, 400, errJson("bad_request", "path parameter required"));
            return;
        }

        File f = new File(path);
        if (!f.exists()) {
            File fallback = new File(SpoofManagerService.BACKUP_DIR, f.getName());
            if (fallback.exists()) {
                f = fallback;
            } else {
                sendJson(exchange, 404, errJson("not_found", "file not found: " + path));
                return;
            }
        }

        java.io.FileInputStream fis = new java.io.FileInputStream(f);
        try {
            exchange.getResponseHeaders().set("Content-Type", "application/octet-stream");
            exchange.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"" + f.getName() + "\"");
            exchange.getResponseHeaders().set("Content-Length", String.valueOf(f.length()));
            exchange.sendResponseHeaders(200, f.length());
            java.io.OutputStream os = exchange.getResponseBody();
            byte[] buf = new byte[8192];
            int n;
            while ((n = fis.read(buf)) > 0) {
                os.write(buf, 0, n);
            }
            os.flush();
        } finally {
            fis.close();
        }
    }

    // ============ 工具方法 ============

    /** 读取请求体（最大 1MB 防止恶意大包） */
    private String readBody(SimpleExchange exchange) throws Exception {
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
    private void sendJson(SimpleExchange exchange, int code, String json) throws Exception {
        byte[] data = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        exchange.sendResponseHeaders(code, data.length);
        OutputStream os = exchange.getResponseBody();
        os.write(data);
        os.flush();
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

    private static class SimpleExchange {
        private final String method; private final String path; private final String query;
        private final java.util.Map<String, java.util.List<String>> reqHeaders; private final String contentType;
        private final byte[] body; private final java.io.OutputStream out; private final java.net.Socket socket;
        private final java.util.Map<String, String> respHeaders = new java.util.HashMap<>(); private boolean headersSent = false;
        SimpleExchange(String method, String path, String query, java.util.Map<String, java.util.List<String>> reqHeaders, String contentType, byte[] body, java.io.OutputStream out, java.net.Socket socket) {
            this.method=method; this.path=path; this.query=query; this.reqHeaders=reqHeaders; this.contentType=contentType; this.body=body; this.out=out; this.socket=socket;
        }
        String getRequestMethod() { return method; }
        java.net.URI getRequestURI() { try { return new java.net.URI(path + (query != null ? "?" + query : "")); } catch (Exception e) { return java.net.URI.create(path); } }
        Headers getRequestHeaders() { return new Headers(reqHeaders); }
        java.io.InputStream getRequestBody() { return new java.io.ByteArrayInputStream(body); }
        Headers getResponseHeaders() { return new Headers(respHeaders, true); }
        void sendResponseHeaders(int code, long length) throws Exception {
            if (headersSent) return; headersSent=true;
            String statusText = code==200?"OK":code==404?"Not Found":code==400?"Bad Request":code==500?"Internal Server Error":"OK";
            StringBuilder sb=new StringBuilder();
            sb.append("HTTP/1.1 ").append(code).append(" ").append(statusText).append("\r\n");
            for (java.util.Map.Entry<String,String> e: respHeaders.entrySet()) sb.append(e.getKey()).append(": ").append(e.getValue()).append("\r\n");
            sb.append("Content-Length: ").append(length).append("\r\n");
            sb.append("Connection: close\r\n\r\n");
            out.write(sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)); out.flush();
        }
        java.io.OutputStream getResponseBody() { return out; }
        void close() { try { socket.close(); } catch (IOException ignored) {} }
        byte[] getBodyBytes() { return body; }
        String getQuery() { return query; }
    }
    private static class Headers {
        private final java.util.Map<String, ?> map; private final java.util.Map<String, String> singleMap;
        Headers(java.util.Map<String, ?> map) { this.map=map; this.singleMap=null; }
        Headers(java.util.Map<String, String> singleMap, boolean isSingle) { this.map=null; this.singleMap=singleMap; }
        String getFirst(String key) {
            if (singleMap != null) { for (java.util.Map.Entry<String,String> e: singleMap.entrySet()) if (e.getKey().equalsIgnoreCase(key)) return e.getValue(); return null; }
            for (java.util.Map.Entry<String, ?> e: map.entrySet()) if (e.getKey().equalsIgnoreCase(key)) { Object v=e.getValue(); if (v instanceof java.util.List) { java.util.List<?> l=(java.util.List<?>)v; return l.isEmpty()?null:String.valueOf(l.get(0)); } return String.valueOf(v); } return null;
        }
        void set(String k, String v) { if (singleMap != null) singleMap.put(k,v); }
    }
}
