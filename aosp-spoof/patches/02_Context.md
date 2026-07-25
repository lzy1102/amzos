# 补丁 02：添加 SPOOF_SERVICE 常量

## 目标文件
`frameworks/base/core/java/android/content/Context.java`

## 定位
与其他 `XXX_SERVICE` 常量定义并列（搜索 `WINDOW_SERVICE` 或 `ACTIVITY_SERVICE` 附近）。

## 修改
在 SERVICE 常量区添加：
```java
/**
 * 改机管理服务。用于修改设备参数、备份/还原环境。
 * @see android.spoof.SpoofManager
 */
public static final String SPOOF_SERVICE = "spoof";
```

## 原因
`SpoofManager` 使用 `@SystemService(Context.SPOOF_SERVICE)` 注解，编译期需该常量存在。App 也可通过 `Context.getSystemService(Context.SPOOF_SERVICE)` 获取 Manager（需在 `SystemServiceRegistry` 注册，但本方案 App 直接用 `SpoofManager.getInstance()`，故仅加常量即可编译通过）。
