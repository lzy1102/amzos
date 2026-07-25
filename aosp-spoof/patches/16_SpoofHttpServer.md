# 补丁 16：SpoofManagerService 集成 HTTP API 服务

## 目标文件
`frameworks/base/services/core/java/com/android/server/spoof/SpoofManagerService.java`（在现有服务中集成）

## 定位
构造器 `SpoofManagerService(Context context)` 末尾，紧邻 `applyOverridesLocked(false)` 之后——确保改机已应用再对外提供 API。亦可放在独立初始化方法 `onStart()` 中。

## 修改

### 1. 添加 import（文件顶部 import 区）
```java
import com.android.server.spoof.SpoofHttpServer; // 同包，import 可省略，保留以示意
```

### 2. 添加字段（类成员区，紧邻 `mRandom` 之后）
```java
// PC 端 HTTP 管理 API 包装（端口 8765），由本服务启动并持有
private SpoofHttpServer mHttpServer;
```

### 3. 在构造器末尾创建并启动
修改前（构造器末尾）：
```java
public SpoofManagerService(Context context) {
    mContext = context;
    ensureDir(SPOOF_DIR);
    ensureDir(BACKUP_DIR);
    mConfig = loadConfig();
    applyOverridesLocked(false);
    log("SpoofManagerService started, overrides=" + mConfig.overrides.size());
}
```

修改后：
```java
public SpoofManagerService(Context context) {
    mContext = context;
    ensureDir(SPOOF_DIR);
    ensureDir(BACKUP_DIR);
    mConfig = loadConfig();
    applyOverridesLocked(false);
    // 启动 PC 端 HTTP 管理 API（端口 8765），启动失败不影响主服务
    mHttpServer = new SpoofHttpServer(mContext, this);
    mHttpServer.start();
    log("SpoofManagerService started, overrides=" + mConfig.overrides.size());
}
```

### 4. 暴露 Context 给 handler（handler 需 PackageManager 列 App）
`SpoofApiHandler` 通过 `mService.getContext()` 取 Context，需在 `SpoofManagerService` 中补包级方法：
```java
/** 包内访问：供 SpoofApiHandler 获取 PackageManager 等 */
Context getContext() {
    return mContext;
}
```

## 原因
- **PC 端批量管理**：管理多台设备时走 HTTP 比 `adb shell cmd spoof ...` 高效，无需每次建立 ADB 连接，便于脚本编排。
- **网络拓扑**：监听 8765 端口，支持 PC 与设备处于同一局域网（Wi-Fi）或通过 USB tethering 通信，部署灵活。
- **鉴权**：通过 `X-API-Key` 请求头校验，密钥存 `persist.spoof.api_key`（survive factory reset）。未设置密钥时进入开放模式以便首次部署调试，正式环境务必配置密钥。
- **零依赖**：使用 Android 自带的 `com.sun.net.httpserver.HttpServer`，无需引入第三方库，不增加编译依赖。
- **生命周期一致**：HTTP 服务随 `SpoofManagerService` 启动，system_server 退出时自然释放端口，无需额外 shutdown hook。

## SELinux 补充
默认 SELinux 策略禁止 `system_server` 创建/监听 tcp socket，需在 `system/sepolicy/private/spoof_server.te` 中追加：

```te
# 允许 spoof_server 域创建并监听 tcp 端口 8765
allow spoof_server self:tcp_socket { create bind listen accept read write };
allow spoof_server unreserved_port_t:tcp_socket name_bind;
```

若 `spoof_server` 类型尚未定义（沿用 `system_server` 域），则改为：
```te
allow system_server self:tcp_socket { create bind listen accept read write };
allow system_server unreserved_port_t:tcp_socket name_bind;
```

并在 `system/sepolicy/private/property_contexts` 中确认 `persist.spoof.api_key` 可被 system_server 读取（一般 `persist.spoof.*` 已在补丁 05 中放行）。

## 验证
```bash
# 健康检查（不鉴权，PC 端发现设备用）
curl http://<device-ip>:8765/ping
# 预期：{"status":"ok","profile":"pixel_7"}

# 设备识别
curl http://<device-ip>:8765/info
# 预期：{"serial":"PQ3000XX","model":"Pixel 7","ip":"192.168.1.100","port":8765}

# 下发环境（从 param-server 拿到参数后一次性下发）
curl -X POST -H "Content-Type: application/json" \
     -d '{"overrides":{"ro.product.model":"Pixel 7","persist.spoof.imei":"353938110000012",...}}' \
     http://<device-ip>:8765/create
# 预期：{"ok":true,"action":"apply","overrideCount":75,...}
```

## 注意事项
- 端口 8765 默认对所有网卡开放，PC 端可通过 `device-ip:8765` 访问；本服务不鉴权，依赖网络层（防火墙/VLAN）隔离公网访问。
- 所有 `POST /create` 等修改类操作最终都调用 `mService.apply(true)`，即同时持久化到 `/persist/spoof/spoof_config.json`，重启后保持生效。
- `GET /ping` 仅用于探活与发现设备，不暴露任何敏感配置。
- 启动失败（端口被占、SELinux 拒绝等）不影响改机主流程，仅记录 `SpoofHttpServer` 与 `SpoofApiHandler` 的 error 日志，可通过 `logcat -s SpoofHttpServer:* SpoofApiHandler:*` 排查。
