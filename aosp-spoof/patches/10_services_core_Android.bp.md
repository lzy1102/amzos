# 补丁 10：编译 libspoof_jni 库

## 目标文件
`frameworks/base/services/core/jni/Android.bp`

## 定位
该目录已有的 `cc_library_shared` 定义区，或新增一个。

## 修改

### 1. 新增 cc_library_shared
```bp
cc_library_shared {
    name: "libspoof_jni",
    srcs: ["spoof_jni.cpp"],
    shared_libs: [
        "liblog",
        "libcutils",
    ],
    cflags: [
        "-Wall",
        "-Werror",
    ],
}
```

### 2. 将 libspoof_jni 加入 services.core 的依赖
在 `frameworks/base/services/core/Android.bp` 的 `java_library` 或 `android_library`（名为 `services.core`）中，确保 `jni_libs` 包含 `libspoof_jni`：
```bp
java_library {
    name: "services.core",
    ...
    jni_libs: [
        ... // 已有项
        "libspoof_jni",
    ],
}
```

若 `services.core` 通过 `required` 而非 `jni_libs` 引用，则在 `required` 列表加入 `"libspoof_jni"`。

## 原因
`SpoofManagerService` 的 `static { System.loadLibrary("spoof_jni"); }` 需 `libspoof_jni.so` 存在于系统镜像。该 native 库封装 `__system_property_set` / `__system_property_find`，用于在 system_server 进程内更新 `ro.*` 只读属性。未编译此库时，服务会 catch `UnsatisfiedLinkError` 并降级（ro.* 仅靠 buildinfo.sh），但 `getprop` 命令的改机值可能不生效。

## AOSP 14 实际集成说明（2026-09 实机验证修正）
实际打包方式：`libspoof_jni` 定义为独立 `cc_library_shared`，通过产品 `PRODUCT_PACKAGES` 安装到 `/system/lib64`：

- 模拟器：`device/generic/goldfish/product/generic.mk`
- Pixel 6 / 6 Pro：`device/google/raviole/aosp_oriole.mk` / `aosp_raven.mk`

```makefile
PRODUCT_PACKAGES += libspoof_jni
```

> `services.core` 的 `jni_libs` 不会把独立 JNI 库带进 system_server 镜像，必须走 `PRODUCT_PACKAGES`。
> 另外：native ro.* 改机不依赖本 JNI（`__system_property_update` 为 libc 私有符号），真正的原生改机由 [20_NativePropHook.md](20_NativePropHook.md) 的读取过滤实现；本库用于消除 `nativeUpdateProperty` 缺失告警并保留接口。
