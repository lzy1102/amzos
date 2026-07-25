// Copyright (C) 2026 The Android Open Source Project
//
// 账号提取器。在备份阶段从目标 App 数据库读取已登录账号的 email（明文）与
// 密码 hash（如有），写入 .spoofpkg 的 manifest v2.accounts 字段，供跨设备
// 还原后由 AutoLoginHelper 自动填充加速重登。
//
// 运行在 system_server，依赖 root 权限执行 sqlite3 命令读取 App 私有数据库。
// 设计原则：失败返回 null，不抛异常——备份流程不应被单个 App 提取失败中断。
//
// 目标 AOSP 路径: frameworks/base/services/core/java/com/android/server/spoof/AccountExtractor.java
//
// 集成点：SpoofManagerService.doBackup 末尾调用 extractAll(pkgs) 收集账号信息。

package com.android.server.spoof;

import android.util.Log;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** @hide */
public final class AccountExtractor {
    private static final String TAG = "AccountExtractor";

    // sqlite3 二进制可能位于两个位置（部分设备 /system/xbin 才有）
    private static final String[] SQLITE3_CANDIDATES = {
            "/system/bin/sqlite3",
            "/system/xbin/sqlite3",
    };

    // email 正则（简单校验，过滤 DB 中的脏数据/NULL 字面量）
    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$");

    // 各 App 的提取配置：dbPath / table / email 列 / source 标签
    private static final Map<String, Extractor> EXTRACTORS = new HashMap<>();
    static {
        EXTRACTORS.put("com.amazon.mShop.android.shopping", new Extractor(
                "/data/data/com.amazon.mShop.android.shopping/databases/identity.db",
                "user_identity", "email", "amazon_identity_db"));
        EXTRACTORS.put("com.walmart.android", new Extractor(
                "/data/data/com.walmart.android/databases/walmart.db",
                "user_credentials", "email", "walmart_credentials_db"));
    }

    // 通用 fallback：常见 DB 文件名列表（按命中概率排序）
    private static final String[] FALLBACK_DB_NAMES = {
            "identity.db", "user.db", "users.db", "accounts.db",
            "login.db", "credentials.db", "walmart.db",
    };

    private AccountExtractor() {}

    /**
     * 批量提取。返回 Map<pkg, accountJson>，提取失败的 pkg 不出现在结果中。
     * 保留 pkgs 顺序使用 LinkedHashMap。
     */
    public static Map<String, JSONObject> extractAll(List<String> pkgs) {
        Map<String, JSONObject> result = new LinkedHashMap<>();
        if (pkgs == null) return result;
        String sqlite3 = findSqlite3();
        if (sqlite3 == null) {
            Log.w(TAG, "sqlite3 binary not found, extraction aborted");
            return result;
        }
        for (String pkg : pkgs) {
            JSONObject acct = extract(pkg, sqlite3);
            if (acct != null) {
                result.put(pkg, acct);
            }
        }
        return result;
    }

    /** 提取单个 App 的账号信息；失败返回 null，不抛异常 */
    public static JSONObject extract(String pkg) {
        String sqlite3 = findSqlite3();
        if (sqlite3 == null) {
            Log.w(TAG, "sqlite3 binary not found");
            return null;
        }
        return extract(pkg, sqlite3);
    }

    private static JSONObject extract(String pkg, String sqlite3) {
        if (pkg == null || pkg.isEmpty()) return null;
        try {
            Extractor ex = EXTRACTORS.get(pkg);
            JSONObject acct = null;
            if (ex != null) {
                acct = tryExtract(pkg, ex, sqlite3);
            }
            if (acct == null) {
                // 通用 fallback：遍历常见 DB 找含 email 字段的表
                acct = extractFallback(pkg, sqlite3);
            }
            return acct;
        } catch (Throwable t) {
            // 任何异常都吞掉——备份不应该被提取失败中断
            Log.w(TAG, "extract failed for " + pkg + ": " + t.getMessage());
            return null;
        }
    }

    /** 按已知配置提取；DB 文件不存在或查询失败返回 null */
    private static JSONObject tryExtract(String pkg, Extractor ex, String sqlite3) {
        if (!fileExists(ex.dbPath)) return null;
        String sql = "SELECT " + ex.column + " FROM " + ex.table + " LIMIT 1;";
        String raw = execRootForOutput(sqlite3 + " " + shellQuote(ex.dbPath)
                + " " + shellQuote(sql));
        if (raw == null) return null;
        String email = pickFirstEmail(raw);
        if (email == null) return null;
        return buildAccount(pkg, email, ex.source);
    }

    /** 通用 fallback：遍历常见 DB 文件，对每个 DB 列出表，找含 email 列的表 */
    private static JSONObject extractFallback(String pkg, String sqlite3) {
        String dbDir = "/data/data/" + pkg + "/databases";
        for (String dbName : FALLBACK_DB_NAMES) {
            String dbPath = dbDir + "/" + dbName;
            if (!fileExists(dbPath)) continue;
            String tables = execRootForOutput(sqlite3 + " " + shellQuote(dbPath)
                    + " " + shellQuote(".tables"));
            if (tables == null) continue;
            for (String tbl : tables.split("\\s+")) {
                if (tbl.isEmpty()) continue;
                String schema = execRootForOutput(sqlite3 + " " + shellQuote(dbPath)
                        + " " + shellQuote(".schema " + tbl));
                if (schema == null) continue;
                if (!schema.toLowerCase().contains("email")) continue;
                String sql = "SELECT email FROM " + tbl + " LIMIT 1;";
                String raw = execRootForOutput(sqlite3 + " " + shellQuote(dbPath)
                        + " " + shellQuote(sql));
                if (raw == null) continue;
                String email = pickFirstEmail(raw);
                if (email != null) {
                    return buildAccount(pkg, email, "fallback_" + dbName + "_" + tbl);
                }
            }
        }
        return null;
    }

    private static JSONObject buildAccount(String pkg, String email, String source) {
        JSONObject o = new JSONObject();
        try {
            o.put("pkg", pkg);
            o.put("email", email);
            o.put("extractedAt", System.currentTimeMillis());
            o.put("source", source);
        } catch (Exception e) {
            Log.w(TAG, "buildAccount failed: " + e.getMessage());
            return null;
        }
        return o;
    }

    /** 从 sqlite3 输出中提取第一个合法 email（输出可能含表头/分隔符/引号包裹） */
    private static String pickFirstEmail(String raw) {
        if (raw == null) return null;
        for (String line : raw.split("\\r?\\n")) {
            String s = line.trim();
            if (s.isEmpty() || s.equalsIgnoreCase("email")) continue;
            // 处理可能存在的引号包裹（sqlite3 默认对含特殊字符的字段加引号）
            if (s.startsWith("\"") && s.endsWith("\"") && s.length() >= 2) {
                s = s.substring(1, s.length() - 1);
            }
            if (EMAIL_PATTERN.matcher(s).matches()) return s;
        }
        return null;
    }

    private static String findSqlite3() {
        for (String p : SQLITE3_CANDIDATES) {
            if (fileExists(p)) return p;
        }
        return null;
    }

    private static boolean fileExists(String path) {
        return new File(path).exists();
    }

    private static String shellQuote(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    /** 执行 root 命令并捕获 stdout；失败或非零退出码返回 null */
    private static String execRootForOutput(String cmd) {
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"sh", "-c", cmd});
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            try (InputStream is = p.getInputStream()) {
                while ((n = is.read(buf)) > 0) out.write(buf, 0, n);
            }
            // 丢弃 stderr，避免子进程因 PIPE 满而阻塞
            try (InputStream es = p.getErrorStream()) {
                while (es.read(buf) > 0) { /* discard */ }
            }
            int rc = p.waitFor();
            if (rc != 0) return null;
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            Log.w(TAG, "exec failed: " + cmd + " - " + e.getMessage());
            return null;
        }
    }

    /** 单 App 提取配置 */
    private static final class Extractor {
        final String dbPath;
        final String table;
        final String column;
        final String source;
        Extractor(String dbPath, String table, String column, String source) {
            this.dbPath = dbPath;
            this.table = table;
            this.column = column;
            this.source = source;
        }
    }
}
