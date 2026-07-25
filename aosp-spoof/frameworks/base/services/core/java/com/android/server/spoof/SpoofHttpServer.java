// Copyright (C) 2026 The Android Open Source Project
//
// PC 端 HTTP 管理服务。由 SpoofManagerService 在 system_server 中启动，
// 监听 8765 端口提供 RESTful API。本类仅做生命周期包装，
// 实际路由分发由 SpoofApiHandler 承担。
//
// 目标 AOSP 路径: frameworks/base/services/core/java/com/android/server/spoof/SpoofHttpServer.java
//
// 配套：
//   - 路由实现见 SpoofApiHandler.java
//   - 集成点见 patches/16_SpoofHttpServer.md
//   - SELinux 见 system/sepolicy/private/spoof_server.te

package com.android.server.spoof;

import android.content.Context;
import android.util.Log;

/**
 * @hide
 *
 * 包装 SpoofApiHandler 的生命周期管理类。
 * 由 SpoofManagerService 在构造器中创建并调用 start()，
 * 在服务销毁时调用 stop() 释放端口。
 */
public final class SpoofHttpServer {

    private static final String TAG = "SpoofHttpServer";

    private final Context mContext;
    private final SpoofManagerService mService;
    private SpoofApiHandler mHandler;
    private boolean mRunning;

    public SpoofHttpServer(Context context, SpoofManagerService service) {
        mContext = context;
        mService = service;
    }

    /**
     * 启动 HTTP API 服务。已运行则跳过，保证幂等。
     * 在 SpoofManagerService 构造器末尾调用。
     */
    public synchronized void start() {
        if (mRunning) {
            Log.w(TAG, "start: already running, skip");
            return;
        }
        try {
            mHandler = new SpoofApiHandler(mService);
            mHandler.start();
            // 仅当 handler 真正绑定端口后才置位运行标志
            mRunning = true;
            Log.i(TAG, "HTTP management server started on port 8765");
        } catch (Throwable t) {
            // 启动失败不应影响主服务，仅记录日志
            Log.e(TAG, "start failed, HTTP API unavailable", t);
            mHandler = null;
            mRunning = false;
        }
    }

    /** 停止 HTTP API 服务并释放端口。在 SpoofManagerService 销毁时调用。 */
    public synchronized void stop() {
        if (mHandler != null) {
            try {
                mHandler.stop();
            } catch (Throwable t) {
                Log.w(TAG, "stop handler threw", t);
            }
            mHandler = null;
        }
        mRunning = false;
        Log.i(TAG, "HTTP management server stopped");
    }

    /** 是否正在运行（含端口绑定） */
    public boolean isRunning() {
        return mRunning;
    }
}
