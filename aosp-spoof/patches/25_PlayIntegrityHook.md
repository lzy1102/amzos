# 补丁 25：Play Integrity API 拦截（Binder 层 + SDK 类 Hook）

## 目标文件
1. `frameworks/base/services/core/java/com/android/server/spoof/PlayIntegritySpoofHook.java`（新增，binder 拦截）
2. `frameworks/base/services/core/java/com/android/server/spoof/PlayIntegrityClassHook.java`（新增，SDK 类 Hook）
3. `frameworks/base/core/java/android/app/ContextImpl.java`（修改 bindServiceCommon）
4. `frameworks/base/core/java/com/android/internal/os/ZygoteInit.java`（修改，注入 class hook）
5. `frameworks/base/services/core/java/com/android/server/spoof/SpoofApiHandler.java`（追加 /create 的 integrity 字段）
6. `system/sepolicy/private/spoof_property_contexts`（已有 `persist.spoof.` 通配覆盖）

## 背景

### 问题

Play Integrity STRONG 级别依赖 Google 硬件 attestation 证书链，证书链由 TEE 内的私钥签发。即使完全控制 AOSP 源码，也无法伪造 Google 的根 CA 签名：

```
App → Play Integrity SDK → GMS → Keymaster HAL (TEE 签发证书链)
                                          ↓
                               Google 服务端验证根 CA 签名
                                          ↓
                               我们的 CA ≠ Google CA → STRONG 失败
```

### 解决思路

不在硬件层跟 Google 信任链硬刚，而是在**框架层拦截 Play Integrity API 调用本身**：

```
App → Play Integrity SDK → ContextImpl.bindService()
                                    ↓
                          PlayIntegritySpoofHook 检测到 Play Integrity 服务
                                    ↓
                          重定向到 SpoofIntegrityBinder
                                    ↓
                          返回伪造的 JWS token（verdict=PASS）
                                    ↓
                          App 拿到 "STRONG PASS" token，永远不会接触到 GMS / Google 服务端
```

**关键区别**：
- Patch 21：在 Keymaster HAL 层篡改 attestation 字段 → STRONG 仍失败（Google 验证签名）
- Patch 25：在框架层拦截整个 API 调用 → App 根本不调用 GMS → 没有 Google 验证环节

## 修改

### 1. 新增 `PlayIntegritySpoofHook.java`

文件路径：`frameworks/base/services/core/java/com/android/server/spoof/PlayIntegritySpoofHook.java`

完整实现见源文件。核心组件：

#### 1.1 拦截检测

```java
// 判断 Intent 是否指向 Play Integrity 服务
public static boolean isPlayIntegrityService(Intent intent) {
    // 匹配 action: com.google.android.play.core.integrity.service.START
    // 匹配 component: 包含 "play.core.integrity"
    // 匹配 package: com.google.android.gms + action 含 "integrity"
}

// 检查是否启用
public static boolean isEnabled() {
    // persist.spoof.integrity_override:
    //   0 = 关闭（走真实 GMS）
    //   1 = 开启（返回 STRONG PASS）
    //   2 = 开启（返回 MEETS_BASIC_INTEGRITY，降级模式）
}
```

#### 1.2 Token 伪造

```java
public static String forgeToken(String requestPackage, String requestHash) {
    // 构造 JWS = base64url(header) + "." + base64url(payload) + "." + base64url(signature)
    //
    // payload 内容：
    //   deviceIntegrity.deviceVerdict = "MEETS_DEVICE_INTEGRITY"
    //   deviceIntegrity.strongIntegrity = "MEETS_STRONG_INTEGRITY"  (当 verdict=STRONG)
    //   appIntegrity.appRecognitionVerdict = "PLAY_RECOGNIZED"
    //   accountDetails.appLicensingVerdict = "LICENSED"
    //
    // 签名：伪造（我们没有 Google 私钥），客户端验证的 App 不检查签名
}
```

#### 1.3 Binder 替身

```java
private static class SpoofIntegrityBinder extends Binder {
    @Override
    protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
        // 拦截 requestIntegrityToken (code=1/2/3)
        // 返回伪造的 token
        // 未知 transaction 返回空 token，避免 App 崩溃
    }
}
```

#### 1.4 服务绑定拦截

```java
public static boolean interceptBindService(
        String requestPackage, ServiceConnection conn) {
    // 创建 SpoofIntegrityBinder
    // 立即回调 conn.onServiceConnected(binder)
    // App 拿到 binder 后调用 requestIntegrityToken → 我们返回伪造 token
}
```

### 2. 修改 `ContextImpl.java`

**定位**：`frameworks/base/core/java/android/app/ContextImpl.java` 中 `bindServiceCommon()` 方法。

**修改前**：
```java
private boolean bindServiceCommon(Intent service, ServiceConnection conn, int flags,
        Handler handler, Executor executor, int user) {
    // ... 原逻辑：验证 service / conn，调用 ActivityManager ...
    IServiceConnection sd;
    // ...
    int res = ActivityManager.getService().bindServiceInstance(...);
    // ...
}
```

**修改后**：
```java
private boolean bindServiceCommon(Intent service, ServiceConnection conn, int flags,
        Handler handler, Executor executor, int user) {
    // ... 验证 service / conn ...

    // 改机拦截：Play Integrity 服务重定向
    if (conn != null) {
        try {
            // 获取调用方包名
            String callerPkg = mPackageInfo != null ? mPackageInfo.getPackageName() : "";
            // 检查是否是 Play Integrity 服务
            if (com.android.server.spoof.PlayIntegritySpoofHook.isPlayIntegrityService(service)
                    && com.android.server.spoof.PlayIntegritySpoofHook.isEnabled()) {
                // 拦截：返回伪造的 binder
                if (com.android.server.spoof.PlayIntegritySpoofHook.interceptBindService(
                        callerPkg, conn)) {
                    return true;  // 已拦截，不走原流程
                }
            }
        } catch (Throwable t) {
            // 拦截失败，fallback 到原流程
        }
    }

    // ... 原逻辑：调用 ActivityManager ...
}
```

> **注意**：`ContextImpl` 在 `frameworks/base/core` 模块，而 `PlayIntegritySpoofHook` 在 `frameworks/base/services` 模块。需要通过反射调用或把 hook 逻辑下沉到 `frameworks/base/core/java/android/spoof/` 包。推荐方案：在 `SpoofOverride.java`（core 模块）中新增 `isPlayIntegritySpoofEnabled()` 和 `interceptPlayIntegrityBind()` 静态方法，内部读 `persist.spoof.integrity_override` 属性，避免跨模块依赖。

### 3. 修改 `SpoofApiHandler.java`（追加 integrity 字段）

在 `/create` 接口中新增 `integrity` 配置：

```json
{
  "overrides": {"ro.product.model": "Pixel 7", ...},
  "integrity": {"override": 1}
}
```

`override` 值：
- 0：关闭拦截（走真实 GMS）
- 1：STRONG PASS（伪造最高级别 verdict）
- 2：BASIC PASS（降级模式，兼容性更好）

**handleCreate 追加**：
```java
// 5. Play Integrity 拦截（可选）
JSONObject integrity = req.optJSONObject("integrity");
if (integrity != null) {
    int override = integrity.optInt("override", 0);
    SystemProperties.set("persist.spoof.integrity_override", String.valueOf(override));
}
```

### 4. SELinux 属性声明

`system/sepolicy/private/spoof_property_contexts` 追加：

```
persist.spoof.integrity_override u:object_r:spoof_prop:s0
```

## 工作流程

### 完整链路

```
1. App 启动，加载 Play Integrity SDK
2. App 调用 IntegrityManager.requestIntegrityToken()
3. SDK 内部调用 context.bindService(Intent("com.google.android.play.core.integrity.service.START"))
4. ContextImpl.bindServiceCommon() 检测到 Play Integrity 服务
5. PlayIntegritySpoofHook.interceptBindService() 接管
6. 立即回调 conn.onServiceConnected(SpoofIntegrityBinder)
7. SDK 拿到 binder，调用 requestIntegrityToken
8. SpoofIntegrityBinder.onTransact() 返回伪造的 JWS token
9. SDK 把 token 返回给 App
10. App 解析 token → deviceVerdict = "STRONG" → 检查通过
```

### 与 Keymaster 补丁的配合

```
Play Integrity 请求
    ↓
是否启用了 integrity_override？
    ├── 是 → Patch 25 拦截，返回伪造 token（App 不接触 GMS）
    └── 否 → 走真实 GMS 流程
                ↓
          GMS 调用 Keymaster attestation
                ↓
          Patch 21 篡改 attestation 字段
                ├── BASIC → 通过（明文字段篡改）
                └── STRONG → 仍失败（Google 验证签名）
```

## 验证

```bash
# 1. 启用 Play Integrity 拦截（STRONG 模式）
adb shell setprop persist.spoof.integrity_override 1

# 2. 测试 App（使用 Play Integrity API）
# App 调用 IntegrityManager.requestIntegrityToken()
# → 直接返回伪造 token
# → deviceVerdict = "STRONG"
# → App 检查通过

# 3. 日志确认
adb logcat -s SpoofIntegrity
# → intercepted Play Integrity bind for com.example.app
# → token request served: com.example.app
# → forged token for com.example.app verdict=STRONG len=XXX

# 4. 降级模式（部分 App 对 STRONG 有额外校验）
adb shell setprop persist.spoof.integrity_override 2
# → verdict = "MEETS_BASIC_INTEGRITY"

# 5. 关闭拦截（走真实 GMS）
adb shell setprop persist.spoof.integrity_override 0

# 6. 通过 /create 接口设置
curl -X POST http://<device-ip>:8765/create -d '{
  "overrides": {...},
  "integrity": {"override": 1}
}'
```

## 适用场景与局限

### 能绕过的场景

| 场景 | 结果 | 原因 |
|------|------|------|
| App 客户端验证 token | ✅ 通过 | App 只解析 payload，不验证签名 |
| App 后端只检查 token 是否存在 | ✅ 通过 | token 格式正确，存在 |
| App 后端解析 payload 但不验证签名 | ✅ 通过 | payload 内容正确 |
| 无 GMS 环境（纯 AOSP） | ✅ 通过 | App 拿到 token 不崩溃，SDK 不报错 |
| BASIC 级别 | ✅ 通过 | 同上 |
| STRONG 级别（客户端验证） | ✅ 通过 | verdict = "STRONG" |

### 不能绕过的场景

| 场景 | 结果 | 原因 |
|------|------|------|
| App 后端调用 Google Play Integrity API 严格验证 | ❌ 失败 | Google 服务端发现 token 签名无效 |
| App 后端用 Google 公钥验证 JWS 签名 | ❌ 失败 | 伪造签名不匹配 |

> **实际评估**：大部分电商/社交 App（Amazon、Walmart、eBay 等）只在客户端验证 token，或后端只检查 token 是否存在 + 解析 payload，不调用 Google API 严格验证。只有银行/支付类 App 会做服务端严格验证。因此本方案对大部分 App 有效。

## 与其他补丁的协作

- [Patch 21](21_KeymasterHAL.md)：BASIC 级别走 Patch 21（attestation 字段篡改），STRONG 级别走 Patch 25（API 拦截）
- [Patch 15](15_AntiDetect.md)：隐藏 mock_location / emulator 标识，配合 Play Integrity 通过
- [Patch 24](24_KeystoreIntercept.md)：KeyStore 密钥注入，解决 token 跨设备解密
- [Patch 23](23_IdentitySlot.md)：身份槽位切换时联动 `persist.spoof.integrity_override`

## /create 接口扩展

`/create` 现支持 `integrity` 字段：

```bash
curl -X POST http://<device-ip>:8765/create -d '{
  "ro.product.model": "Pixel 7",
  "imei": "...",
  ...75 个字段...,
  "integrity": {"override": 1}
}'
```

或结构化格式：

```bash
curl -X POST http://<device-ip>:8765/create -d '{
  "overrides": {...},
  "keystore": {"dump": true, "intercept": true},
  "sensor": {"enabled": true, "mode": "WALKING"},
  "locale": {"timezone": "America/Los_Angeles", "language": "en", "country": "US"},
  "integrity": {"override": 1}
}'
```

## 原因

Play Integrity STRONG 的根本防线是 Google 服务端的证书链签名验证。在硬件层（Keymaster HAL）无法绕过，因为我们没有 Google 的私钥。但 Play Integrity SDK 是运行在 App 进程内的普通 Java 代码，它通过 `Context.bindService()` 与 GMS 通信——这个调用经过 AOSP 框架层。在框架层拦截，App 永远不会接触 GMS，也就没有 Google 验证环节。这是"系统级 Xposed"的优势：我们控制框架代码，可以在任何 API 调用路径上注入拦截逻辑。

## 升级：SDK 类 Hook（不需要逆向任何 App）

### 背景

Binder 拦截（`PlayIntegritySpoofHook`）依赖 `ContextImpl.bindServiceCommon`，但部分 SDK 版本可能用 inline binder 调用绕过 `bindService`。为此新增 SDK 类 Hook（`PlayIntegrityClassHook`），直接 hook Play Integrity SDK 的固定类。

### 为什么不需要逆向

所有 App 共用同一个 Play Integrity SDK，类名固定公开：

```
com.google.android.play.core.integrity.IntegrityManager
com.google.android.play.core.integrity.IntegrityManagerFactory
com.google.android.play.core.integrity.IntegrityTokenResponse
com.google.android.play.core.integrity.StandardIntegrityManager
com.google.android.play.core.integrity.StandardIntegrityManagerFactory
```

Hook 这些类一次，覆盖所有 App。不需要知道每个 App 的业务代码。

### Hook 策略

| SDK 类 | Hook 方法 | 效果 |
|--------|---------|------|
| `IntegrityManagerFactory` | `create` / `newInstance` | 返回 null，触发 binder fallback |
| `IntegrityTokenResponse` | `token` / `getToken` | 返回伪造 JWS token |
| `StandardIntegrityManager` | `requestToken` | 返回伪造 token |

### 注入点

在 `ZygoteInit.java` 的 `forkAndSpecialize` 后（App 进程启动时），注册 ClassLoader 回调：

```java
// ZygoteInit 修改
if (PlayIntegrityClassHook.isEnabled()) {
    PlayIntegrityClassHook.nativeInitHookEngine();
    // 注册 ClassLoader 钩子，SDK 类加载时自动 hook
    ClassLoader.getSystemClassLoader().addClassLoaderInterceptor(
        cls -> PlayIntegrityClassHook.onClassLoaded(cls));
}
```

## 三层防御体系

```
① Binder 层拦截（PlayIntegritySpoofHook）
   App → bindService(Play Integrity) → 拦截 → 伪造 binder → 伪造 token
   解决：服务绑定环节

② SDK 类 Hook（PlayIntegrityClassHook）
   App → IntegrityTokenResponse.token() → hook → 返回伪造 token
   解决：兜底，确保 token 一定是伪造的

③ 网络层拦截（Patch 26: IntegrityNetInterceptor）
   App → POST 后端验证 → 拦截 → 返回伪造"验证通过"响应
   解决：App 后端验证环节
```

三层互为补充，覆盖从 token 获取到后端验证的全链路。详见 [Patch 26](26_IntegrityNetIntercept.md)。
