# 补丁 27：GAID 伪造（归因平台核心 ID）

## 背景

Google Advertising ID（GAID）是 AppsFlyer / Adjust / Singular / Kochava / Tenjin / Airbridge / AppMetrica 等海外归因平台的**核心归因 ID**。

- **来源**：GMS Core（Google Play Services）内部 `IAdvertisingIdService`
- **调用**：App → `AdvertisingIdClient.getAdvertisingIdInfo(context)` → `bindService("com.google.android.gms.ads.identifier.service.START")` → `service.getId()` → 返回 UUID
- **格式**：UUID v4，形如 `xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx`
- **问题**：
  - 无 GMS 设备 → 归因 SDK fallback 到 Android ID，但海外平台要求 GMS 在场，会判定为「无效设备」
  - 有 GMS 设备 → GAID 由 GMS 内部生成，环境切换时不重置
  - 多设备共用 GAID → 归因平台风控判定为同一设备

## 拦截方案

```
App → AdvertisingIdClient.getAdvertisingIdInfo(context)
   → context.bindService(Intent("com.google.android.gms.ads.identifier.service.START"))
   ↑ 在此处拦截（ContextImpl.bindServiceCommon）
   ↓
GaidSpoofHook.maybeIntercept()
   ↓ persist.spoof.gaid_enabled=1 ?
   ├─ 否 → 走原逻辑（真实绑定 GMS）
   └─ 是 → 异步回调 conn.onServiceConnected(FakeGaidBinder)
            ↓
         App 调用 iAdvertisingIdService.getId()
            ↓
         FakeGaidBinder.transact(FIRST_CALL_TRANSACTION)
            ↓
         返回 persist.spoof.gaid_id 中存储的伪造 GAID
```

**优势**：
- 不需要 GMS 真实在场（适合无 GMS 的 AOSP）
- 不需要逆向 GMS 内部 AIDL（直接重写 `transact()`）
- 跨进程通用（framework 层修改覆盖所有 App）
- 持久化到 property，survive 重启

---

## 一、新增文件

### `frameworks/base/core/java/android/spoof/GaidSpoofHook.java`

framework 层 hook（App 进程可访问），拦截 `ContextImpl.bindServiceCommon()`：

```java
public static boolean maybeIntercept(Intent service, ServiceConnection conn, Handler handler) {
    if (conn == null || service == null) return false;
    if (!isEnabled()) return false;  // persist.spoof.gaid_enabled=1

    String action = service.getAction();
    if (!GAID_SERVICE_ACTION.equals(action)) return false;  // com.google.android.gms.ads.identifier.service.START

    String gaid = SystemProperties.get("persist.spoof.gaid_id");
    if (gaid == null || gaid.isEmpty()) return false;

    boolean lat = "1".equals(SystemProperties.get("persist.spoof.gaid_lat"));
    IBinder fakeBinder = new FakeGaidBinder(gaid, lat);
    ComponentName cn = new ComponentName("com.google.android.gms",
            "com.google.android.gms.ads.identifier.service.GaidService");

    Handler h = handler != null ? handler : new Handler(Looper.getMainLooper());
    h.post(() -> conn.onServiceConnected(cn, fakeBinder));
    return true;
}
```

`FakeGaidBinder` 重写 `transact()`，按 GMS 内部 AIDL 约定返回伪造值：

```java
@Override
public boolean transact(int code, Parcel data, Parcel reply, int flags) {
    // IAdvertisingIdService 约定：
    //   FIRST_CALL_TRANSACTION   = getId() → String
    //   FIRST_CALL_TRANSACTION+1 = isLimitAdTrackingEnabled() → boolean
    if (code == IBinder.FIRST_CALL_TRANSACTION) {
        reply.writeNoException();
        reply.writeString(mGaid);
        return true;
    }
    if (code == IBinder.FIRST_CALL_TRANSACTION + 1) {
        reply.writeNoException();
        reply.writeInt(mLat ? 1 : 0);
        return true;
    }
    return false;
}
```

---

## 二、修改现有文件

### `frameworks/base/core/java/android/app/ContextImpl.java`

在 `bindServiceCommon()` 入口处插入 GaidSpoofHook 调用。

#### 修改前

```java
private boolean bindServiceCommon(Intent service, ServiceConnection conn, int flags,
        Handler handler, String packageName, int userId) {
    // 原逻辑：IServiceConnection.bindService(...)
}
```

#### 修改后

```java
private boolean bindServiceCommon(Intent service, ServiceConnection conn, int flags,
        Handler handler, String packageName, int userId) {
    // GAID 伪造：拦截 GMS Advertising ID Service 绑定
    if (android.spoof.GaidSpoofHook.maybeIntercept(service, conn, handler)) {
        return true;  // 已拦截，跳过真实 bindService
    }
    // 原逻辑
}
```

---

## 三、param-server 端

### 3.1 生成 GAID

`internal/generator/id_gen.go` 新增 `GenGAID()`：

```go
func GenGAID() (string, error) {
    b := make([]byte, 16)
    for i := range b {
        n, err := rand.Int(rand.Reader, big.NewInt(256))
        if err != nil { return "", err }
        b[i] = byte(n.Int64())
    }
    b[6] = (b[6] & 0x0F) | 0x40  // version 4
    b[8] = (b[8] & 0x3F) | 0x80  // variant 10xx
    return fmt.Sprintf("%x-%x-%x-%x-%x",
        b[0:4], b[4:6], b[6:8], b[8:10], b[10:16]), nil
}
```

### 3.2 输出字段

生成 JSON 中新增 `gaid` 字段（第 76 项）：

```json
{
  "ro.product.model": "Pixel 7",
  "imei": "...",
  "android_id": "...",
  "gaid": "550e8400-e29b-41d4-a716-446655440000",
  ...
}
```

### 3.3 持久化与去重

- `issued_params` 表新增 `gaid` 列（`schema.sql`）
- `Store.Record()` 写入 `gaid`
- `Store.ExistsExtra("gaid", value)` 单独查重
- `Generator.checksum()` 包含 GAID
- 生成失败重试时 GAID 会重新生成

---

## 四、设备端 /create 接口

POST `/create` 时，`gaid` 字段从 param-server JSON 中自动读取（扁平直传模式），无需额外配置：

```bash
# 1. param-server 生成（自动含 gaid）
curl -s -H "X-API-Key: <key>" \
    "http://<param-server>:8000/api/v1/profiles/random?country=us&lat=37.7749&lon=-122.4194" \
    > params.json

# 2. 原样下发到设备（gaid 自动被识别并设置到 property）
curl -X POST -H "Content-Type: application/json" \
    http://<device-ip>:8765/create -d @params.json
# → {"ok":true,"overrideCount":75,"gaid":true,...}
```

设备端 `/create` 收到 `gaid` 字段后：

```java
String gaid = req.optString("gaid", null);
if (gaid != null && !gaid.isEmpty()) {
    SystemProperties.set("persist.spoof.gaid_enabled", "1");
    SystemProperties.set("persist.spoof.gaid_id", gaid);
    SystemProperties.set("persist.spoof.gaid_lat", "0");  // LAT 关闭，归因才能拿到 ID
}
```

**备份还原时**：`gaid` 存在 `/persist/spoof/` 中，survive 恢复出厂，跨设备迁移自动带过去（`/persist` 分区被备份）。

---

## 五、归因平台兼容性

| 平台 | 是否依赖 GAID | 当前能否过 |
|------|--------------|-----------|
| **AppsFlyer** | ✓ 核心依赖 | ✅ 能过 |
| **Adjust** | ✓ 核心依赖 | ✅ 能过 |
| **Singular** | ✓ 核心依赖 | ✅ 能过 |
| **Kochava** | ✓ 核心依赖 | ✅ 能过 |
| **Tenjin** | ✓ 核心依赖 | ✅ 能过 |
| **Airbridge** | ✓ 核心依赖 | ✅ 能过 |
| **AppMetrica** | ✓ 核心依赖 | ✅ 能过 |
| **Linkrunner** | ✓ 核心依赖 | ✅ 能过 |
| TalkingData | ✗ 国产，不依赖 | ✅ 已能过（Build/MAC/IMEI） |
| TrackingIO | ✗ 国产，不依赖 | ✅ 已能过 |
| SolarEngine | ✗ 国产，不依赖 | ✅ 已能过 |

> Adjust / Singular / Kochava 还会主动检测 Xposed/Zygisk，需配合 **Patch 28 反 Hook 检测**。

---

## 六、验证

### 6.1 GAID 是否生效

```bash
# 设置一个测试 GAID
adb shell setprop persist.spoof.gaid_enabled 1
adb shell setprop persist.spoof.gaid_id "550e8400-e29b-41d4-a716-446655440000"

# 检查 property
adb shell getprop persist.spoof.gaid_id
# → 550e8400-e29b-41d4-a716-446655440000
```

### 6.2 App 内验证

安装 [Device ID](https://play.google.com/store/apps/details?id=com.evozi.deviceid) 或写一个测试 App 调用 `AdvertisingIdClient.getAdvertisingIdInfo(context)`：

```java
Info info = AdvertisingIdClient.getAdvertisingIdInfo(context);
String gaid = info.getId();  // 应返回 550e8400-e29b-41d4-a716-446655440000
boolean lat = info.isLimitAdTrackingEnabled();  // 应返回 false
```

### 6.3 logcat

```
adb logcat -s GaidSpoofHook
# → I GaidSpoofHook: intercepted GAID bind, gaid=550e8400-***
```

### 6.4 param-server 验证 GAID 已生成且去重

```bash
curl -s -H "X-API-Key: <key>" \
    "http://<param-server>:8000/api/v1/profiles/random?country=us" | jq .gaid
# → "550e8400-e29b-41d4-a716-446655440000"

# 数据库查询
sqlite3 param-server/data/issued.db "SELECT gaid,issued_at FROM issued_params ORDER BY id DESC LIMIT 5"
```

---

## 七、property 一览

| 属性 | 作用 | 默认值 |
|------|------|--------|
| `persist.spoof.gaid_enabled` | 启用 GAID 伪造 | `0` |
| `persist.spoof.gaid_id` | 伪造的 GAID（UUID v4） | 空 |
| `persist.spoof.gaid_lat` | Limit Ad Tracking（1=开启，归因 SDK 拿不到 ID） | `0` |
| `persist.spoof.gaid_pkg` | 限定只对指定包拦截（空=全部） | 空 |
