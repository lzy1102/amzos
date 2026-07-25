# 补丁 24：KeyStore 服务端拦截层（跨设备密钥迁移）

## 目标文件（2 个新文件 + 1 处修改）

1. 新增 `frameworks/base/services/core/java/com/android/server/spoof/KeystoreSpoofHook.java`
2. 新增 `frameworks/base/services/core/java/com/android/server/spoof/KeystoreDumper.java`
3. 修改 `frameworks/base/keystore/java/android/security/KeyStore.java`（拦截 `getKey` / `get` 入口）

配套修改：`SpoofManagerService.doBackup` / `doRestore` 末尾追加 KeyStore 镜像的备份/还原步骤（详见「集成点」节）。本补丁不修改既有 KeyStore 流程，仅在入口处前置一个拦截判断。

## 背景

[patches/21_KeymasterHAL.md](21_KeymasterHAL.md) v2 升级后，Keymaster HAL 在 App 调 `generateKey` / `importKey` 时已把**进入 TEE 之前的明文密钥** dump 到 `/persist/spoof/keystore/<uid>/<alias>.key`，元数据写入 `<alias>.meta.json`（含 `alias` / `uid` / `algorithm` / `size` / `dumpedAt`）。

但 dump 出明文密钥本身无法解决跨设备迁移：App 通过 `KeyStore.getInstance("AndroidKeyStore").getKey(alias, null)` 拿到的还是新设备 TEE 派生的密钥实例，与原设备 dump 的明文不一致。本补丁在 system_server 侧拦截 App 的 `getKey` / `getEntry` 调用，命中镜像文件时**直接构造软件密钥返回**，绕过 TEE 派生。

与 [patches/22_AccountMigration.md](22_AccountMigration.md) 的「email 加速重登」不同，本补丁真正解决跨设备 token 解密：还原镜像后，App 用同一个软件密钥解密原设备加密的 refresh_token / cookie，**账号无需重新登录**。

## 修改

### 1. 修改 `frameworks/base/keystore/java/android/security/KeyStore.java`

**定位**：`KeyStore.get(String alias)` 与 `KeyStore.getKey(String alias, char[] password)` 入口。AOSP 14 中 `android.security.KeyStore` 是 framework 与 keystore 守护进程交互的入口类，所有 App 侧 `KeyStore.getInstance("AndroidKeyStore").getKey(...)` 最终都走这里。

**修改前**：
```java
public Key getKey(String alias, char[] password) throws KeyStoreException {
    // ...直接走 TEE 派生逻辑...
    return ...;
}
```

**修改后**：
```java
public Key getKey(String alias, char[] password) throws KeyStoreException {
    // 改机拦截：命中 /persist/spoof/keystore/<uid>/<alias>.key 镜像时
    // 直接返回软件密钥，绕过 TEE 派生。仅在 persist.spoof.km_intercept_keys=1
    // 时生效，未命中或解析失败返回 null（透传到原逻辑）。
    try {
        int callerUid = Binder.getCallingUid();
        Key spoofed = com.android.server.spoof.KeystoreSpoofHook
                .interceptGetKey(callerUid, alias);
        if (spoofed != null) {
            return spoofed;
        }
    } catch (Throwable t) {
        // 拦截层异常不影响原 KeyStore 流程
    }
    // ...原 TEE 派生逻辑...
    return ...;
}
```

对 `get(String alias)` 同样处理：在入口处先调 `KeystoreSpoofHook.interceptGetKey`，命中则返回非空结果直接 return，未命中透传。

> `KeyStore.java` 在 `frameworks/base/keystore/` 模块，需在该模块的 `Android.bp` 中追加对 `services.core` 的依赖，或将 `KeystoreSpoofHook` 下沉到 keystore 模块自身（推荐前者，因 `services.core` 已是 `system_server` 的一部分，`KeyStore.java` 在 `system_server` 上下文被调用时可访问到该类）。如循环依赖问题，可把 `KeystoreSpoofHook` 单独抽出为 `frameworks/base/spoof/` 静态库，由 `keystore` 与 `services.core` 共同依赖。

### 2. 新增 `KeystoreSpoofHook.java`

见 `frameworks/base/services/core/java/com/android/server/spoof/KeystoreSpoofHook.java`。核心方法：

```java
public static Key interceptGetKey(int callerUid, String alias) {
    if (!isEnabled()) return null;              // persist.spoof.km_intercept_keys=1
    // 1. 路径: /persist/spoof/keystore/<uid>/<sanitized_alias>.key
    // 2. 命中: 读 .meta.json 拿 algorithm, 读 .key 拿明文 byte[]
    // 3. 按 algorithm 构造软件密钥:
    //    AES  → new SecretKeySpec(encoded, "AES")
    //    HMAC → new SecretKeySpec(encoded, "HmacSHA" + bits)
    //    RSA  → KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(encoded))
    //    EC   → KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(encoded))
    // 4. 未命中/解析失败返回 null
}
```

要点：
- `sanitizeAlias` 与 Patch 21 `SpoofKeymasterDumper.cpp::sanitize_alias` 字符级一致（仅保留 `[A-Za-z0-9_.-]`，其余转 `_xx`），否则文件名对不上
- HMAC 的 `bits` 优先取 `meta.size * 8`（dumper 写入的 `size` 是字节数），缺失时退回 `encoded.length * 8`
- 任何异常吞掉返回 null，绝不破坏原 KeyStore 流程
- 仅在 `persist.spoof.km_intercept_keys=1` 时生效，默认关闭

### 3. 新增 `KeystoreDumper.java`

见 `frameworks/base/services/core/java/com/android/server/spoof/KeystoreDumper.java`。两个公开静态方法：

```java
// 打包指定 callerUid 的所有镜像密钥到 outDir/<pkg>/
// 返回 {"pkg":..., "aliases":[...], "dumpedAt":<ts>, "source":"keymaster_hal_dump"}
public static JSONObject dumpPackage(int callerUid, String pkg, File outDir);

// 批量：通过 PackageManager 反查各 pkg 的 uid，逐个调 dumpPackage
// 返回 {pkg1: manifest, pkg2: manifest, ...}，无命中返回 null
public static JSONObject dumpAllPackages(List<String> pkgs, PackageManager pm, File outDir);
```

## 备份格式 v3 manifest 结构

在 v2（[patches/22_AccountMigration.md](22_AccountMigration.md)）基础上追加 `keystore` 字段：

```json
{
  "version": 3,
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
  "backupScope": ["ce", "de", "ext"],
  "keystore": {
    "com.amazon.mShop.android.shopping": {
      "aliases": ["token_encryption_key", "device_id_key"],
      "dumpedAt": 1700000000000,
      "source": "keymaster_hal_dump"
    }
  }
}
```

字段说明：
- `version`：3（v2 = accounts 字段；v3 = 追加 keystore 字段）
- `keystore`：`Map<pkg, manifest>`，键为目标包名，值为 `KeystoreDumper.dumpPackage` 输出。无镜像命中的 pkg 不出现在该 Map 中。
- `keystore[pkg].source`：固定为 `keymaster_hal_dump`，标识密钥来源是 Patch 21 v2 的 HAL dump 路径
- `keystore[pkg].aliases`：dump 出来的 alias 列表（已 sanitize 后的 base 名）

## 兼容 v1 / v2

还原时按 `manifest.version` 分支：

- `version == 1`：旧逻辑——只还原 `config.json` + `<pkg>.tar.gz`，不读取 `accounts` / `keystore` 字段
- `version == 2`：读 `accounts` 字段触发 `AutoLoginHelper`，不读 `keystore` 字段
- `version == 3`：在 v2 基础上读 `keystore` 字段，把 `.spoofpkg` 内 `keystore/<pkg>/` 还原到 `/persist/spoof/keystore/<uid>/`

v1/v2 备份不会被改写为 v3，保持备份幂等性。需要 keystore 迁移时由用户重新 `cmd spoof backup` 生成 v3 包。

## 集成点

### 节 1：SpoofManagerService.doBackup 末尾调 KeystoreDumper.dumpAllPackages

目标：`frameworks/base/services/core/java/com/android/server/spoof/SpoofManagerService.java`

修改后（在 `manifest.put("accounts", accounts);` 之后，`writeZipEntry(zos, "manifest.json", ...)` 之前）：

```java
manifest.put("accounts", accounts);
// KeyStore 镜像备份（v3 新增）：把 /persist/spoof/keystore/<uid>/ 下
// 各 pkg 的明文密钥拷贝到临时目录，再随 .spoofpkg 打包。
JSONObject keystore = new JSONObject();
if (pkgs != null && !pkgs.isEmpty()) {
    try {
        File keystoreTmpDir = File.createTempFile("spoof_ks_", ".tmp");
        keystoreTmpDir.delete();
        keystoreTmpDir.mkdirs();
        keystoreTmpDir.deleteOnExit();
        JSONObject ksAll = KeystoreDumper.dumpAllPackages(
                pkgs, mContext.getPackageManager(), keystoreTmpDir);
        if (ksAll != null) {
            keystore = ksAll;
            // 把 keystoreTmpDir 下每个 <pkg>/ 子目录加入 zip 的 keystore/<pkg>/ 路径
            addDirTreeToZip(zos, keystoreTmpDir, "keystore");
        }
        recursiveDelete(keystoreTmpDir);
    } catch (Throwable t) {
        Log.w(TAG, "KeystoreDumper failed, skip keystore: " + t.getMessage());
    }
}
manifest.put("keystore", keystore);
writeZipEntry(zos, "manifest.json", manifest.toString(2));
```

`addDirTreeToZip(zos, root, "keystore")` 遍历 `root` 下所有文件，写入 zip 时路径前缀为 `keystore/`（即 zip 内 `keystore/<pkg>/<alias>.key`、`keystore/<pkg>/<alias>.meta.json`）。

### 节 2：SpoofManagerService.doRestore 末尾还原 keystore/<pkg>/

修改后（在 `triggerAutoLogin(manifestJson);` 之前）：

```java
// KeyStore 镜像还原（v3）：把 .spoofpkg 内 keystore/<pkg>/ 还原到
// /persist/spoof/keystore/<uid>/。仅当 manifest.version >= 3 且 keystore 字段非空时触发。
restoreKeystoreMirror(manifestJson, zis 阶段已落盘的临时目录);
triggerAutoLogin(manifestJson);
```

`restoreKeystoreMirror` 流程：
1. 检查 `manifestJson.optInt("version") >= 3`，否则跳过
2. 遍历 `manifestJson.optJSONObject("keystore")` 的 key（pkg 列表）
3. 对每个 pkg：
   - 通过 `PackageManager.getApplicationInfo(pkg, 0).uid` 拿目标机上的 uid
   - 从 .spoofpkg 解出的 `keystore/<pkg>/` 临时目录拷贝所有 `.key` / `.meta.json` 到 `/persist/spoof/keystore/<uid>/`
   - `restorecon -R /persist/spoof/keystore/<uid>/` 修正 SELinux 上下文
4. 注意：备份源设备的 uid 可能与目标机不同（同款 App 在不同设备 uid 一般相同，但跨厂商可能不同），**必须按 pkg 反查目标机 uid 落盘**，不能直接拷贝源 uid 子目录

## SELinux

`spoof_server` 域已对 `/persist/spoof/keystore/` 有读写权限（见 [patches/21_KeymasterHAL.md](21_KeymasterHAL.md) 升级节）：

```
type spoof_keystore_data, file_type, data_file_type;
allow spoof_server spoof_keystore_data:dir { create_dir_perms search };
allow spoof_server spoof_keystore_data:file { create_file_perms rw_file_perms };
```

```
/persist/spoof/keystore(/.*)?    u:object_r:spoof_keystore_data:s0
```

无需追加新的 SELinux 规则。`system_server`（`spoof_server` 域）在 `KeystoreSpoofHook` 中读镜像文件、在 `KeystoreDumper` 中写备份临时目录、在 `doRestore` 中写 `/persist/spoof/keystore/<uid>/`，均已被现有规则覆盖。

## 启用

两个开关需同时打开：

```bash
# 1. Keymaster HAL dump 明文密钥到 /persist/spoof/keystore/<uid>/（Patch 21 v2）
adb shell setprop persist.spoof.km_dump_keys 1

# 2. KeyStore 服务端拦截 getKey，命中镜像直接返回软件密钥（Patch 24）
adb shell setprop persist.spoof.km_intercept_keys 1

# 3. 重启使 HAL 与 system_server 重新加载属性
adb reboot
```

> dump 与拦截解耦：dump 是 HAL 层行为（生成时埋点），拦截是 framework 层行为（取用时复用）。生产环境可只开 dump 不开拦截（密钥仍走 TEE，镜像只做离线分析）。

## 验证

```bash
# 1. 源设备：启用 dump + 拦截
adb shell setprop persist.spoof.km_dump_keys 1
adb shell setprop persist.spoof.km_intercept_keys 1
adb reboot

# 2. 源设备：启 Amazon App 触发登录（App 生成 KeyStore 密钥）
adb shell am start -n com.amazon.mShop.android.shopping/.MainActivity
# 等用户登录完成，检查 dump 目录
adb shell ls /persist/spoof/keystore/10145/
# → token_encryption_key.key, token_encryption_key.meta.json

# 3. 源设备：生成 v3 备份
adb shell cmd spoof backup -o /sdcard/amazon.spooofpkg -p com.amazon.mShop.android.shopping
adb shell unzip -l /sdcard/amazon.spooofpkg
# → manifest.json
#   config.json
#   com.amazon.mShop.android.shopping_ce.tar.gz
#   keystore/com.amazon.mShop.android.shopping/token_encryption_key.key
#   keystore/com.amazon.mShop.android.shopping/token_encryption_key.meta.json

# 4. 目标设备：还原
adb push /sdcard/amazon.spooofpkg /data/local/tmp/
adb shell cmd spoof restore /data/local/tmp/amazon.spooofpkg
# 内部流程：
#   - 还原改机配置（ro.* / android_id 等）
#   - 还原 /data/data/com.amazon.mShop.android.shopping/
#   - 把 keystore/com.amazon.mShop.android.shopping/ 还原到
#     /persist/spoof/keystore/<目标机 amazon uid>/

# 5. 目标设备：检查 keystore 镜像已落盘
adb shell ls /persist/spoof/keystore/
# → 10145 (假设目标机 amazon uid 也是 10145)
adb shell ls /persist/spoof/keystore/10145/
# → token_encryption_key.key, token_encryption_key.meta.json

# 6. 启动 Amazon，token 应能解密，账号在线无需重登
adb shell am start -n com.amazon.mShop.android.shopping/.MainActivity
adb logcat | grep -E "KeystoreSpoofHook|AccountExtractor"
# → KeystoreSpoofHook: intercept hit: uid=10145 alias=token_encryption_key algo=AES len=32
# App 直接进入已登录状态
```

## 局限

1. **仅拦截 getKey / getEntry，不拦截 sign / verify**：当前实现只在 App 显式取 Key 时返回软件密钥。部分 App 直接用 `KeyStore.getInstance("AndroidKeyStore").sign(...)` 或 `Signature.initSign` 走 Keymaster `beginOperation` 路径而不显式 `getKey`，此场景下本拦截层不会触发。需扩展到 `KeyStoreOperation` / `IKeyStoreService.begin` 层拦截签名调用。

2. **RSA / EC 私钥假设 PKCS8 编码**：标准 Keymaster `generateKey` 输出的明文 keyblob 是 PKCS8 编码的私钥。若厂商定制 TEE 在 `generateKey` 入口前已对明文做转换（如包装、派生），dump 出的字节可能不是合法 PKCS8，`KeyFactory.generatePrivate` 会抛 `InvalidKeySpecException`，本拦截层会回退到 null 走 TEE（不会崩溃，但跨设备迁移失败）。

3. **已有密钥需 App 重新生成才能 dump**：[patches/21_KeymasterHAL.md](21_KeymasterHAL.md) v2 的 dump 钩子只在 `generateKey` / `importKey` 入口触发。**首次部署 Patch 21 v2 + Patch 24 之前**已存在的密钥无法事后 dump，需 App 重新生成（重新登录一次）才能捕获。这是 dump 时机决定的根本限制，非拦截层问题。

4. **同款 App 跨设备 uid 不一致**：备份源设备的 `<src_uid>` 子目录在目标机上需重定向到 `<dst_uid>`。`KeystoreDumper.dumpAllPackages` 在备份阶段只拷贝 `<src_uid>/` 内容到 `outDir/<pkg>/`（**用 pkg 而非 uid 作目录名**），还原阶段 `doRestore` 通过 `PackageManager` 反查目标机 pkg 的 uid 落盘到 `/persist/spoof/keystore/<dst_uid>/`，规避了 uid 漂移问题。

5. **HMAC bits 推断**：标准 HmacSHA256 / HmacSHA1 / HmacSHA512 由 dumper 的 `meta.size`（字节数）乘 8 得到 bits 拼接算法名。若 dump 时 `size` 字段缺失，回退用 `encoded.length * 8`，对 32 字节 HMAC 推断为 `HmacSHA256`，正确率覆盖主流场景。异常长度（如 20 字节 HmacSHA1 = 160 bits）也能正确推断。

## 与其他补丁的协作

- [patches/21_KeymasterHAL.md](21_KeymasterHAL.md) v2：HAL 层 dump 明文密钥到 `/persist/spoof/keystore/<uid>/`，本补丁的输入数据来源
- [patches/22_AccountMigration.md](22_AccountMigration.md)：v2 accounts 字段。v3 在其基础上追加 keystore 字段。两者互不依赖——accounts 是「email 加速重登」（密码失效场景），keystore 是「密钥直接迁移」（避免密码失效）。生产环境建议同时启用，绝大多数电商 App 启用 keystore 后无需 accounts 兜底
- [patches/23_IdentitySlot.md](23_IdentitySlot.md)：身份槽位是同设备多身份切换，本补丁是跨设备迁移。两者可叠加：槽位切换时也走 keystore 镜像还原路径

## 原因

跨设备 KeyStore 硬绑定是改机系统最难解的硬骨头。Patch 21 v1 通过降级 attestation 解决了「证明输出」问题，但密钥本身仍设备绑定。Patch 21 v2 在 HAL 入口 dump 明文密钥解决了「数据采集」问题，但 dump 出来的明文如果不被 framework 层用到，仍无法解决 App 实际取用密钥时的 TEE 派生问题。本补丁（Patch 24）完成闭环：dump（HAL 入口）→ 备份打包 → 跨设备还原 → framework 拦截取用。三个环节缺一不可。
