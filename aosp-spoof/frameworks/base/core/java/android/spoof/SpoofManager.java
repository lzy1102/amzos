// Copyright (C) 2026 The Android Open Source Project
//
// 对外 Manager 类。系统 App 与 cmd spoof 工具通过本类访问改机服务。
// 获取方式：
//   Context.getSystemService(Context.SPOOF_SERVICE)  (需在 Context 中注册)
//   或直接 ServiceManager.getService("spoof")
//
// 目标 AOSP 路径: frameworks/base/core/java/android/spoof/SpoofManager.java

package android.spoof;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresPermission;
import android.annotation.SystemService;
import android.content.Context;
import android.os.Bundle;
import android.os.RemoteException;
import android.os.ServiceManager;

import java.util.Collections;
import java.util.List;

/** @hide */
@SystemService(Context.SPOOF_SERVICE)
public final class SpoofManager {

    private static final String SERVICE_NAME = "spoof";

    private final ISpoofManager mService;

    /**
     * 通过 Binder 获取服务实例。服务未注册时返回 null。
     */
    @Nullable
    public static SpoofManager getInstance() {
        ISpoofManager svc = ISpoofManager.Stub.asInterface(
                ServiceManager.getService(SERVICE_NAME));
        return svc != null ? new SpoofManager(svc) : null;
    }

    /** @hide */
    public SpoofManager(@NonNull ISpoofManager service) {
        mService = service;
    }

    @Nullable
    public SpoofConfig getConfig() {
        try {
            return mService.getConfig();
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    @RequiresPermission(android.Manifest.permission.MANAGE_SPOOF)
    public void setConfig(@NonNull Bundle overrides) {
        try {
            mService.setConfig(overrides);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    @RequiresPermission(android.Manifest.permission.MANAGE_SPOOF)
    public void setOverride(@NonNull String key, @Nullable String value) {
        try {
            mService.setOverride(key, value);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    @RequiresPermission(android.Manifest.permission.MANAGE_SPOOF)
    public void clearOverride(@NonNull String key) {
        try {
            mService.clearOverride(key);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * 应用当前配置并持久化。
     * @param persist 是否写入 /persist/spoof/spoof_config.json
     * @return true 表示已生效（部分属性需重启才完全生效）
     */
    @RequiresPermission(android.Manifest.permission.MANAGE_SPOOF)
    public boolean apply(boolean persist) {
        try {
            return mService.apply(persist);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    @RequiresPermission(android.Manifest.permission.MANAGE_SPOOF)
    @Nullable
    public String randomGenerate(@Nullable String profile) {
        try {
            return mService.randomGenerate(profile);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    @RequiresPermission(android.Manifest.permission.MANAGE_SPOOF)
    public void reset() {
        try {
            mService.reset();
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    @RequiresPermission(android.Manifest.permission.MANAGE_SPOOF)
    public long backup(@NonNull String path, @NonNull List<String> pkgs) {
        try {
            return mService.backup(path, pkgs);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    @RequiresPermission(android.Manifest.permission.MANAGE_SPOOF)
    public boolean restore(@NonNull String path) {
        try {
            return mService.restore(path);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    @NonNull
    public List<String> listProfiles() {
        try {
            List<String> r = mService.listProfiles();
            return r != null ? r : Collections.emptyList();
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    @Nullable
    public String getRealValue(@NonNull String key) {
        try {
            return mService.getRealValue(key);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }
}
