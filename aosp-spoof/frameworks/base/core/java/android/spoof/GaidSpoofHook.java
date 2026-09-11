// Copyright (C) 2026 The Android Open Source Project
//
// GAID（Google Advertising ID）伪造 Hook。
// 运行在 App 进程（framework 层），拦截 ContextImpl.bindServiceCommon() 中的 GAID 服务绑定。
//
// 原理：
//   App → AdvertisingIdClient.getAdvertisingIdInfo(context)
//       → context.bindService(Intent("com.google.android.gms.ads.identifier.service.START"))
//       → onServiceConnected(IBinder)
//       → IAdvertisingIdService.getId() / isLimitAdTrackingEnabled()
//
// 拦截点：
//   ContextImpl.bindServiceCommon() 调用本类的 maybeIntercept()，
//   若命中 GAID 服务 + persist.spoof.gaid_enabled=1：
//     - 不真实绑定 GMS
//     - 异步回调 ServiceConnection.onServiceConnected(FakeGaidBinder)
//     - FakeGaidBinder.transact() 拦截 getId()/isLimitAdTrackingEnabled() 返回伪造值
//
// 优势：
//   - 不需要 GMS 真实在场（适合无 GMS 的 AOSP）
//   - 不需要逆向 GMS 内部 AIDL
//   - 跨进程通用（framework 层修改覆盖所有 App）
//
// 目标 AOSP 路径: frameworks/base/core/java/android/spoof/GaidSpoofHook.java

package android.spoof;

import android.os.Handler;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Looper;
import android.os.Parcel;
import android.os.SystemProperties;
import android.util.Log;

import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;

import java.io.FileDescriptor;

/** @hide */
public final class GaidSpoofHook {

    private static final String TAG = "GaidSpoofHook";

    // GMS 内部 GAID 服务的 action（AdvertisingIdClient 写死）
    public static final String GAID_SERVICE_ACTION =
            "com.google.android.gms.ads.identifier.service.START";

    // 控制 property（由 SpoofApiHandler /create 设置）
    private static final String PROP_GAID_ENABLED = "persist.spoof.gaid_enabled";
    private static final String PROP_GAID_ID      = "persist.spoof.gaid_id";
    private static final String PROP_GAID_LAT     = "persist.spoof.gaid_lat";  // Limit Ad Tracking
    private static final String PROP_GAID_PKG     = "persist.spoof.gaid_pkg";  // 限制只对指定包拦截，空=全部

    private GaidSpoofHook() {}

    /** 是否启用 GAID 伪造 */
    public static boolean isEnabled() {
        return "1".equals(SystemProperties.get(PROP_GAID_ENABLED));
    }

    /**
     * 在 ContextImpl.bindServiceCommon() 入口处调用。
     * 命中 GAID 服务且启用伪造时，异步回调 ServiceConnection 并返回 true（跳过真实 bind）。
     * 否则返回 false，走原逻辑。
     *
     * @param service 要绑定的 Intent
     * @param conn    调用方传入的 ServiceConnection
     * @param handler 调用方指定的 Handler（可能为 null）
     * @return true=已拦截，false=放行
     */
    public static boolean maybeIntercept(Intent service, ServiceConnection conn, Handler handler) {
        if (conn == null || service == null) return false;
        if (!isEnabled()) return false;

        String action = service.getAction();
        if (!GAID_SERVICE_ACTION.equals(action)) return false;

        String gaid = SystemProperties.get(PROP_GAID_ID);
        if (gaid == null || gaid.isEmpty()) {
            Log.w(TAG, "gaid_enabled=1 but gaid_id empty, fallback to real bind");
            return false;
        }

        // 可选：限定包名（多环境下避免误伤其他 App）
        String restrictPkg = SystemProperties.get(PROP_GAID_PKG);
        if (restrictPkg != null && !restrictPkg.isEmpty()) {
            // 当前调用方包名需要由 ContextImpl 传入，这里简化处理：不限制
            // 如需限制，可在 ContextImpl 调用时传入 mPackageInfo.getPackageName()
        }

        boolean lat = "1".equals(SystemProperties.get(PROP_GAID_LAT));
        IBinder fakeBinder = new FakeGaidBinder(gaid, lat);
        ComponentName cn = new ComponentName(
                "com.google.android.gms",
                "com.google.android.gms.ads.identifier.service.GaidService");

        Handler h = handler != null ? handler : new Handler(Looper.getMainLooper());
        h.post(() -> {
            try {
                conn.onServiceConnected(cn, fakeBinder);
                Log.i(TAG, "intercepted GAID bind, gaid=" + maskGaid(gaid));
            } catch (Throwable t) {
                Log.e(TAG, "onServiceConnected callback failed", t);
            }
        });
        return true;
    }

    /** 日志中打码 GAID，保留前 8 位 */
    private static String maskGaid(String gaid) {
        if (gaid == null || gaid.length() < 8) return "***";
        return gaid.substring(0, 8) + "-***";
    }

    /**
     * 伪造的 GAID Binder。
     *
     * GMS 内部 IAdvertisingIdService 的 AIDL（反编译得到的约定）：
     *   FIRST_CALL_TRANSACTION + 0 = String getId()
     *   FIRST_CALL_TRANSACTION + 1 = boolean isLimitAdTrackingEnabled()
     *   (部分版本还有 +2 =.setTagForAllUnderProfile 等，归因 SDK 不调用)
     *
     * 这里直接重写 transact()，不依赖具体 AIDL Stub 类。
     */
    static final class FakeGaidBinder implements IBinder {

        private final String mGaid;
        private final boolean mLat;

        FakeGaidBinder(String gaid, boolean lat) {
            mGaid = gaid;
            mLat = lat;
        }

        @Override
        public boolean transact(int code, Parcel data, Parcel reply, int flags) {
            try {
                // GMS IAdvertisingIdService 约定：
                //   FIRST_CALL_TRANSACTION   = getId() → reply: String
                //   FIRST_CALL_TRANSACTION+1 = isLimitAdTrackingEnabled() → reply: boolean(int)
                if (code == IBinder.FIRST_CALL_TRANSACTION) {
                    reply.writeNoException();
                    reply.writeString(mGaid);
                    return true;
                }
                if (code == IBinder.FIRST_CALL_TRANSACTION + 1) {
                    reply.writeNoException();
                    reply.writeInt(mLat ? 1 : 0);
                    return true;
                }
                // 其他 code 不处理，让调用方走默认异常路径
                return false;
            } catch (Exception e) {
                Log.e(TAG, "FakeGaidBinder.transact failed", e);
                return false;
            }
        }

        // ============ IBinder 其余方法（默认实现） ============

        @Override public String getInterfaceDescriptor() {
            // 与 GMS 内部 descriptor 保持一致（反编译结果）
            return "com.google.android.gms.ads.identifier.internal.IAdvertisingIdService";
        }
        @Override public boolean pingBinder() { return true; }
        @Override public boolean isBinderAlive() { return true; }
        @Override public IInterface queryLocalInterface(String descriptor) { return null; }
        @Override public void dump(FileDescriptor fd, String[] args) {}
        @Override public void dumpAsync(FileDescriptor fd, String[] args) {}
        @Override public void linkToDeath(DeathRecipient recipient, int flags) {}
        @Override public boolean unlinkToDeath(DeathRecipient recipient, int flags) { return false; }
        @Override
        public void shellCommand(java.io.FileDescriptor in,
                java.io.FileDescriptor out, java.io.FileDescriptor err,
                String[] args, android.os.ShellCallback callback,
                android.os.ResultReceiver resultReceiver) {
            // GAID 伪造 binder 不响应 shell 命令
            if (resultReceiver != null) resultReceiver.send(0, null);
        }
    }
}
