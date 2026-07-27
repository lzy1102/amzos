# 补丁 26：Play Integrity 网络层拦截（Java + Native + Per-App 模板）

## 目标文件
1. `frameworks/base/services/core/java/com/android/server/spoof/IntegrityNetInterceptor.java`（新增，Java 层拦截 + per-App 模板）
2. `frameworks/base/services/core/jni/com_android_server_spof_IntegrityNetInterceptor.cpp`（新增，native 层拦截）
3. `frameworks/base/core/java/android/net/SocketFactory.java` 或 `libcore/ojluni/src/main/java/java/net/SocketImpl.java`（修改）
4. `frameworks/base/services/core/java/com/android/server/spoof/PlayIntegrityClassHook.java`（新增，SDK 类 Hook）
5. `frameworks/base/services/core/java/com/android/server/spoof/SpoofApiHandler.java`（追加 net_intercept / native_net_intercept 字段）
6. `system/sepolicy/private/spoof_property_contexts`（已有 `persist.spoof.` 通配覆盖）

## 背景

### 问题

Patch 25 通过拦截 Play Integrity API 返回伪造 token，解决了**客户端验证**问题。但部分 App（支付类）会把 token 发到自己的后端做**服务端验证**：

```
App 拿到 token → POST api.paypay.com/verify → PayPay 后端 → Google API 验签 → 失败
```

Google 的签名我们伪造不了，但可以**在 App 发请求到后端之前拦截**，直接返回伪造的"验证通过"响应。

### 为什么不需要逆向每个 App

不需要知道每个 App 的验证 API 端点，通过**请求特征自动识别**：

1. **JWS token 格式**：Play Integrity token 是 `eyJ.xxx.yyy` 格式的 JWS，正则匹配即可
2. **URL 关键词**：验证端点通常含 verify/integrity/attestation/safety 等词
3. **请求体关键词**：请求体含 integrity/nonce/challenge/deviceVerdict 等词

满足以上任意组合即判定为 Play Integrity 验证请求，拦截并返回伪造响应。

### 为什么能绕过 SSL Pinning

App 层的 SSL Pinning 在 OkHttp/Cronet 层实现，但我们控制 AOSP 网络栈。在 **Socket 层拦截**，数据还没到 SSL 解密阶段就已经被替换：

```
App → OkHttp(检查证书) → SSLSocket → SocketImpl.write() ← 在这里拦截
                                                        ↓
                                                  不真正发送到网络
                                                  返回伪造的 HTTP 响应
```

## 修改

### 1. 新增 `IntegrityNetInterceptor.java`

文件路径：`frameworks/base/services/core/java/com/android/server/spoof/IntegrityNetInterceptor.java`

核心方法：

```java
// 判断 HTTP 请求是否是 Play Integrity 验证请求
public static boolean isIntegrityVerificationRequest(
        String url, String method, byte[] requestBody) {
    // 匹配条件（满足任意一条即拦截）：
    // 1. 请求体含 JWS token + URL 含验证关键词
    // 2. 请求体含 integrity/attestation 等关键词（POST 请求）
    // 3. URL 含 play-integrity/verify-integrity 等强特征
}

// 伪造"验证通过"响应
public static byte[] forgeVerificationResponse() {
    // 返回通用 JSON：
    // {"status":"pass","deviceIntegrity":"STRONG","isValid":true,"verified":true,...}
    // 覆盖不同 App 后端的字段命名习惯
}

// 伪造完整 HTTP 响应（含状态行 + 头 + 体）
public static byte[] forgeHttpResponse() {
    // HTTP/1.1 200 OK
    // Content-Type: application/json
    // {"status":"pass",...}
}
```

### 2. 新增 `PlayIntegrityClassHook.java`

文件路径：`frameworks/base/services/core/java/com/android/server/spoof/PlayIntegrityClassHook.java`

所有 App 共用同一个 Play Integrity SDK，类名固定公开：

```
com.google.android.play.core.integrity.IntegrityManager
com.google.android.play.core.integrity.IntegrityManagerFactory
com.google.android.play.core.integrity.IntegrityTokenResponse
com.google.android.play.core.integrity.StandardIntegrityManager
```

Hook 策略：
- `IntegrityManagerFactory.create` → 返回 null（触发 binder 路径，由 Patch 25 拦截）
- `IntegrityTokenResponse.token()` → 返回伪造 token（兜底）
- 不需要逆向任何 App 的业务代码

### 3. 修改 `SocketImpl.java`（或 `SocketFactory.java`）

**定位**：`libcore/ojluni/src/main/java/java/net/SocketImpl.java` 中的 `write` / `connect` 方法。

**修改前**：
```java
protected void write(byte[] b, int off, int len) throws IOException {
    // 原逻辑：写入 native socket
    socketWrite(b, off, len);
}
```

**修改后**：
```java
protected void write(byte[] b, int off, int len) throws IOException {
    // 改机拦截：检测 Play Integrity 验证请求
    if (com.android.server.spoof.IntegrityNetInterceptor.isEnabled()) {
        try {
            // 从写入缓冲区提取 HTTP 请求特征
            String data = new String(b, off, len, StandardCharsets.UTF_8);
            // 提取 URL（HTTP 请求第一行：POST /path HTTP/1.1）
            String url = extractUrl(data);
            String method = extractMethod(data);
            if (com.android.server.spoof.IntegrityNetInterceptor
                    .isIntegrityVerificationRequest(url, method, b)) {
                // 拦截：返回伪造响应到输入缓冲区，不真正发送
                byte[] fakeResp = com.android.server.spoof.IntegrityNetInterceptor
                        .forgeHttpResponse();
                injectFakeResponse(fakeResp);
                return;  // 不调用 socketWrite
            }
        } catch (Throwable t) {
            // 拦截失败，fallback 到正常发送
        }
    }
    socketWrite(b, off, len);
}
```

> **实现细节**：`injectFakeResponse` 需要把伪造的 HTTP 响应写入 Socket 的输入缓冲区，让 App 的 `read()` 读到伪造数据。在 AOSP 中可通过 `SocketImpl.getInputStream()` 注入 `ByteArrayInputStream`。

> **跨模块问题**：`SocketImpl` 在 `libcore` 模块，不能直接引用 `services` 模块的类。方案：在 `frameworks/base/core/java/android/spoof/SpoofNetHelper.java` 中放一个薄封装，`SocketImpl` 调用 `SpoofNetHelper`，`SpoofNetHelper` 通过反射调用 `IntegrityNetInterceptor`。或直接在 `libcore` 层实现拦截逻辑。

### 4. 修改 `SpoofApiHandler.java`（追加 net_intercept 字段）

在 `/create` 接口中新增 `netIntercept` 配置：

```json
{
  "overrides": {...},
  "integrity": {"override": 1},
  "netIntercept": {"enabled": true}
}
```

**handleCreate 追加**：
```java
// 6. Play Integrity 网络层拦截（可选）
JSONObject netIntercept = req.optJSONObject("netIntercept");
if (netIntercept != null) {
    boolean enabled = netIntercept.optBoolean("enabled", false);
    SystemProperties.set("persist.spoof.integrity_net_intercept",
            enabled ? "1" : "0");
}
```

## 三层防御体系

```
① Binder 层拦截（Patch 25）
   App → bindService(Play Integrity) → 拦截 → 返回伪造 binder → 伪造 token
   解决：客户端获取 token 环节

② SDK 类 Hook（Patch 25 升级）
   App → IntegrityTokenResponse.token() → hook → 返回伪造 token
   解决：兜底，确保 token 一定是伪造的

③ 网络层拦截（Patch 26）
   App → POST 后端验证 → 拦截 → 返回伪造"验证通过"响应
   解决：App 后端验证环节
```

三层互为补充：
- ① 拦截不了 SDK 直接内联调用 → ② 兜底
- ①② 伪造了 token，但后端验签失败 → ③ 拦截后端验证
- ③ 拦截不了非 HTTP 协议（如 gRPC）→ ①② 保证 token 至少格式正确

## 验证

```bash
# 1. 启用三层拦截
adb shell setprop persist.spoof.integrity_override 1       # Patch 25: binder + SDK hook
adb shell setprop persist.spoof.integrity_net_intercept 1  # Patch 26: 网络层拦截

# 2. 打开支付 App（如 PayPay）
# App 请求 Play Integrity → Patch 25 返回伪造 STRONG token
# App 把 token 发给后端验证 → Patch 26 拦截 → 返回"验证通过"
# App 认为验证通过 → 正常使用

# 3. 日志确认
adb logcat -s SpoofIntegrity SpoofIntegrityCls SpoofNetInt
# → intercepted Play Integrity bind for com.paypay.app
# → hooking token method: IntegrityTokenResponse.token
# → matched: JWS in body + keyword in URL
# → forged verification response: {"status":"pass",...}

# 4. 通过 /create 接口一次性配置
curl -X POST http://<device-ip>:8765/create -d '{
  "overrides": {...},
  "integrity": {"override": 1},
  "netIntercept": {"enabled": true}
}'

# 5. 关闭网络层拦截（仅用客户端拦截）
adb shell setprop persist.spoof.integrity_net_intercept 0
```

## 适用场景

| 场景 | Patch 25（binder+SDK） | Patch 26（网络层） | 结果 |
|------|----------------------|-------------------|------|
| 电商 App（客户端验证） | ✅ | 不需要 | 通过 |
| 支付 App（服务端验证，HTTP） | ✅ | ✅ | 通过 |
| 支付 App（服务端验证，gRPC） | ✅ | ⚠️ 需扩展 gRPC | token 客户端通过 |
| 银行 App（自有安全 SDK + 服务端验证） | ✅ | ✅ | 大概率通过 |

## 局限

1. **非 HTTP 协议**：gRPC / WebSocket 等协议的验证请求需扩展拦截器。大部分 App 用 HTTPS POST，少数用 gRPC。
2. **双向验证**：极少数 App 后端会主动通过 Firebase Cloud Messaging 发送验证指令，要求 App 实时响应。这类场景需要额外处理。

> **App 加固检测已解决**：native 层拦截（`com_android_server_spof_IntegrityNetInterceptor.cpp`）hook libc 的 `send`/`recv`/`write`/`read` 和 BoringSSL 的 `SSL_write`/`SSL_read`，覆盖 Vkey/Promon 等加固 App 的 native 网络请求。

## 升级：Native Socket 层拦截（应对加固 App）

### 背景

部分支付 App（PayPay 用 Vkey，部分银行 App 用 Promon/Arxan 加固）在 C++ 层直接调用 libc 网络函数，绕过 Java 层的 `SocketImpl`。Java 层拦截对这类 App 无效。

### 新增文件

`frameworks/base/services/core/jni/com_android_server_spof_IntegrityNetInterceptor.cpp`

### Hook 的函数

| 层 | 函数 | 作用 |
|----|------|------|
| libc | `send` / `sendto` | 拦截发送，识别 Play Integrity 请求 |
| libc | `write` | 兜底拦截发送 |
| libc | `recv` / `recvfrom` / `read` | 返回伪造响应 |
| BoringSSL | `SSL_write` | 拦截 HTTPS 加密发送 |
| BoringSSL | `SSL_read` | 返回伪造 HTTPS 响应 |

### 工作流程

```
加固 App 调用 native SSL_write(token + verify URL)
    ↓
hooked_SSL_write 拦截 → 识别为 Play Integrity 请求 → 标记 fd
    ↓
不真正发送，返回成功
    ↓
加固 App 调用 native SSL_read() 等待响应
    ↓
hooked_SSL_read 检测到 fd 已标记 → 返回伪造的"验证通过"响应
```

### 开关

`persist.spoof.integrity_native_intercept`
- `0` = 关闭（默认）
- `1` = 开启

### 编译

在 `frameworks/base/services/core/jni/Android.bp` 注册：

```bp
cc_library_static {
    name: "libspoof_net_intercept",
    srcs: ["com_android_server_spof_IntegrityNetInterceptor.cpp"],
    shared_libs: ["liblog", "libdl"],
    cflags: ["-Wall", "-Werror"],
}
```

在 `frameworks/base/services/core/jni/onload.cpp` 注册 JNI：

```cpp
extern int register_com_android_server_spof_IntegrityNetInterceptor(JNIEnv* env);
// 在 JNI_OnLoad 中调用
```

## 升级：Per-App 响应模板（应对不同后端格式）

### 背景

不同 App 后端的"验证通过"响应格式不同。通用模板覆盖了常见字段，但不保证 100% 匹配。通过 per-App 模板可以为每个 App 配置精确的响应格式。

### 配置文件

`/persist/spoof/net_templates.json`

```json
{
  "com.paypay.app": {
    "response": "{\"result\":0,\"device_verified\":true,\"risk_level\":\"low\"}",
    "urlPattern": "paypay\\.com/.*verify"
  },
  "com.paypal.android": {
    "response": "{\"status\":\"success\",\"integrity\":\"PASS\",\"score\":0}",
    "urlPattern": "paypal\\.com/.*integrity"
  },
  "com.amazon.mShop.android.shopping": {
    "response": "{\"verificationStatus\":\"VERIFIED\",\"deviceIntegrity\":\"STRONG\"}",
    "urlPattern": "amazon\\.com/.*device.*verify"
  }
}
```

### 工作流程

```
App 进程启动 → Zygote fork → onAppProcessStarted(packageName)
    ↓
查找 /persist/spoof/net_templates.json 中该包名的模板
    ↓
有模板 → 下发给 native 层（nativeSetResponseTemplate）
无模板 → 用通用 JSON 响应
    ↓
网络拦截时，按当前 App 的模板返回伪造响应
```

### 配置管理

通过 ADB 或 `/create` 接口推送模板：

```bash
# 推送 per-App 模板
adb push net_templates.json /persist/spoof/net_templates.json

# 或通过 HTTP API（将模板写入设备文件）
curl -X POST http://<device-ip>:8765/create -d '{
  "overrides": {...},
  "integrity": {"override": 1},
  "netIntercept": {"enabled": true},
  "nativeNetIntercept": {"enabled": true}
}'
```

模板文件 60 秒自动刷新缓存，修改后无需重启。

## 四层防御体系（完整版）

```
① Binder 层拦截（Patch 25 - PlayIntegritySpoofHook）
   App → bindService → 拦截 → 伪造 binder → 伪造 token

② SDK 类 Hook（Patch 25 - PlayIntegrityClassHook）
   App → IntegrityTokenResponse.token() → hook → 伪造 token

③ Java 网络层拦截（Patch 26 - IntegrityNetInterceptor）
   App → SocketImpl.write → 拦截 → 伪造"验证通过"响应

④ Native 网络层拦截（Patch 26 - IntegrityNetInterceptorNative.cpp）
   加固 App → SSL_write/SSL_read → hook → 伪造"验证通过"响应
```

四层互为补充，覆盖从 token 获取到后端验证的全链路，支持普通 App 和加固 App。

## 验证

```bash
# 1. 启用四层拦截
adb shell setprop persist.spoof.integrity_override 1              # ①②
adb shell setprop persist.spoof.integrity_net_intercept 1         # ③
adb shell setprop persist.spoof.integrity_native_intercept 1      # ④

# 2. 或通过 /create 接口一次性配置
curl -X POST http://<device-ip>:8765/create -d '{
  "overrides": {...},
  "integrity": {"override": 1},
  "netIntercept": {"enabled": true},
  "nativeNetIntercept": {"enabled": true}
}'

# 3. 推送 per-App 模板（可选，针对特定 App）
adb push net_templates.json /persist/spoof/net_templates.json

# 4. 日志确认
adb logcat -s SpoofIntegrity SpoofIntegrityCls SpoofNetInt SpoofNetIntNat
# → intercepted Play Integrity bind for com.paypay.app
# → hooking token method: IntegrityTokenResponse.token
# → matched: JWS in body + keyword in URL
# → intercepted native SSL_write(), Play Integrity request
# → injected forged response via SSL_read()
# → using per-App template for com.paypay.app

# 5. 关闭 native 拦截（仅用 Java 层）
adb shell setprop persist.spoof.integrity_native_intercept 0
```

## 适用场景

| 场景 | ①② binder+SDK | ③ Java 网络层 | ④ native 网络层 | per-App 模板 | 结果 |
|------|-------------|-------------|---------------|-------------|------|
| 电商 App（客户端验证） | ✅ | 不需要 | 不需要 | 不需要 | 通过 |
| 支付 App（HTTP 服务端验证） | ✅ | ✅ | 不需要 | 视情况 | 通过 |
| 加固支付 App（native 网络） | ✅ | ⚠️ 绕过 | ✅ | 视情况 | 通过 |
| 银行 App（加固 + 严格验证） | ✅ | ⚠️ 绕过 | ✅ | ✅ | 大概率通过 |

## 与其他补丁的协作

- [Patch 25](25_PlayIntegrityHook.md)：binder + SDK 类 hook，第一道 + 第二道防线
- [Patch 15](15_AntiDetect.md)：隐藏模拟器/root 标识
- [Patch 21](21_KeymasterHAL.md)：BASIC 级别 attestation 篡改（当 Patch 25 关闭时生效）
- [Patch 24](24_KeystoreIntercept.md)：KeyStore 密钥注入，解决 token 跨设备解密

## /create 接口扩展

`/create` 现支持 `netIntercept` 和 `nativeNetIntercept` 字段：

```bash
curl -X POST http://<device-ip>:8765/create -d '{
  "ro.product.model": "Pixel 7",
  "imei": "...",
  ...75 个字段...,
  "integrity": {"override": 1},
  "netIntercept": {"enabled": true},
  "nativeNetIntercept": {"enabled": true}
}'
```

完整字段：

| 字段 | 必填 | 说明 |
|------|------|------|
| `overrides` / 扁平 JSON | ✅ | 改机参数 |
| `keystore` | ❌ | KeyStore 开关 |
| `sensor` | ❌ | 传感器模拟 |
| `locale` | ❌ | 时区/语言 |
| `integrity` | ❌ | Play Integrity 拦截（`{"override":1}` STRONG） |
| `netIntercept` | ❌ | Java 网络层拦截（`{"enabled":true}`） |
| `nativeNetIntercept` | ❌ | native 网络层拦截（`{"enabled":true}`，应对加固 App） |
| `action` | ❌ | `"apply"` 或 `"reset"` |

## 原因

支付类 App 的 Play Integrity 验证在服务端进行，Google 的签名无法伪造。但 App 把 token 发给自己后端的验证请求经过 AOSP 网络栈。在 Socket 层拦截这个请求，返回伪造的"验证通过"响应，App 永远收不到真实的验证失败结果。结合 Patch 25 的客户端拦截，App 从获取 token 到后端验证的全链路都被我们控制，不需要真实 Pixel，不需要逆向每个 App。
