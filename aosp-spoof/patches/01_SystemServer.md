# 补丁 01：注册 SpoofManagerService 到 SystemServer

## 目标文件
`frameworks/base/services/java/com/android/server/SystemServer.java`

## 定位
`startOtherServices()` 方法中，在其他 `mSystemServiceManager.startService(...)` 调用之后（例如 `startService(WifiService.class)` 附近），插入改机服务注册。

## 修改

### 1. 添加 import（文件顶部 import 区）
```java
import com.android.server.spoof.SpoofManagerService;
```

### 2. 在 startOtherServices() 末尾插入注册
```java
// === 改机服务注册 ===
t = new TimingsAndLog(TAG, "StartSpoofManagerService");
try {
    mSystemServiceManager.startService(SpoofManagerService.class);
} catch (Throwable e) {
    reportWtf("starting SpoofManagerService", e);
}
t.traceEnd();
```

## 原因
SpoofManagerService 必须在 SystemServer 启动阶段注册到 ServiceManager，App（`SpoofManager.getInstance()`）与 ADB（`cmd spoof`）才能通过 `ServiceManager.getService("spoof")` 获取。服务运行在 system_server 进程，具备读写 `/persist/spoof/`、设置属性、操作 App 数据的权限。
