package com.collector.app;

import org.json.JSONObject;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * 将采集到的 Profile JSON 上传到 param-server。
 *
 * 端点：POST /api/v1/profiles/upload
 * 头：X-API-Key
 * 体：{"profileId": "...", "profile": { ...完整 Profile... }}
 */
public class ProfileUploader {

    public static final int CONNECT_TIMEOUT_MS = (int) TimeUnit.SECONDS.toMillis(10);
    public static final int READ_TIMEOUT_MS = (int) TimeUnit.SECONDS.toMillis(20);

    private final String serverUrl;
    private final String apiKey;

    public ProfileUploader(String serverUrl, String apiKey) {
        if (serverUrl == null || serverUrl.trim().isEmpty()) {
            throw new IllegalArgumentException("serverUrl 不能为空");
        }
        if (apiKey == null || apiKey.trim().isEmpty()) {
            throw new IllegalArgumentException("apiKey 不能为空");
        }
        // 规范化 URL：去末尾 /
        this.serverUrl = serverUrl.replaceAll("/+$", "");
        this.apiKey = apiKey;
    }

    /** 同步上传，返回服务端 JSON 响应字符串 */
    public UploadResult upload(JSONObject profile) throws Exception {
        String profileId = profile.optString("profileId", "");
        if (profileId.isEmpty()) {
            throw new IllegalArgumentException("profile 缺少 profileId");
        }

        JSONObject body = new JSONObject();
        body.put("profileId", profileId);
        body.put("profile", profile);

        byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);

        URL url = new URL(serverUrl + "/api/v1/profiles/upload");
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setDoOutput(true);
            conn.setDoInput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("X-API-Key", apiKey);
            conn.setRequestProperty("Accept", "application/json");

            try (OutputStream os = conn.getOutputStream()) {
                os.write(payload);
            }

            int code = conn.getResponseCode();
            String resp = readAll(code >= 400 ? conn.getErrorStream() : conn.getInputStream());

            return new UploadResult(code, resp);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** 测试连通性，调用 /api/v1/health */
    public boolean ping() {
        try {
            URL url = new URL(serverUrl + "/api/v1/health");
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            try {
                int code = conn.getResponseCode();
                return code == 200;
            } finally {
                conn.disconnect();
            }
        } catch (Exception e) {
            return false;
        }
    }

    private String readAll(java.io.InputStream is) throws Exception {
        if (is == null) return "";
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }

    /** 上传结果 */
    public static class UploadResult {
        public final int httpCode;
        public final String response;

        UploadResult(int httpCode, String response) {
            this.httpCode = httpCode;
            this.response = response;
        }

        public boolean ok() {
            return httpCode == 200;
        }
    }
}
