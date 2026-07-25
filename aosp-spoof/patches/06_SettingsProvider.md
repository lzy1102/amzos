# 补丁 06：SettingsProvider ANDROID_ID 拦截

## 目标文件
`frameworks/base/services/core/java/com/android/server/providers/SettingsProvider.java`

## 定位
`Secure` 表的读取路径。`Settings.Secure.ANDROID_ID` 的值在 `SecureSettings` 的 `getSetting` 或 `lookupValue` 流程中返回。

## 修改

### 1. 添加 import
```java
import android.spoof.SpoofOverride;
import android.provider.Settings;
```

### 2. 在 Secure 表读取拦截

在 `SettingsProvider` 内部处理 `Secure` 类型请求时（`getTypeForTable` 返回 `SETTINGS_TYPE_SECURE` 的分支），对 `ANDROID_ID` key 拦截。

定位 `getSecureValue` 或统一的 `getSettingValue` 方法，加入：
```java
// 改机拦截：ANDROID_ID
if (Settings.Secure.ANDROID_ID.equals(name)) {
    String overridden = SpoofOverride.getOverride("persist.spoof.android_id");
    if (overridden != null) {
        return new Cursor... // 或直接返回缓存值
    }
}
```

由于 `SettingsProvider` 返回 `Cursor`，最简方案是在 `getSetting` 入口处：
```java
@Override
public Bundle call(String method, String name, Bundle args) {
    // 拦截 GET_secure 类型的 ANDROID_ID 查询
    if ("GET_secure".equals(method) && Settings.Secure.ANDROID_ID.equals(name)) {
        String overridden = SpoofOverride.getOverride("persist.spoof.android_id");
        if (overridden != null) {
            Bundle b = new Bundle(1);
            b.putString(Settings.NameValueTable.VALUE, overridden);
            return b;
        }
    }
    return super.call(method, name, args);
}
```

> 注：具体拦截点取决于 AOSP 版本的 SettingsProvider 实现。核心思路是：所有返回 `Settings.Secure.ANDROID_ID` 的路径前查 `SpoofOverride.getOverride("persist.spoof.android_id")`，命中则返回覆盖值。`persist.spoof.android_id` 由 `SpoofManagerService.applyOverridesLocked` 写入 SystemProperties 镜像，各进程可读。

## 原因
ANDROID_ID 是 App 识别设备最常用的标识符（`Settings.Secure.getString(getContentResolver(), Settings.Secure.ANDROID_ID)`）。拦截 SettingsProvider 保证所有 App 读取到改机值。
