// Copyright (C) 2026 The Android Open Source Project
//
// 自动登录助手。还原备份后监听目标 App 的 Activity 切换，在检测到登录页时
// 通过 uiautomator dump + input text 自动填充 email，加速跨设备重登流程。
//
// 仅自动填充 email 字段；密码 hash 跨设备无效（设备指纹 + KeyStore 绑定变化），
// 需用户配合完成验证码/重置流程。
//
// 监听方式：用 dumpsys window 轮询当前前台 Activity（比 am monitor 更轻量，
// 无需常驻子进程，且 system_server 已有 root 权限）。
//
// 目标 AOSP 路径: frameworks/base/services/core/java/com/android/server/spoof/AutoLoginHelper.java
//
// 集成点：SpoofManagerService.doRestore 末尾调用 autoFillAfterRestore(pkg, email)

package com.android.server.spoof;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** @hide */
public final class AutoLoginHelper {
    private static final String TAG = "AutoLoginHelper";

    // 默认等待登录页出现的超时（ms）
    private static final long DEFAULT_WAIT_MS = 60_000L;
    // 轮询间隔（ms）
    private static final long POLL_INTERVAL_MS = 1500L;

    // 各 App 的登录页 Activity（与 AccountExtractor 对应）
    private static final Map<String, String> LOGIN_ACTIVITIES = new HashMap<>();
    static {
        LOGIN_ACTIVITIES.put("com.amazon.mShop.android.shopping",
                "com.amazon.mShop.android.shopping.activity.SignInActivity");
        LOGIN_ACTIVITIES.put("com.walmart.android",
                "com.walmart.android.presentation.fragment.SignInFragment");
    }

    // uiautomator dump 文件
    private static final String DUMP_PATH = "/sdcard/window.xml";

    // 触发"继续"按钮匹配的文案（不区分大小写，按优先级排序）
    private static final String[] CONTINUE_TEXTS = {
            "continue", "continue shopping", "next", "sign in", "sign-in",
            "继续", "下一步", "登录",
    };

    private AutoLoginHelper() {}

    /**
     * 还原后自动填充 email。阻塞调用，最多等待 DEFAULT_WAIT_MS。
     * @return true 表示成功填充并点击了继续按钮
     */
    public static boolean autoFillAfterRestore(String pkg, String email) {
        return autoFillAfterRestore(pkg, email, DEFAULT_WAIT_MS);
    }

    public static boolean autoFillAfterRestore(String pkg, String email, long timeoutMs) {
        if (pkg == null || email == null || email.isEmpty()) {
            Log.w(TAG, "autoFill: invalid args pkg=" + pkg + " email=" + email);
            return false;
        }
        String activity = LOGIN_ACTIVITIES.get(pkg);
        if (activity == null) {
            Log.w(TAG, "autoFill: no login activity configured for " + pkg);
            return false;
        }
        Log.i(TAG, "autoFill start pkg=" + pkg + " activity=" + activity);

        // 1. 启动目标 App（若未在前台）
        execRoot("monkey -p " + pkg + " -c android.intent.category.LAUNCHER 1");

        // 2. 轮询检测登录页出现
        long deadline = System.currentTimeMillis() + timeoutMs;
        boolean detected = false;
        while (System.currentTimeMillis() < deadline) {
            String focused = getFocusedActivity();
            if (focused != null && focused.contains(activity)) {
                detected = true;
                break;
            }
            try { Thread.sleep(POLL_INTERVAL_MS); } catch (InterruptedException ignored) {}
        }
        if (!detected) {
            Log.w(TAG, "autoFill: login activity not detected within " + timeoutMs + "ms");
            return false;
        }

        // 3. dump UI 找 EditText
        String xml = dumpUiXml();
        if (xml == null) {
            Log.w(TAG, "autoFill: uiautomator dump failed");
            return false;
        }
        String editBounds = findFirstEditTextBounds(xml);
        if (editBounds == null) {
            Log.w(TAG, "autoFill: no EditText found in dump");
            return false;
        }

        // 4. 填充 email（点击 EditText 获得焦点后 input text）
        int[] center = parseCenter(editBounds);
        if (center == null) {
            Log.w(TAG, "autoFill: invalid EditText bounds " + editBounds);
            return false;
        }
        execRoot("input tap " + center[0] + " " + center[1]);
        try { Thread.sleep(300); } catch (InterruptedException ignored) {}
        execRoot("input text " + shellQuote(email));

        // 5. 触发继续按钮
        boolean clicked = clickContinueButton(xml);
        if (!clicked) {
            Log.w(TAG, "autoFill: continue button not found, user needs to tap manually");
        }
        Log.i(TAG, "autoFill done pkg=" + pkg + " clicked=" + clicked);
        return clicked;
    }

    /**
     * 返回需要用户手动操作的步骤 JSON，用于无 root 或自动填充失败的场景。
     * @return {"pkg":"...","steps":["..."],"note":"..."}
     */
    public static JSONObject getManualGuide(String pkg) {
        JSONObject o = new JSONObject();
        try {
            o.put("pkg", pkg);
            JSONArray steps = new JSONArray();
            steps.put("打开 App 后等待跳转到登录页");
            String activity = LOGIN_ACTIVITIES.get(pkg);
            if (activity != null) {
                steps.put("在登录页 email 输入框手动输入 email（目标 Activity: " + activity + "）");
            } else {
                steps.put("在登录页 email 输入框手动输入 email");
            }
            steps.put("点击「继续 / Continue」按钮");
            steps.put("按 App 提示完成验证码/短信验证（密码 hash 跨设备不可用）");
            o.put("steps", steps);
            o.put("note", "AutoLoginHelper 在 system_server 下可自动执行 input tap/text；"
                    + "若运行环境无 root 或 UI 自动化失败，则需用户手动完成上述步骤");
        } catch (Exception e) {
            Log.w(TAG, "getManualGuide failed: " + e.getMessage());
        }
        return o;
    }

    // ============ 内部实现 ============

    /** 通过 dumpsys window 读取当前前台 Activity；失败返回 null */
    private static String getFocusedActivity() {
        String out = execRootForOutput("dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'");
        if (out == null) return null;
        // 形如 mCurrentFocus=Window{... u0 com.amazon.mShop.android.shopping/.activity.SignInActivity}
        return out.trim();
    }

    /** uiautomator dump 到文件并读取 */
    private static String dumpUiXml() {
        // 清理旧 dump，避免读到上次残留
        new File(DUMP_PATH).delete();
        int rc = execRoot("uiautomator dump " + DUMP_PATH);
        if (rc != 0) {
            // 部分设备需要 --compressed
            execRoot("uiautomator dump --compressed " + DUMP_PATH);
        }
        File f = new File(DUMP_PATH);
        if (!f.exists() || f.length() == 0) return null;
        try {
            return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (Exception e) {
            Log.w(TAG, "read dump failed: " + e.getMessage());
            return null;
        }
    }

    /** 从 UI XML 中找第一个 EditText 的 bounds，返回 "x1,y1,x2,y2" 或 null */
    private static String findFirstEditTextBounds(String xml) {
        // 形如 <node class="android.widget.EditText" ... bounds="[x1,y1][x2,y2]" />
        Pattern p = Pattern.compile(
                "<node[^>]*class=\"android\\.widget\\.EditText\"[^>]*"
                        + "bounds=\"\\[(\\d+),(\\d+)\\]\\[(\\d+),(\\d+)\\]\"");
        Matcher m = p.matcher(xml);
        if (m.find()) {
            return m.group(1) + "," + m.group(2) + "," + m.group(3) + "," + m.group(4);
        }
        return null;
    }

    /** 查找"继续/Continue"按钮并点击，返回是否点击成功 */
    private static boolean clickContinueButton(String xml) {
        for (String text : CONTINUE_TEXTS) {
            Pattern p = Pattern.compile(
                    "<node[^>]*text=\"" + Pattern.quote(text) + "\"[^>]*"
                            + "bounds=\"\\[(\\d+),(\\d+)\\]\\[(\\d+),(\\d+)\\]\"",
                    Pattern.CASE_INSENSITIVE);
            Matcher m = p.matcher(xml);
            if (m.find()) {
                int cx = (Integer.parseInt(m.group(1)) + Integer.parseInt(m.group(3))) / 2;
                int cy = (Integer.parseInt(m.group(2)) + Integer.parseInt(m.group(4))) / 2;
                int rc = execRoot("input tap " + cx + " " + cy);
                return rc == 0;
            }
        }
        return false;
    }

    private static int[] parseCenter(String boundsCsv) {
        String[] parts = boundsCsv.split(",");
        if (parts.length != 4) return null;
        try {
            int x1 = Integer.parseInt(parts[0]);
            int y1 = Integer.parseInt(parts[1]);
            int x2 = Integer.parseInt(parts[2]);
            int y2 = Integer.parseInt(parts[3]);
            return new int[]{(x1 + x2) / 2, (y1 + y2) / 2};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String shellQuote(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    private static int execRoot(String cmd) {
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"sh", "-c", cmd});
            return p.waitFor();
        } catch (Exception e) {
            Log.e(TAG, "exec failed: " + cmd, e);
            return -1;
        }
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
}
