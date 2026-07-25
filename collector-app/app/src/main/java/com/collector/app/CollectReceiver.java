package com.collector.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.text.TextUtils;
import android.util.Log;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 接收 ADB 广播触发无界面采集：
 *
 *   adb shell am broadcast -a com.collector.app.COLLECT \
 *       --es server "http://192.168.5.10:8000" \
 *       --es apikey "your-secret-key" \
 *       --ez upload "true"
 *
 * 默认行为：仅采集并写入 /sdcard/Download/profiles/profile_<brand>_<model>.json
 * 若 --ez upload true，则同时上传到 param-server
 */
public class CollectReceiver extends BroadcastReceiver {

    private static final String TAG = "CollectReceiver";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!"com.collector.app.COLLECT".equals(intent.getAction())) return;

        final String server = intent.getStringExtra("server");
        final String apikey = intent.getStringExtra("apikey");
        final boolean upload = intent.getBooleanExtra("upload", false);

        Log.i(TAG, "收到广播：server=" + server + " upload=" + upload);

        // 后台线程执行，避免 ANR
        new Thread(() -> doCollect(context.getApplicationContext(), server, apikey, upload)).start();
    }

    private void doCollect(Context ctx, String server, String apikey, boolean upload) {
        try {
            DeviceCollector collector = new DeviceCollector(ctx, new DeviceCollector.LogSink() {
                @Override public void i(String t, String m) { Log.i(t, m); }
                @Override public void w(String t, String m) { Log.w(t, m); }
                @Override public void e(String t, String m, Throwable tr) { Log.e(t, m, tr); }
            });

            JSONObject profile = collector.collect();
            String profileId = profile.optString("profileId", "unknown_" + System.currentTimeMillis());
            String brand = profile.optJSONObject("build") != null
                    ? profile.optJSONObject("build").optString("brand", "unknown") : "unknown";
            String model = profile.optJSONObject("build") != null
                    ? profile.optJSONObject("build").optString("model", "unknown") : "unknown";

            // 1. 落盘到 /sdcard/Download/profiles/
            File outDir = new File(android.os.Environment.getExternalStoragePublicDirectory(
                    android.os.Environment.DIRECTORY_DOWNLOADS), "profiles");
            if (!outDir.exists()) outDir.mkdirs();
            String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(new Date());
            File outFile = new File(outDir, "profile_" + brand + "_" + model + "_" + ts + ".json");
            try (FileOutputStream fos = new FileOutputStream(outFile)) {
                fos.write(profile.toString(2).getBytes(StandardCharsets.UTF_8));
            }
            Log.i(TAG, "已保存 JSON: " + outFile.getAbsolutePath());

            // 2. 上传
            if (upload && !TextUtils.isEmpty(server) && !TextUtils.isEmpty(apikey)) {
                ProfileUploader uploader = new ProfileUploader(server, apikey);
                ProfileUploader.UploadResult r = uploader.upload(profile);
                Log.i(TAG, "上传结果 code=" + r.httpCode + " resp=" + r.response);
            } else if (upload) {
                Log.w(TAG, "upload=true 但未提供 server/apikey，跳过上传");
            }
        } catch (Exception e) {
            Log.e(TAG, "采集失败: " + e.getMessage(), e);
        }
    }
}
