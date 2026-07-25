# 补丁 22：跨设备账号迁移

## 目标文件（2 个新文件）
1. `frameworks/base/services/core/java/com/android/server/spoof/AccountExtractor.java`（新增）
2. `frameworks/base/services/core/java/com/android/server/spoof/AutoLoginHelper.java`（新增）

配套修改：`SpoofManagerService.java` 的 `doBackup` / `doRestore` 末尾各追加一处调用（见下文「集成点」节）。本补丁不修改既有逻辑，仅在备份/还原出口处追加收集与填充步骤。

## 背景

改机系统服务的备份格式 `.spoofpkg`（zip：`manifest.json` + `config.json` + `<pkg>.tar.gz`）当前只含 `/data/data/<pkg>` 数据快照。跨设备还原后电商 App（Amazon、Walmart 等）的登录 token 因以下两类原因必然失效：

1. **设备指纹变化**：ro.product.* / ro.serialno / android_id 等改机值与备份源设备不同，服务端风控判为可疑会话直接吊销 token。
2. **KeyStore 硬件绑定**：Android KeyStore 的非对称密钥由硬件 KEYMASTER / STRONGBOX 派生（强绑定于 SoC），跨设备不可迁移。App 用 KeyStore 加密的 refresh_token / cookie 加密块在新设备无法解密。

> ⚠ KeyStore 硬件绑定无法绕过，token 必然失效。本方案不尝试还原 token，而是「提取 email 明文 → 跨设备还原 → 自动填充 email 加速重登」，把用户从「重新输入邮箱 + 完整密码」简化为「邮箱已填好 + 验证码/重置」。

## 备份格式 v2 manifest 结构

```json
{
  "version": 2,
  "createdAt": 1700000000000,
  "profileName": "pixel_7",
  "packages": ["com.amazon.mShop.android.shopping"],
  "accounts": {
    "com.amazon.mShop.android.shopping": {
      "email": "user@example.com",
      "extractedAt": 1700000000000,
      "source": "amazon_identity_db"
    }
  },
  "backupScope": ["ce", "de", "ext"]
}
```

字段说明：
- `version`：2（v1 = 仅 App 数据快照；v2 = 增加 accounts 字段）
- `accounts`：`Map<pkg, JSONObject>`，键为目标包名，值为 `AccountExtractor` 输出。提取失败的 pkg 不出现在该 Map 中。
- `accounts[pkg].source`：标识 email 来源，便于排查：
  - `amazon_identity_db`：Amazon identity.db → user_identity.email
  - `walmart_credentials_db`：Walmart walmart.db → user_credentials.email
  - `fallback_<db>_<table>`：通用 fallback 命中的 DB 与表
- `backupScope`：v2 预留字段，标记本次备份覆盖的数据域。当前实现仅 `["ce"]`（/data/data，对应 credential-encrypted），后续可扩展 `de`（/data/user_de）、`ext`（/sdcard/Android/data）。本补丁暂不实现多域，字段先写入以保持向前兼容。

## 兼容 v1

还原时按 `manifest.version` 分支：

- `version == 1`：按旧逻辑处理——只还原 `config.json` + `<pkg>.tar.gz`，不读取 `accounts` 字段，不触发 `AutoLoginHelper`。原备份文件无需改动。
- `version == 2`：读取 `accounts` 字段，在 `doRestore` 末尾对每个有 email 的 pkg 调用 `AutoLoginHelper.autoFillAfterRestore(pkg, email)`。

v1 备份在还原阶段不会被改写为 v2，避免破坏备份幂等性。需要 v2 accounts 字段时由用户重新 `cmd spoof backup` 生成新包。

## 集成点

### 节 1：SpoofManagerService.doBackup 末尾调 AccountExtractor.extractAll

目标：`frameworks/base/services/core/java/com/android/server/spoof/SpoofManagerService.java`

修改前（`doBackup` 写完 manifest 之后）：
```java
manifest.put("version", 1);
manifest.put("createdAt", System.currentTimeMillis());
manifest.put("profileName", mConfig.profileName);
JSONArray pkgArr = new JSONArray();
if (pkgs != null) {
    for (String p : pkgs) pkgArr.put(p);
}
manifest.put("packages", pkgArr);
writeZipEntry(zos, "manifest.json", manifest.toString(2));
```

修改后：
```java
manifest.put("version", 2);
manifest.put("createdAt", System.currentTimeMillis());
manifest.put("profileName", mConfig.profileName);
JSONArray pkgArr = new JSONArray();
if (pkgs != null) {
    for (String p : pkgs) pkgArr.put(p);
}
manifest.put("packages", pkgArr);
// 跨设备账号迁移：从 App 数据库提取已登录 email（明文）
Map<String, JSONObject> accounts = AccountExtractor.extractAll(pkgs);
if (!accounts.isEmpty()) {
    manifest.put("accounts", new JSONObject(accounts));
}
manifest.put("backupScope", new JSONArray().put("ce"));
writeZipEntry(zos, "manifest.json", manifest.toString(2));
```

需在 `doBackup` 中先读到 `manifest.json`（当前实现直接构造 manifest，未单独读 manifest——本补丁只是把 version 从 1 改 2 并追加字段，无需修改读取逻辑）。

### 节 2：SpoofManagerService.doRestore 末尾调 AutoLoginHelper.autoFillAfterRestore

目标：`frameworks/base/services/core/java/com/android/server/spoof/SpoofManagerService.java`

修改前（`doRestore` 内，还原 App 数据循环之后、`return true` 之前）：
```java
        for (Map.Entry<String, File> e : pkgTmp.entrySet()) {
            // ... 还原 App 数据 ...
        }
        return true;
    } catch (Exception e) {
        Log.e(TAG, "doRestore failed", e);
        return false;
    }
}
```

修改后：
```java
        for (Map.Entry<String, File> e : pkgTmp.entrySet()) {
            // ... 还原 App 数据 ...
        }
        // 跨设备账号迁移：还原后自动填充 email（v2 manifest）
        try {
            JSONObject manifest = ... ; // 从 ZipInputStream 中读取 manifest.json（见下）
            int ver = manifest != null ? manifest.optInt("version", 1) : 1;
            if (ver >= 2) {
                JSONObject accounts = manifest != null ? manifest.optJSONObject("accounts") : null;
                if (accounts != null) {
                    for (String pkg : accounts.keySet()) {
                        JSONObject acct = accounts.optJSONObject(pkg);
                        if (acct == null) continue;
                        String email = acct.optString("email", null);
                        if (email != null && !email.isEmpty()) {
                            AutoLoginHelper.autoFillAfterRestore(pkg, email);
                        }
                    }
                }
            }
        } catch (Exception ex) {
            Log.w(TAG, "auto fill after restore skipped: " + ex.getMessage());
        }
        return true;
    } catch (Exception e) {
        Log.e(TAG, "doRestore failed", e);
        return false;
    }
}
```

注：当前 `doRestore` 只解析了 `config.json`，未解析 `manifest.json`。本补丁需要额外在 `while ((entry = zis.getNextEntry()) != null)` 循环中识别 `manifest.json` 并缓存到局部变量 `JSONObject manifest`，逻辑与现有 `config.json` 处理方式完全一致。

## AccountExtractor 实现要点

| App 包名 | DB 路径 | 表 | 列 | source 标签 |
|---|---|---|---|---|
| com.amazon.mShop.android.shopping | /data/data/com.amazon.mShop.android.shopping/databases/identity.db | user_identity | email | amazon_identity_db |
| com.walmart.android | /data/data/com.walmart.android/databases/walmart.db | user_credentials | email | walmart_credentials_db |
| 其他（fallback） | 遍历 identity.db / user.db / users.db / accounts.db / login.db / credentials.db / walmart.db | 自动检测含 email 列的表 | email | fallback_\<db\>_\<table\> |

调用约定：
- 通过 `execRoot("sqlite3 <db> <sql>")` 执行（system_server 域有 root），`sqlite3` 路径优先 `/system/bin/sqlite3`，回退 `/system/xbin/sqlite3`。
- 输出经 `EMAIL_PATTERN` 正则校验，过滤 NULL / 脏数据。
- 返回 `JSONObject`：`{pkg, email, extractedAt, source}`。
- **失败返回 null，不抛异常**——任何 Throwable 都被 `catch` 吞掉，仅记录 `Log.w`，保证备份流程不中断。

## AutoLoginHelper 实现要点

监听策略：`dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'` 轮询（每 1500ms），超时默认 60s。
- 不使用 `am monitor`：需常驻子进程且 stdout 持续消费，system_server 内不适合。
- 不使用 `AccessibilityService`：需声明 service + 用户在设置中手动启用，对改机场景过重。

填充流程：
1. `monkey -p <pkg> -c android.intent.category.LAUNCHER 1` 拉起目标 App。
2. 轮询直到前台 Activity 包含登录页 Activity 全名（见下表）或超时。
3. `uiautomator dump /sdcard/window.xml`（失败则尝试 `--compressed`）。
4. 正则匹配第一个 `class="android.widget.EditText"` 节点的 `bounds`，计算中心点 `(cx, cy)`。
5. `input tap cx cy` 获取焦点 → 短暂 sleep 300ms → `input text <email>`。
6. 在 XML 中按 `CONTINUE_TEXTS` 顺序匹配按钮文案（continue / next / sign in / 继续 / 下一步 / 登录），找到后 `input tap` 中心点。

登录页 Activity 配置：

| App 包名 | 登录页 Activity |
|---|---|
| com.amazon.mShop.android.shopping | com.amazon.mShop.android.shopping.activity.SignInActivity |
| com.walmart.android | com.walmart.android.presentation.fragment.SignInFragment |

对外接口：
- `autoFillAfterRestore(pkg, email)`：默认 60s 超时，阻塞返回是否成功。
- `autoFillAfterRestore(pkg, email, timeoutMs)`：自定义超时。
- `getManualGuide(pkg)`：返回 `JSONObject`，含 `steps` 数组与 `note`，供无 root 或自动填充失败时引导用户手动操作。

## 安全提示

- **email 是明文**：备份文件中的 `accounts[pkg].email` 为明文存储。`.spoofpkg` 文件应按敏感数据处理，传输走可信通道（adb / SCP），不要走公共云盘。
- **密码 hash 跨设备无效**：本方案不提取也不还原密码。即使备份中存在密码 hash，跨设备后由于设备指纹 + Salt 变化，hash 也无法直接用于登录，需用户走验证码 / 密码重置流程。
- **不引入额外风险**：`AccountExtractor` 只读不写，`AutoLoginHelper` 仅操作目标 App 自身的登录页 UI，不接触其他 App 数据。
- **越权控制**：`extractAll` / `autoFillAfterRestore` 仅由 `SpoofManagerService` 内部调用，调用前已通过 `enforceManage()` 校验 `MANAGE_SPOOF` 权限或 shell/root uid。

## 限制

1. **KeyStore 硬件绑定无法绕过**：token 必然失效，本方案是「自动填充 email 加速重登」，不是无感登录。
2. **登录页 UI 变更会破坏匹配**：Amazon / Walmart 改版登录页 Activity 名或 EditText class 后，`AutoLoginHelper` 需要同步更新 `LOGIN_ACTIVITIES` 与正则。
3. **`uiautomator dump` 在部分 ROM 上需 `--compressed`**：代码已加回退。
4. **设备未 root 不可用**：本方案依赖 system_server 的 root 权限执行 `sqlite3` / `uiautomator` / `input`。普通用户态 App 无法使用。
5. **fallback 命中率有限**：通用 fallback 仅扫常见 DB 文件名，且要求列名恰好为 `email`。App 若用别名（如 `login_email`、`user_name`）需扩列。

## 验证方法

```bash
# 1. 在源设备生成 v2 备份
adb shell cmd spoof backup /persist/spoof/backups/test.spoofpkg com.amazon.mShop.android.shopping

# 2. 检查 manifest.json 含 accounts 字段
adb shell unzip -p /persist/spoof/backups/test.spoofpkg manifest.json
# 期望输出含 "version": 2 与 "accounts" 节点

# 3. 在目标设备还原
adb shell cmd spoof restore /persist/spoof/backups/test.spoofpkg

# 4. 观察日志（自动填充应触发）
adb logcat -s AutoLoginHelper:S AccountExtractor:S SpoofManagerService:S
# 期望看到 "autoFill start pkg=..." 与 "autoFill done pkg=... clicked=true"
```

## 原因

跨设备迁移场景下，单纯还原 `/data/data/<pkg>` 数据快照对电商 App 无效——服务端会话因设备指纹变化失效，本地加密凭据因 KeyStore 硬件绑定无法解密。本补丁采用「降级策略」：把不可还原的部分（token / 加密凭据）让位给 App 自身的重登流程，把可还原的部分（email 明文）通过 UI 自动化预填，最小化用户交互成本。`AccountExtractor` 在备份侧收集信息写入 manifest v2，`AutoLoginHelper` 在还原侧消费，二者解耦——即使 `AutoLoginHelper` 因 UI 改版失败，备份仍可用，用户手动输入邮箱即可。
