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
