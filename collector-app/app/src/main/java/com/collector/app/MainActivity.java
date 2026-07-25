package com.collector.app;

import android.Manifest;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.text.method.ScrollingMovementMethod;
import android.view.View;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import com.collector.app.databinding.ActivityMainBinding;

/**
 * 真机参数采集 App 主界面。
 *
 * 支持三种触发方式：
 *  1. UI 点击「采集」按钮
 *  2. ADB 启动带参数：am start -n com.collector.app/.MainActivity --es server URL --es apikey KEY --ez auto true
 *  3. ADB 广播：见 CollectReceiver
 */
public class MainActivity extends AppCompatActivity {

    private static final String PREF = "collector_prefs";
    private static final String KEY_SERVER = "server";
    private static final String KEY_APIKEY = "apikey";

    private ActivityMainBinding binding;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private JSONObject lastProfile;

    private final ActivityResultLauncher<String[]> permLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), res -> {
                // 权限结果不影响采集流程，只是补齐运行时权限
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        // 恢复配置
        SharedPreferences sp = getSharedPreferences(PREF, MODE_PRIVATE);
        binding.etServer.setText(sp.getString(KEY_SERVER, ""));
        binding.etApikey.setText(sp.getString(KEY_APIKEY, ""));

        binding.tvLog.setMovementMethod(new ScrollingMovementMethod());

        // 保存配置
        binding.btnSaveConfig.setOnClickListener(v -> saveConfig());

        // 采集
        binding.btnCollect.setOnClickListener(v -> {
            requestRuntimePermissionsIfNeeded();
            runCollect(false);
        });

        // 上传
        binding.btnUpload.setOnClickListener(v -> runUpload());

        // 导出
        binding.btnSaveFile.setOnClickListener(v -> exportJson());

        // 检查连通性
        binding.btnPing.setOnClickListener(v -> runPing());

        // 处理 ADB 启动参数（自动模式）
        Intent intent = getIntent();
        boolean auto = intent.getBooleanExtra("auto", false);
        if (auto) {
            String server = intent.getStringExtra("server");
            String apikey = intent.getStringExtra("apikey");
            if (server != null) binding.etServer.setText(server);
            if (apikey != null) binding.etApikey.setText(apikey);
            logLine("检测到 ADB auto 模式，1 秒后自动采集...");
            ui.postDelayed(() -> runCollect(true), 1000);
        }
    }

    // ---------------- 业务 ----------------

    private void runCollect(boolean autoUploadAfter) {
        logLine("开始采集...");
        new Thread(() -> {
            DeviceCollector collector = new DeviceCollector(this, new DeviceCollector.LogSink() {
                @Override public void i(String t, String m) { ui(() -> logLine("[I] " + t + ": " + m)); }
                @Override public void w(String t, String m) { ui(() -> logLine("[W] " + t + ": " + m)); }
                @Override public void e(String t, String m, Throwable tr) { ui(() -> logLine("[E] " + t + ": " + m)); }
            });
            final JSONObject profile = collector.collect();
            lastProfile = profile;
            String profileId = profile.optString("profileId", "");
            ui(() -> {
                logLine("采集完成 ✓");
                logLine("  profileId: " + profileId);
                JSONObject buildObj = profile.optJSONObject("build");
                String brandModel = buildObj != null
                        ? (buildObj.optString("brand") + " " + buildObj.optString("model"))
                        : "未知";
                logLine("  机型: " + brandModel);
                binding.btnUpload.setEnabled(true);
                binding.btnSaveFile.setEnabled(true);
                if (autoUploadAfter) runUpload();
            });
        }).start();
    }

    private void runUpload() {
        if (lastProfile == null) {
            toast("请先采集");
            return;
        }
        String server = binding.etServer.getText().toString().trim();
        String apikey = binding.etApikey.getText().toString().trim();
        if (server.isEmpty() || apikey.isEmpty()) {
            toast("请填写服务器地址和 APIKey");
            return;
        }
        saveConfig();
        logLine("开始上传到 " + server);
        binding.btnUpload.setEnabled(false);

        new Thread(() -> {
            try {
                ProfileUploader uploader = new ProfileUploader(server, apikey);
                final ProfileUploader.UploadResult r = uploader.upload(lastProfile);
                ui(() -> {
                    binding.btnUpload.setEnabled(true);
                    logLine("上传结果 HTTP " + r.httpCode);
                    logLine("  响应: " + r.response);
                    if (r.ok()) {
                        toast("上传成功");
                        logLine("上传成功 ✓");
                    } else {
                        toast("上传失败 HTTP " + r.httpCode);
                    }
                });
            } catch (final Exception e) {
                ui(() -> {
                    binding.btnUpload.setEnabled(true);
                    logLine("上传异常: " + e.getMessage());
                    toast("上传异常: " + e.getMessage());
                });
            }
        }).start();
    }

    private void runPing() {
        String server = binding.etServer.getText().toString().trim();
        String apikey = binding.etApikey.getText().toString().trim();
        if (server.isEmpty()) { toast("请填写服务器地址"); return; }
        logLine("Ping " + server + " ...");
        new Thread(() -> {
            ProfileUploader uploader = new ProfileUploader(server, apikey.isEmpty() ? "ping" : apikey);
            final boolean ok = uploader.ping();
            ui(() -> logLine(ok ? "Ping 成功 ✓ 服务器可达" : "Ping 失败 ✗ 无法连接"));
        }).start();
    }

    private void exportJson() {
        if (lastProfile == null) { toast("请先采集"); return; }
        try {
            String brand = lastProfile.optJSONObject("build") != null
                    ? lastProfile.optJSONObject("build").optString("brand", "unknown") : "unknown";
            String model = lastProfile.optJSONObject("build") != null
                    ? lastProfile.optJSONObject("build").optString("model", "unknown") : "unknown";
            String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(new Date());

            // 优先存到公共 Download 目录（无需 SAF）
            File outDir = new File(Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS), "profiles");
            if (!outDir.exists() && !outDir.mkdirs()) {
                toast("创建目录失败，使用应用私有目录");
                outDir = new File(getFilesDir(), "profiles");
                outDir.mkdirs();
            }
            File outFile = new File(outDir, "profile_" + brand + "_" + model + "_" + ts + ".json");
            try (FileOutputStream fos = new FileOutputStream(outFile)) {
                fos.write(lastProfile.toString(2).getBytes(StandardCharsets.UTF_8));
            }
            logLine("已导出: " + outFile.getAbsolutePath());
            toast("已导出到 Download/profiles/");

            // 通知媒体扫描（让用户在文件管理器看到）
            Intent scan = new Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE);
            scan.setData(Uri.fromFile(outFile));
            sendBroadcast(scan);
        } catch (Exception e) {
            toast("导出失败: " + e.getMessage());
            logLine("导出失败: " + e.getMessage());
        }
    }

    // ---------------- 工具 ----------------

    private void saveConfig() {
        String server = binding.etServer.getText().toString().trim();
        String apikey = binding.etApikey.getText().toString().trim();
        getSharedPreferences(PREF, MODE_PRIVATE)
                .edit()
                .putString(KEY_SERVER, server)
                .putString(KEY_APIKEY, apikey)
                .apply();
        toast("配置已保存");
    }

    private void requestRuntimePermissionsIfNeeded() {
        // Android 6+ 需运行时申请位置权限以读 WiFi MAC；Android 12+ 需蓝牙权限
        java.util.List<String> need = new java.util.ArrayList<>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            if (!hasPerm(Manifest.permission.ACCESS_FINE_LOCATION)) need.add(Manifest.permission.ACCESS_FINE_LOCATION);
            if (!hasPerm(Manifest.permission.READ_PHONE_STATE)) need.add(Manifest.permission.READ_PHONE_STATE);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (!hasPerm(Manifest.permission.BLUETOOTH_CONNECT)) need.add(Manifest.permission.BLUETOOTH_CONNECT);
            if (!hasPerm(Manifest.permission.BLUETOOTH_SCAN)) need.add(Manifest.permission.BLUETOOTH_SCAN);
        }
        if (!need.isEmpty()) permLauncher.launch(need.toArray(new String[0]));
    }

    private boolean hasPerm(String p) {
        return ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED;
    }

    private void ui(Runnable r) { ui.post(r); }

    private void logLine(final String line) {
        ui(() -> {
            String now = new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date());
            String text = binding.tvLog.getText().toString();
            if (text.isEmpty()) {
                binding.tvLog.setText(now + "  " + line);
            } else {
                binding.tvLog.setText(text + "\n" + now + "  " + line);
            }
            // 自动滚到底
            binding.tvLog.post(() -> binding.tvLog.fullScroll(View.FOCUS_DOWN));
        });
    }

    private void toast(String msg) {
        ui(() -> Toast.makeText(this, msg, Toast.LENGTH_SHORT).show());
    }
}
