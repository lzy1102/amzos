# 补丁 04：Build.java 属性拦截（核心）

## 目标文件
`frameworks/base/core/java/android/os/Build.java`

## 定位
静态字段初始化块（`static { ... }`）中 `SystemProperties.get(...)` 赋值处，以及 `getSerial()` 方法。

## 修改

### 1. 添加 import
```java
import android.spoof.SpoofOverride;
```

### 2. 静态字段拦截（每个属性先查覆盖层）

修改前（典型原代码）：
```java
public static final String MODEL = SystemProperties.get("ro.product.model");
public static final String BRAND = SystemProperties.get("ro.product.brand");
public static final String MANUFACTURER = SystemProperties.get("ro.product.manufacturer");
public static final String DEVICE = SystemProperties.get("ro.product.device");
public static final String PRODUCT = SystemProperties.get("ro.product.name");
public static final String HARDWARE = SystemProperties.get("ro.hardware");
public static final String FINGERPRINT = SystemProperties.get("ro.build.fingerprint");
public static final String ID = SystemProperties.get("ro.build.id");
public static final String DISPLAY = SystemProperties.get("ro.build.display.id");
public static final String TYPE = SystemProperties.get("ro.build.type");
public static final String TAGS = SystemProperties.get("ro.build.tags");
public static final String BOARD = SystemProperties.get("ro.product.board");
public static final String BOOTLOADER = SystemProperties.get("ro.bootloader");
```

修改后：
```java
public static final String MODEL =
        SpoofOverride.get("ro.product.model", SystemProperties.get("ro.product.model"));
public static final String BRAND =
        SpoofOverride.get("ro.product.brand", SystemProperties.get("ro.product.brand"));
public static final String MANUFACTURER =
        SpoofOverride.get("ro.product.manufacturer", SystemProperties.get("ro.product.manufacturer"));
public static final String DEVICE =
        SpoofOverride.get("ro.product.device", SystemProperties.get("ro.product.device"));
public static final String PRODUCT =
        SpoofOverride.get("ro.product.name", SystemProperties.get("ro.product.name"));
public static final String HARDWARE =
        SpoofOverride.get("ro.hardware", SystemProperties.get("ro.hardware"));
public static final String FINGERPRINT =
        SpoofOverride.get("ro.build.fingerprint", SystemProperties.get("ro.build.fingerprint"));
public static final String ID =
        SpoofOverride.get("ro.build.id", SystemProperties.get("ro.build.id"));
public static final String DISPLAY =
        SpoofOverride.get("ro.build.display.id", SystemProperties.get("ro.build.display.id"));
public static final String TYPE =
        SpoofOverride.get("ro.build.type", SystemProperties.get("ro.build.type"));
public static final String TAGS =
        SpoofOverride.get("ro.build.tags", SystemProperties.get("ro.build.tags"));
public static final String BOARD =
        SpoofOverride.get("ro.board.platform", SystemProperties.get("ro.product.board"));
public static final String BOOTLOADER =
        SpoofOverride.get("ro.bootloader", SystemProperties.get("ro.bootloader"));
```

### 3. CPU ABI 拦截
```java
public static final String CPU_ABI =
        SpoofOverride.get("ro.product.cpu.abi", SystemProperties.get("ro.product.cpu.abi"));
public static final String CPU_ABI2 =
        SystemProperties.get("ro.product.cpu.abi2"); // 保持原值，ABI2 通常无需改
public static final String[] ABIS = ... // 由 CPU_ABI 派生，无需额外拦截
```

### 4. getSerial() 方法拦截
修改前：
```java
public static String getSerial() {
    ...
    return SystemProperties.get("ro.serialno", UNKNOWN);
}
```

修改后：
```java
public static String getSerial() {
    String overridden = SpoofOverride.getOverride("ro.serialno");
    if (overridden != null) return overridden;
    ...
    return SystemProperties.get("ro.serialno", UNKNOWN);
}
```

## 原因
`Build.MODEL`、`Build.FINGERPRINT` 等是 App 读取设备型号最常用的入口。在静态初始化时查 `SpoofOverride` 覆盖层，命中则用改机值。由于 `SpoofManagerService` 在 boot 早期已通过 `SpoofOverride.setAll()` 填充覆盖表（system_server 进程内），且 ro.* 属性经 native update / buildinfo.sh 已更新，App 进程类加载时读取的 SystemProperties 已是改机值，双重保证一致。
