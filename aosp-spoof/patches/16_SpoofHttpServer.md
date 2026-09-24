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
- **零依赖**：使用 Android 自带的 `com.sun.net.httpserver.HttpServer`，无需引入第三方库，不增加编译依赖。
- **不鉴权**：设备端不做 API 鉴权，依赖网络层（防火墙/VLAN）隔离公网访问。8765 端口仅对受信 PC 端管理程序开放。
- **生命周期一致**：HTTP 服务随 `SpoofManagerService` 启动，system_server 退出时自然释放端口，无需额外 shutdown hook。

## SELinux 补充
默认 SELinux 策略禁止 `system_server` 创建/监听 tcp socket（无 self tcp_socket
create/bind 规则、无任何 name_bind），`bind(8765)` 会直接 EACCES，服务静默不可用
（`SpoofHttpServer.start()` 吞掉异常，仅记 logcat）。2026-09 模拟器实测确认，
必须做下面三处追加（只改 `.te` 不够）：

### 1. `system/sepolicy/private/spoof_server.te` 追加（随 `cp -r` 自动合入）

```te
# 允许 spoof HTTP API（system_server 域）创建并监听 tcp 端口 8765
# 注意：策略树中不存在 unreserved_port_t，不可引用，需自建端口类型。
type spoof_http_port, port_type;
allow system_server self:tcp_socket create_socket_perms;
allow system_server self:tcp_socket rw_socket_perms;
allow system_server spoof_http_port:tcp_socket name_bind;
allow system_server node:tcp_socket node_bind;
```

### 2. `system/sepolicy/private/port_contexts` 追加一行（手工）

```te
portcon tcp 8765 u:object_r:spoof_http_port:s0
```

### 3. `system/sepolicy/private/property_contexts` 追加两行（手工，见 `spoof_property_contexts`）

```te
persist.vdpm.       u:object_r:persist_spoof_prop:s0
persist.spoof.      u:object_r:persist_spoof_prop:s0
```

缺 `persist.spoof.*` 时属性落到 `default_prop`，system_server set 被拒
（`avc: denied { set } ... tcontext=u:object_r:default_prop:s0`），`/create` 等
依赖镜像属性的流程会失败。`persist_spoof_prop` 类型定义见 `spoof_server.te`；
`allow domain persist_spoof_prop:file r_file_perms` 已放行跨进程读取。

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

## 实现状态（2026-09 实测修正：/sdcard 写权限）
`system_server` 写 `/sdcard` 会得到 `EACCES`（FUSE 权限限制），因此：
- `POST /backup`：请求路径为 `/sdcard/...` 且写入失败时，自动回退到 `SPOOF_DIR/backups/<同名文件>`（模拟器为 `/data/system/spoof/backups`，真机为 `/persist/spoof/backups`），响应中的 `path` 返回**实际写入路径**。
- `POST /restore`：**仅接受 JSON `{"path":"..."}`**，不支持 HTTP 文件上传（避免大 body OOM）。文件请 `adb push` 到手机后按路径还原。
- `GET /download`：指定路径不存在时，按文件名回退到 `SPOOF_DIR/backups/` 查找。
- 建议流程：`/backup` 返回的 `path` 原样传给 `/download`。

## 实现状态（2026-09 二次修正：纯 Java 备份/还原，v4）
因 AOSP 明确不允许 `system_server` exec shell（`avc: denied execute shell_exec`），备份/还原已改为**无 exec** 实现：
- 备份：直接将 CE/DE/ext 目录写入 zip（条目 `data/<area>/<pkg>/<relpath>`），并附带 `modes.json`（权限位）与 `symlinks.json`（软链目标）。
- 还原：`FileUtils.setPermissions` 修属主/模式、`Os.symlink` 建软链、`SELinux.restoreconRecursive` 修上下文、`ActivityManager.forceStopPackage` 停进程；删除/复制均用 Java。
- keystore 还原写入 `SPOOF_DIR/keystore/<uid>/`。
- manifest 版本升为 4；v3 及更早的 `.tar.gz` 数据条目不再支持（config/账号仍可还原）。

## 最终实现（2026-09，A 方案：root 守护进程）
`system_server`（uid 1000）既无 App 数据目录的 DAC 访问权，也被禁止 exec shell，因此：
- 新增 `/system/bin/spoof_backupd`：init 服务，独立 SELinux 域 `spoof_backupd`（`mlstrustedsubject`，uid 0 + `DAC_OVERRIDE/DAC_READ_SEARCH/CHOWN/FOWNER/SETUID/SETGID`），监听抽象 unix socket `spoof_backupd`，提供 `TAR/UNTAR/PING` 行协议（自带 tar.gz 读写与软链处理，不依赖 shell）。
- 备份：system_server 通过 daemon 把 CE(`/data/user/0`)、DE(`/data/user_de/0`)、ext(`/data/media/0/Android/data`) 分别打包为 `<pkg>_ce/_de/_ext.tar.gz` 加入 `.spoofpkg`。
- 还原：先 `ActivityManager.forceStopPackage`；再 `IPackageManager.clearApplicationUserData`（带 `IPackageDataObserver` 同步等待，由 installd 重建**标签正确**的数据目录）；随后 daemon 解包覆盖（保留根目录、新文件继承父目录 SELinux 标签）并 `chown` 到目标 uid。
- 实测（模拟器，Enforcing）：备份→下载→`pm clear`→还原，`files/backup_test.txt` 内容/属主(u0_a146)/标签(`app_data_file`)/权限全部正确，80 项 overrides 同步还原，`spo` 服务与蓝牙正常。
- HTTP 请求体统一按 UTF-8 处理（body 仅小 JSON）；`Content-Length` 上限 1MB，超限返回 413。

> 说明：早期版本的纯 Java 直读方案因 system_server 无 DAC 权限而废弃，保留本文件前文仅作参考。
