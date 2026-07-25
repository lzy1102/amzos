// Copyright (C) 2026 The Android Open Source Project
//
// 改机管理 主界面。实现 7 项功能：
//   1. 参数总览（真实 vs 改机，高亮差异）
//   2. 手动编辑
//   3. 随机生成
//   4. 应用
//   5. 备份
//   6. 还原
//   7. 重置
//
// 目标 AOSP 路径: packages/apps/SpoofManager/src/com/android/spoofmanager/MainActivity.java

package com.android.spoofmanager;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import android.spoof.SpoofConfig;
import android.spoof.SpoofManager;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 改机管理主界面。 */
public class MainActivity extends Activity {

    private SpoofHelper mHelper;
    private boolean mServiceAvailable = false;

    // 状态卡片视图
    private TextView mTvProfile;
    private TextView mTvOverrides;
    private TextView mTvApplied;

    // 参数列表容器
    private LinearLayout mParamsContainer;

    // 编辑值缓存：key -> EditText（渲染时填充，应用时读取）
    private final Map<String, EditText> mEditors = new LinkedHashMap<>();
    // 真实值缓存：key -> 真实值（应用时对比）
    private final Map<String, String> mRealValues = new LinkedHashMap<>();

    private final SimpleDateFormat mDateFmt =
            new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        mTvProfile = findViewById(R.id.tv_profile);
        mTvOverrides = findViewById(R.id.tv_overrides);
        mTvApplied = findViewById(R.id.tv_applied);
        mParamsContainer = findViewById(R.id.params_container);

        // 获取改机服务
        mHelper = SpoofHelper.get();
        mServiceAvailable = (mHelper != null);

        // 绑定按钮
        findViewById(R.id.btn_apply).setOnClickListener(v -> onApplyClicked());
        findViewById(R.id.btn_random).setOnClickListener(v -> onRandomClicked());
        findViewById(R.id.btn_backup).setOnClickListener(v -> onBackupClicked());
        findViewById(R.id.btn_restore).setOnClickListener(v -> onRestoreClicked());
        findViewById(R.id.btn_reset).setOnClickListener(v -> onResetClicked());

        if (!mServiceAvailable) {
            SpoofHelper.toast(this, R.string.msg_service_unavailable);
            setButtonsEnabled(false);
        } else {
            refresh();
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.main, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_status) {
            showStatus();
            return true;
        } else if (id == R.id.action_profiles) {
            showProfiles();
            return true;
        } else if (id == R.id.action_about) {
            showAbout();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    // ============ 渲染参数列表 ============

    /** 重新加载配置并渲染参数行。 */
    private void refresh() {
        if (!mServiceAvailable) return;
        mEditors.clear();
        mRealValues.clear();
        mParamsContainer.removeAllViews();

        SpoofConfig cfg = mHelper.raw().getConfig();
        updateStatusCard(cfg);

        LayoutInflater inflater = getLayoutInflater();
        int lastGroup = -1;
        for (SpoofKeys.KeyDef def : SpoofKeys.listInGroupOrder()) {
            // 插入分组标题
            if (def.group != lastGroup) {
                lastGroup = def.group;
                TextView header = new TextView(this);
                header.setText(SpoofKeys.groupLabel(def.group));
                header.setTextColor(getResources().getColor(R.color.colorPrimary));
                header.setTextSize(13);
                header.setTypeface(header.getTypeface(), android.graphics.Typeface.BOLD);
                header.setPadding(4, 16, 4, 8);
                mParamsContainer.addView(header);
            }

            View row = inflater.inflate(R.layout.item_param, mParamsContainer, false);
            TextView tvLabel = row.findViewById(R.id.tv_label);
            TextView tvReal = row.findViewById(R.id.tv_real);
            TextView tvDiff = row.findViewById(R.id.tv_diff_mark);
            EditText etValue = row.findViewById(R.id.et_value);

            tvLabel.setText(def.label);

            // 真实值：优先 realSnapshot，其次 getRealValue
            String real = cfg.realSnapshot.get(def.key);
            if (real == null) {
                real = mHelper.raw().getRealValue(def.key);
            }
            if (TextUtils.isEmpty(real)) real = "（无）";
            mRealValues.put(def.key, real);
            tvReal.setText(getString(R.string.real_value, real));

            // 改机值：有覆盖填覆盖值，否则留空提示
            String overridden = cfg.overrides.get(def.key);
            if (overridden != null) {
                etValue.setText(overridden);
                // 差异标记
                tvDiff.setText("\u25CF"); // ●
                tvDiff.setVisibility(View.VISIBLE);
            } else {
                etValue.setText("");
                tvDiff.setVisibility(View.GONE);
            }

            // 缓存 EditText 便于应用时读取
            etValue.setTag(def.key);
            mEditors.put(def.key, etValue);

            mParamsContainer.addView(row);
        }
    }

    /** 更新顶部状态卡片。 */
    private void updateStatusCard(SpoofConfig cfg) {
        if (cfg == null) return;
        if (cfg.profileName != null && !cfg.profileName.isEmpty()) {
            mTvProfile.setText(getString(R.string.status_profile, cfg.profileName));
        } else {
            mTvProfile.setText(R.string.status_profile_manual);
        }
        mTvOverrides.setText(getString(R.string.status_overrides, cfg.overrides.size()));
        if (cfg.appliedAt > 0) {
            mTvApplied.setText(getString(R.string.status_applied,
                    mDateFmt.format(new Date(cfg.appliedAt))));
        } else {
            mTvApplied.setText(R.string.status_applied_never);
        }
    }

    // ============ 1. 应用 ============

    private void onApplyClicked() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.title_apply_confirm)
                .setMessage(R.string.msg_apply_confirm)
                .setPositiveButton(android.R.string.ok, (d, w) -> doApply())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void doApply() {
        // 收集编辑值（后台线程执行）
        final Map<String, String> edits = new LinkedHashMap<>();
        final List<String> toClear = new ArrayList<>();
        for (Map.Entry<String, EditText> e : mEditors.entrySet()) {
            String key = e.getKey();
            String val = e.getValue().getText().toString().trim();
            String real = mRealValues.get(key);
            if (!TextUtils.isEmpty(val) && !val.equals(real)) {
                edits.put(key, val);
            } else {
                toClear.add(key);
            }
        }

        final ProgressDialog pd = ProgressDialog.show(this, "", getString(R.string.loading), true);
        mHelper.runAsync(() -> {
            SpoofManager mgr = mHelper.raw();
            for (Map.Entry<String, String> e : edits.entrySet()) {
                mgr.setOverride(e.getKey(), e.getValue());
            }
            for (String k : toClear) {
                mgr.clearOverride(k);
            }
            mgr.apply(true);
        }, () -> {
            pd.dismiss();
            SpoofHelper.toast(this, R.string.msg_applied);
            refresh();
        });
    }

    // ============ 2. 随机生成 ============

    private void onRandomClicked() {
        final List<String> profiles = mHelper.raw().listProfiles();
        if (profiles.isEmpty()) {
            SpoofHelper.toast(this, "无可用机型指纹");
            return;
        }
        final String[] arr = profiles.toArray(new String[0]);
        new AlertDialog.Builder(this)
                .setTitle(R.string.title_select_profile)
                .setItems(arr, (d, which) -> {
                    final String profile = arr[which];
                    final ProgressDialog pd = ProgressDialog.show(this,
                            "", getString(R.string.loading), true);
                    final String[] resultHolder = new String[1];
                    mHelper.runAsync(() -> {
                        resultHolder[0] = mHelper.raw().randomGenerate(profile);
                    }, () -> {
                        pd.dismiss();
                        String chosen = resultHolder[0];
                        if (chosen != null) {
                            SpoofHelper.toast(this,
                                    getString(R.string.msg_random_generated, chosen));
                            refresh();
                        } else {
                            SpoofHelper.toast(this, R.string.msg_random_failed);
                        }
                    });
                })
                .show();
    }

    // ============ 3. 备份 ============

    private void onBackupClicked() {
        View view = getLayoutInflater().inflate(R.layout.dialog_packages, null);
        ListView lvPackages = view.findViewById(R.id.lv_packages);
        final EditText etPath = view.findViewById(R.id.et_path);
        etPath.setHint(R.string.hint_output_path);
        etPath.setText(getString(R.string.default_backup_path, System.currentTimeMillis()));

        // 加载已安装第三方 App
        final List<PackageInfo> packages = new ArrayList<>();
        PackageManager pm = getPackageManager();
        for (PackageInfo info : pm.getInstalledPackages(0)) {
            if ((info.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) == 0) {
                packages.add(info);
            }
        }
        final PackagePickerAdapter adapter =
                new PackagePickerAdapter(packages, getLayoutInflater());
        lvPackages.setAdapter(adapter);
        setupMultiChoice(lvPackages, adapter);

        new AlertDialog.Builder(this)
                .setTitle(R.string.title_backup)
                .setView(view)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    List<String> selected = adapter.getSelected();
                    String path = etPath.getText().toString().trim();
                    if (selected.isEmpty()) {
                        SpoofHelper.toast(this, R.string.msg_no_packages);
                        return;
                    }
                    if (TextUtils.isEmpty(path)) {
                        SpoofHelper.toast(this, R.string.msg_no_path);
                        return;
                    }
                    doBackup(path, selected);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** ListView 多选绑定。 */
    private void setupMultiChoice(ListView lv, PackagePickerAdapter adapter) {
        lv.setChoiceMode(ListView.CHOICE_MODE_MULTIPLE);
        lv.setOnItemClickListener((parent, view, position, id) -> {
            PackageInfo info = adapter.getItem(position);
            adapter.toggle(info.packageName);
            adapter.notifyDataSetChanged();
        });
    }

    private void doBackup(final String path, final List<String> pkgs) {
        final int pkgCount = pkgs.size();
        final ProgressDialog pd = ProgressDialog.show(this, "", getString(R.string.loading), true);
        mHelper.runAsync(() -> {
            final long size = mHelper.raw().backup(path, pkgs);
            runOnUiThread(() -> {
                pd.dismiss();
                if (size >= 0) {
                    SpoofHelper.toast(this,
                            getString(R.string.msg_backup_ok, path, size, pkgCount));
                } else {
                    SpoofHelper.toast(this, R.string.msg_backup_failed);
                }
            });
        }, null);
    }

    // ============ 4. 还原 ============

    private void onRestoreClicked() {
        View view = getLayoutInflater().inflate(R.layout.dialog_packages, null);
        ListView lvPackages = view.findViewById(R.id.lv_packages);
        lvPackages.setVisibility(View.GONE); // 还原不需要选包
        final EditText etPath = view.findViewById(R.id.et_path);
        etPath.setHint(R.string.hint_restore_path);
        etPath.setText(R.string.default_restore_path);

        new AlertDialog.Builder(this)
                .setTitle(R.string.title_restore)
                .setView(view)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    String path = etPath.getText().toString().trim();
                    if (TextUtils.isEmpty(path)) {
                        SpoofHelper.toast(this, R.string.msg_no_path);
                        return;
                    }
                    doRestore(path);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void doRestore(final String path) {
        final ProgressDialog pd = ProgressDialog.show(this, "", getString(R.string.loading), true);
        mHelper.runAsync(() -> {
            final boolean ok = mHelper.raw().restore(path);
            runOnUiThread(() -> {
                pd.dismiss();
                if (ok) {
                    SpoofHelper.toast(this, R.string.msg_restore_ok);
                    refresh();
                } else {
                    SpoofHelper.toast(this, R.string.msg_restore_failed);
                }
            });
        }, null);
    }

    // ============ 5. 重置 ============

    private void onResetClicked() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.title_reset_confirm)
                .setMessage(R.string.msg_reset_confirm)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    final ProgressDialog pd = ProgressDialog.show(this,
                            "", getString(R.string.loading), true);
                    mHelper.runAsync(() -> mHelper.raw().reset(), () -> {
                        pd.dismiss();
                        SpoofHelper.toast(this, R.string.msg_reset_done);
                        refresh();
                    });
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // ============ 菜单：状态 / 机型列表 / 关于 ============

    private void showStatus() {
        if (!mServiceAvailable) return;
        SpoofConfig cfg = mHelper.raw().getConfig();
        StringBuilder sb = new StringBuilder();
        sb.append("机型 Profile：").append(cfg.profileName != null ? cfg.profileName : "手动配置").append("\n");
        sb.append("覆盖项数：").append(cfg.overrides.size()).append("\n");
        sb.append("创建时间：").append(cfg.createdAt > 0
                ? mDateFmt.format(new Date(cfg.createdAt)) : "无").append("\n");
        sb.append("应用时间：").append(cfg.appliedAt > 0
                ? mDateFmt.format(new Date(cfg.appliedAt)) : "未应用");
        new AlertDialog.Builder(this)
                .setTitle(R.string.menu_status)
                .setMessage(sb.toString())
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private void showProfiles() {
        if (!mServiceAvailable) return;
        List<String> profiles = mHelper.raw().listProfiles();
        String[] arr = profiles.toArray(new String[0]);
        new AlertDialog.Builder(this)
                .setTitle(R.string.menu_profiles)
                .setItems(arr, null)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private void showAbout() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.menu_about)
                .setMessage("AOSP 改机管理系统\n改机 · 备份 · 还原\n\n日志：/persist/spoof/spoof.log")
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    // ============ 工具 ============

    private void setButtonsEnabled(boolean enabled) {
        findViewById(R.id.btn_apply).setEnabled(enabled);
        findViewById(R.id.btn_random).setEnabled(enabled);
        findViewById(R.id.btn_backup).setEnabled(enabled);
        findViewById(R.id.btn_restore).setEnabled(enabled);
        findViewById(R.id.btn_reset).setEnabled(enabled);
    }
}
