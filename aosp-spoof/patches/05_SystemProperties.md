# 补丁 05：SystemProperties.java getprop 拦截

## 目标文件
`frameworks/base/core/java/android/os/SystemProperties.java`

## 定位
`get(String key, String def)` 系列重载方法。

## 修改

### 1. 添加 import
```java
import android.spoof.SpoofOverride;
```

### 2. 在 get(String, String) 方法入口加白名单查询

修改前：
```java
public static String get(@NonNull String key, @Nullable String def) {
    return native_get(key, def);
}
```

修改后：
```java
// 改机白名单前缀：命中时先查覆盖层
private static boolean isSpoofedKey(@NonNull String key) {
    return key != null && (
            key.startsWith("ro.product.")
            || key.startsWith("ro.build.")
            || key.startsWith("ro.boot.")
            || key.equals("ro.hardware")
            || key.equals("ro.board.platform")
            || key.equals("ro.bootloader")
            || key.equals("ro.serialno")
            || key.equals("ro.sf.lcd_density")
            || key.startsWith("persist.spoof."));
}

@NonNull
public static String get(@NonNull String key, @Nullable String def) {
    if (isSpoofedKey(key)) {
        String overridden = SpoofOverride.getOverride(key);
        if (overridden != null) return overridden;
    }
    return native_get(key, def);
}
```

### 3. 同理处理 get(String) 单参重载
```java
@NonNull
public static String get(@NonNull String key) {
    if (isSpoofedKey(key)) {
        String overridden = SpoofOverride.getOverride(key);
        if (overridden != null) return overridden;
    }
    return native_get(key, "");
}
```

## 原因
覆盖 Java 层 `SystemProperties.get()` 调用。许多 framework 与 App 直接调 `SystemProperties.get("ro.product.model")` 而非走 `Build` 类，需在此拦截保证一致。注意：native `getprop` 命令走 C++ `__system_property_get`，不经 Java 层，由 buildinfo.sh + native update 保证。
