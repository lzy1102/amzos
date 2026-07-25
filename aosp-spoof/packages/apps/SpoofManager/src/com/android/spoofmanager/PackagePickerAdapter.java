// Copyright (C) 2026 The Android Open Source Project
//
// 已安装包列表适配器（多选）。用于备份对话框选择要备份的 App。
//
// 目标 AOSP 路径: packages/apps/SpoofManager/src/com/android/spoofmanager/PackagePickerAdapter.java

package com.android.spoofmanager;

import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 包列表多选适配器。 */
final class PackagePickerAdapter extends ArrayAdapter<PackageInfo> {

    private final Set<String> mSelected = new HashSet<>();
    private final LayoutInflater mInflater;

    PackagePickerAdapter(List<PackageInfo> packages, LayoutInflater inflater) {
        super(inflater.getContext(), 0, packages);
        mInflater = inflater;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        if (convertView == null) {
            convertView = mInflater.inflate(
                    android.R.layout.simple_list_item_multiple_choice, parent, false);
        }
        PackageInfo info = getItem(position);
        TextView tv = convertView.findViewById(android.R.id.text1);
        // 显示 App 标签 + 包名
        PackageManager pm = getContext().getPackageManager();
        String label;
        try {
            label = pm.getApplicationLabel(info.applicationInfo).toString();
        } catch (Exception e) {
            label = info.packageName;
        }
        tv.setText(label + "\n" + info.packageName);
        // 多选状态
        tv.setLines(2);
        tv.setTextSize(13);
        // 选中状态由 ListView.CHOICE_MODE_MULTIPLE 管理，这里只显示
        boolean checked = mSelected.contains(info.packageName);
        tv.setCompoundDrawablesWithIntrinsicBounds(0, 0,
                checked ? android.R.drawable.checkbox_on_background
                        : android.R.drawable.checkbox_off_background, 0);
        return convertView;
    }

    void toggle(String pkg) {
        if (mSelected.contains(pkg)) {
            mSelected.remove(pkg);
        } else {
            mSelected.add(pkg);
        }
    }

    boolean isSelected(String pkg) {
        return mSelected.contains(pkg);
    }

    java.util.List<String> getSelected() {
        return new java.util.ArrayList<>(mSelected);
    }
}
