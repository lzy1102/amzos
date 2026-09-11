package com.amzos.verifier;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class MainActivity extends Activity implements SensorEventListener {

    private static final int REQ_PERMS = 100;
    private static final String[] PERMISSIONS = {
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.READ_PHONE_NUMBERS,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.BLUETOOTH_CONNECT,
    };

    private LinearLayout mContainer;
    private TextView mStatus;
    private final Map<String, TextView> mValueViews = new HashMap<>();
    private List<SpoofVerifier.Section> mSections;
    private SensorManager mSensorManager;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        mContainer = findViewById(R.id.container);
        mStatus = findViewById(R.id.tv_status);
        findViewById(R.id.btn_refresh).setOnClickListener(v -> refresh());
        findViewById(R.id.btn_copy).setOnClickListener(v -> copyJson());
        findViewById(R.id.btn_share).setOnClickListener(v -> shareJson());
        findViewById(R.id.btn_save).setOnClickListener(v -> saveJson());
        mSensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        requestMissingPermissions();
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        registerSensorListeners();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (mSensorManager != null) {
            mSensorManager.unregisterListener(this);
        }
    }

    private void requestMissingPermissions() {
        List<String> missing = new ArrayList<>();
        for (String permission : PERMISSIONS) {
            if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
                missing.add(permission);
            }
        }
        if (!missing.isEmpty()) {
            requestPermissions(missing.toArray(new String[0]), REQ_PERMS);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERMS) {
            refresh();
        }
    }

    private void refresh() {
        mSections = SpoofVerifier.collect(this);
        mValueViews.clear();
        mContainer.removeAllViews();
        SimpleDateFormat fmt = new SimpleDateFormat("HH:mm:ss", Locale.US);
        mStatus.setText(getString(R.string.status_collected, fmt.format(new Date())));
        for (SpoofVerifier.Section section : mSections) {
            addSection(section);
        }
        Log.i(SpoofVerifier.TAG, SpoofVerifier.toJson(mSections).toString());
        registerSensorListeners();
    }

    private void addSection(SpoofVerifier.Section section) {
        TextView header = new TextView(this);
        header.setText(section.title);
        header.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        header.setTypeface(Typeface.DEFAULT_BOLD);
        header.setTextColor(0xFF1565C0);
        header.setPadding(0, dp(14), 0, dp(2));
        mContainer.addView(header);

        for (SpoofVerifier.Row row : section.rows) {
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setPadding(dp(10), dp(8), dp(10), dp(8));

            TextView label = new TextView(this);
            label.setText(row.label);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            label.setTextColor(0xFF757575);
            item.addView(label);

            TextView value = new TextView(this);
            value.setText(TextUtils.isEmpty(row.value) ? getString(R.string.value_empty) : row.value);
            value.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            value.setTypeface(Typeface.MONOSPACE);
            value.setTextColor(0xFF212121);
            value.setTextIsSelectable(true);
            item.addView(value, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            mContainer.addView(item);
            mValueViews.put(row.key, value);
        }
    }

    private void registerSensorListeners() {
        if (mSensorManager == null) {
            return;
        }
        mSensorManager.unregisterListener(this);
        int[] types = {
                Sensor.TYPE_ACCELEROMETER,
                Sensor.TYPE_GYROSCOPE,
                Sensor.TYPE_MAGNETIC_FIELD,
        };
        for (int type : types) {
            Sensor sensor = mSensorManager.getDefaultSensor(type);
            if (sensor != null) {
                mSensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI);
            }
        }
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        String key;
        switch (event.sensor.getType()) {
            case Sensor.TYPE_ACCELEROMETER:
                key = "sensor.accel.live";
                break;
            case Sensor.TYPE_GYROSCOPE:
                key = "sensor.gyro.live";
                break;
            case Sensor.TYPE_MAGNETIC_FIELD:
                key = "sensor.mag.live";
                break;
            default:
                return;
        }
        TextView value = mValueViews.get(key);
        if (value != null && event.values.length >= 3) {
            value.setText(String.format(Locale.US, "%+.4f  %+.4f  %+.4f",
                    event.values[0], event.values[1], event.values[2]));
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }

    private String json() {
        List<SpoofVerifier.Section> sections =
                mSections != null ? mSections : SpoofVerifier.collect(this);
        return SpoofVerifier.toJson(sections).toString();
    }

    private void copyJson() {
        ClipboardManager manager = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        manager.setPrimaryClip(ClipData.newPlainText("spoof_verify", json()));
        Toast.makeText(this, R.string.toast_copied, Toast.LENGTH_SHORT).show();
    }

    private void shareJson() {
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_SUBJECT, getString(R.string.app_name));
        intent.putExtra(Intent.EXTRA_TEXT, json());
        startActivity(Intent.createChooser(intent, getString(R.string.btn_share)));
    }

    private void saveJson() {
        String name = "spoof_verify_"
                + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date())
                + ".json";
        try {
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            values.put(MediaStore.MediaColumns.MIME_TYPE, "application/json");
            values.put(MediaStore.MediaColumns.RELATIVE_PATH,
                    Environment.DIRECTORY_DOWNLOADS + "/spoof-verify");
            Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (uri == null) {
                throw new IllegalStateException("MediaStore insert failed");
            }
            try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                if (out == null) {
                    throw new IllegalStateException("openOutputStream failed");
                }
                out.write(json().getBytes(StandardCharsets.UTF_8));
            }
            Toast.makeText(this, getString(R.string.toast_saved, "Download/spoof-verify/" + name),
                    Toast.LENGTH_LONG).show();
        } catch (Throwable t) {
            Toast.makeText(this, getString(R.string.toast_save_failed, t.toString()),
                    Toast.LENGTH_LONG).show();
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
