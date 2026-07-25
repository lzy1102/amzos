// Copyright (C) 2026 The Android Open Source Project
//
// SpoofManager 的封装。提供单例获取、异步执行、Toast 工具。
// 系统 App 通过此类访问改机服务（android.spoof.SpoofManager，@hide API）。
//
// 目标 AOSP 路径: packages/apps/SpoofManager/src/com/android/spoofmanager/SpoofHelper.java

package com.android.spoofmanager;

import android.content.Context;
import android.widget.Toast;

import android.spoof.SpoofManager;

import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** 改机服务访问封装。 */
final class SpoofHelper {

    private static volatile SpoofHelper sInstance;
    private final SpoofManager mSpoof;
    private final Executor mExecutor = Executors.newSingleThreadExecutor();

    private SpoofHelper(SpoofManager spoof) {
        mSpoof = spoof;
    }

    /** 获取单例。服务未运行时返回 null。 */
    static SpoofHelper get() {
        if (sInstance == null) {
            synchronized (SpoofHelper.class) {
                if (sInstance == null) {
                    SpoofManager mgr = SpoofManager.getInstance();
                    if (mgr == null) return null;
                    sInstance = new SpoofHelper(mgr);
                }
            }
        }
        return sInstance;
    }

    SpoofManager raw() {
        return mSpoof;
    }

    // ============ 异步操作 ============

    /** 后台执行改机操作，完成后回调（回调在主线程）。 */
    void runAsync(Runnable background, Runnable onMain) {
        mExecutor.execute(() -> {
            try {
                background.run();
            } catch (Exception ignored) {
            }
            if (onMain != null) {
                new android.os.Handler(android.os.Looper.getMainLooper()).post(onMain);
            }
        });
    }

    static void toast(Context ctx, String msg) {
        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show();
    }

    static void toast(Context ctx, int resId) {
        Toast.makeText(ctx, resId, Toast.LENGTH_LONG).show();
    }
}
