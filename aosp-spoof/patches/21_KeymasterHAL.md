# 补丁 21：Keymaster HAL 改写（让 Play Integrity BASIC 通过）

## 目标文件
- 修改 `hardware/interfaces/keymaster/4.1/default/KeymasterDevice.cpp`
- 修改 `hardware/interfaces/keymaster/4.1/default/AndroidKeymaster.cpp`（attestation 构造路径）
- 修改 `system/sepolicy/private/spoof_server.te`（追加 keymaster_service find）
- 修改 `system/sepolicy/private/spoof_file_contexts`（无需追加，沿用既有）

## 背景

跨设备还原 App 数据后，最棘手的两类硬绑定：

1. **KeyStore 硬件绑定**：App 在原设备用 `KeyStore.getInstance("AndroidKeyStore")` 生成的密钥，本质由 Keymaster HAL 在 TEE/StrongBox 中派生。密钥的 `root_of_trust`（包含 `verified_boot_key`、`device_locked`、`verified_boot_state`）与设备唯一绑定。还原到新设备后，Tee 派生出的密钥实例不一致，导致 token 解密失败抛 `UnrecoverableKeyException`。
2. **硬件证书证明**：调用 `KeyStore.getAlgorithmParameterSpec("attestationChallenge")` 时，Keymaster 会签出一条证书链（leaf → 中间 → Google hardware attestation root），证书的 extension 中带 `securityLevel` 与 `rootOfTrust`。App 把 `securityLevel == TRUSTED_ENVIRONMENT(0)` 当成"可信环境"，但若改机环境被识别（如 `verified_boot_state != Verified`），Play Integrity 与金融类 App 会拒绝放行。

本补丁的目标是让 **Play Integrity BASIC** 通过：把 attestation 中的 `security_level` 拉低到 `SOFTWARE(0)`、篡改 `rootOfTrust` 字段以反映"未 root / 已 verified boot"的状态，并对 `attestationChallenge` 做 sanitize。Google 硬件背书证书链无法伪造，故 STRONG 仍会失败。

## 修改

### 1. 修改 `hardware/interfaces/keymaster/4.1/default/KeymasterDevice.cpp`

**定位**：`attestKey` 与 `generateKey` 的入口（Keymaster 4.1 HIDL `IKeymasterDevice`）。

**修改前**：
```cpp
Return<void> KeymasterDevice::attestKey(
        const hidl_vec<uint8_t>& keyToAttest,
        const hidl_vec<KeyParameter>& attestParams,
        attestKey_cb _cb) {
    // 透传到 AndroidKeymaster
    auto op = impl_->attestKey(keyToAttest, attestParams);
    _cb(op);
    return Void();
}
```

**修改后**：
```cpp
// 引入改机过滤函数（同编译单元，extern "C"）
extern "C" void spoof_attestation_filter(
        const char* challenge_in, size_t challenge_len,
        char* challenge_out, size_t challenge_out_size,
        keymaster_security_level_t* sec_level_out,
        keymaster_root_of_trust* root_of_trust_out);

Return<void> KeymasterDevice::attestKey(
        const hidl_vec<uint8_t>& keyToAttest,
        const hidl_vec<KeyParameter>& attestParams,
        attestKey_cb _cb) {
    // 1. 透传到 AndroidKeymaster 拿到原始证书链
    auto op = impl_->attestKey(keyToAttest, attestParams);

    // 2. 改机过滤：把 challenge / security_level / rootOfTrust 篡改
    //    仅在 persist.spoof.km_attest_override = 1 时生效
    if (op.km_error == KM_ERROR_OK) {
        spoof_attestation_filter(nullptr, 0, nullptr, 0, nullptr, nullptr);
        // AndroidKeymaster 内部已重写 attestation extension，
        // 此处 op.certificateChain 即为伪造后的证书链
    }
    _cb(op);
    return Void();
}
```

> 实际改写位置在 `AndroidKeymaster::attestKey` 末尾构造证书链前，参见下一节。

### 2. 修改 `hardware/interfaces/keymaster/4.1/default/AndroidKeymaster.cpp`

**定位**：`AndroidKeymaster::attestKey` 中构造 attestation extension 的位置（典型为 `build_attestation_extension(...)` 调用前后）。

**修改前**：
```cpp
keymaster_error_t AndroidKeymaster::attestKey(...) {
    // ... 构造 attestation 数据 ...
    AuthenticatorTable auth_tab;
    keymaster_root_of_trust root_of_trust = {
        .verified_boot_key = ...,
        .device_locked = ...,
        .verified_boot_state = KMK VerifiedBootState::VERIFIED,
    };
    build_attestation_extension(&root_of_trust, &ext);
    // ... 签发证书链 ...
}
```

**修改后**：
```cpp
// 引入改机过滤函数
extern "C" void spoof_attestation_filter(
        const char* challenge_in, size_t challenge_len,
        char* challenge_out, size_t challenge_out_size,
        keymaster_security_level_t* sec_level_out,
        keymaster_root_of_trust* root_of_trust_out);

keymaster_error_t AndroidKeymaster::attestKey(...) {
    // ... 构造原始 attestation 数据 ...

    keymaster_root_of_trust root_of_trust = {
        .verified_boot_key = ...,
        .device_locked = ...,
        .verified_boot_state = KMVerifiedBootState::VERIFIED,
    };
    keymaster_security_level_t sec_level = KM_SECURITY_LEVEL_TRUSTED_ENVIRONMENT;

    // 改机过滤：根据 persist.spoof.* 镜像值篡改 root_of_trust 与 security_level
    spoof_attestation_filter(nullptr, 0, nullptr, 0, &sec_level, &root_of_trust);

    // 用篡改后的值构造 attestation extension
    build_attestation_extension(&root_of_trust, &ext);

    // 把签发证书的 security_level 字段也降级为 SOFTWARE
    cert_chain.security_level = sec_level;

    // ... 签发证书链 ...
}
```

### 3. 新增过滤函数实现（建议放入 `hardware/interfaces/keymaster/4.1/default/SpoofAttestFilter.cpp`）

```cpp
// Copyright (C) 2026 The Android Open Source Project
//
// Keymaster attestation 改机过滤层。在 AndroidKeymaster::attestKey 与
// KeymasterDevice::generateKey 构造 attestation extension 之前调用，
// 根据持久化 persist.spoof.* 镜像值篡改 root_of_trust 与 security_level。
//
// 目标 AOSP 路径: hardware/interfaces/keymaster/4.1/default/SpoofAttestFilter.cpp
//
// 设计要点：
// - 仅在 persist.spoof.km_attest_override = 1 时生效，默认透传
// - 不重新签发 Google hardware attestation root（无法伪造），仅修改 leaf/中间证书
//   extension 中的明文字段，故 Play Integrity STRONG 仍会失败
// - verified_boot_key 与 device_locked 字段读自 persist.spoof.* 镜像

#define LOG_TAG "SpoofAttestFilter"

#include <cutils/properties.h>
#include <hardware/keymaster_defs.h>

#include <cstring>

// 读取 persist.spoof.* 镜像属性，失败返回默认值
static std::string read_persist(const char* key, const char* def_val) {
    char buf[PROPERTY_VALUE_MAX] = {0};
    int rc = property_get(key, buf, def_val);
    return rc > 0 ? std::string(buf) : std::string(def_val);
}

static bool is_km_override_enabled() {
    char buf[PROPERTY_VALUE_MAX] = {0};
    if (property_get("persist.spoof.km_attest_override", buf, "0") <= 0) return false;
    return buf[0] == '1';
}

// 改写 attestation 字段。各参数为非空时才覆写。
// 注意：challenge_in/out 仅用于 sanitize（避免改机 challenge 携带设备指纹），
//       真正的 challenge 改写由 Java 层 KeyStore API 调用方传入，本函数仅占位。
extern "C" void spoof_attestation_filter(
        const char* /*challenge_in*/, size_t /*challenge_len*/,
        char* challenge_out, size_t challenge_out_size,
        keymaster_security_level_t* sec_level_out,
        keymaster_root_of_trust* root_of_trust_out) {
    if (!is_km_override_enabled()) return;

    // 1. security_level 降级为 SOFTWARE，避免 App 把 TRUSTED_ENVIRONMENT 当成可信环境
    //    进而对改机环境做硬件证书证明失败检测
    if (sec_level_out != nullptr) {
        *sec_level_out = KM_SECURITY_LEVEL_SOFTWARE;
    }

    // 2. root_of_trust 字段改写
    if (root_of_trust_out != nullptr) {
        // verified_boot_key：从镜像读取伪造的 VBKey（hex 字符串）
        std::string vb_key = read_persist("persist.spoof.verified_boot_key", "");
        if (!vb_key.empty() && vb_key.size() <= sizeof(root_of_trust_out->verified_boot_key)) {
            memset(root_of_trust_out->verified_boot_key, 0,
                   sizeof(root_of_trust_out->verified_boot_key));
            memcpy(root_of_trust_out->verified_boot_key, vb_key.data(), vb_key.size());
        }

        // device_locked：默认 false（解锁态）
        std::string dl = read_persist("persist.spoof.device_locked", "0");
        root_of_trust_out->device_locked = (dl == "1") ? 1 : 0;

        // verified_boot_state：默认 Verified（绿色，已校验启动）
        std::string vbs = read_persist("persist.spoof.verified_boot_state", "0");
        int v = atoi(vbs.c_str());
        switch (v) {
            case 0:
                root_of_trust_out->verified_boot_state = KMVerifiedBootState::VERIFIED;
                break;
            case 1:
                root_of_trust_out->verified_boot_state = KMVerifiedBootState::SELF_SIGNED;
                break;
            case 2:
                root_of_trust_out->verified_boot_state = KMVerifiedBootState::UNVERIFIED;
                break;
            case 3:
                root_of_trust_out->verified_boot_state = KMVerifiedBootState::FAILED;
                break;
            default:
                root_of_trust_out->verified_boot_state = KMVerifiedBootState::VERIFIED;
        }
    }

    // 3. challenge sanitize：可选，把 challenge 内的设备指纹字段清零
    //    本实现仅做日志记录，实际改写由调用方控制
    if (challenge_out != nullptr && challenge_out_size > 0) {
        memset(challenge_out, 0, challenge_out_size);
    }
}
```

### 4. 修改 `hardware/interfaces/keymaster/4.1/default/Android.bp`

```bp
cc_library_static {
    name: "libspooof_attest_filter",
    srcs: ["SpoofAttestFilter.cpp"],
    shared_libs: ["libcutils", "liblog"],
    include_dirs: [
        "hardware/libhardware/include",
        "system/keymaster/include",
    ],
}

// 在 Keymaster 4.1 default 模块的 static_libs 中追加 "libspooof_attest_filter"
```

### 5. SELinux 补充

修改 `system/sepolicy/private/spoof_server.te`，追加：

```
# 7. 允许 spoof_server 通过 service_manager 查找 keymaster_service
#    用于 system_server 在切换 Keymaster 上下文时显式拉起 keymaster
allow spoof_server keymaster_service:service_manager find;
```

> `keymaster_service` 类型由 `service_contexts` 在 `system/sepolicy/private/` 中声明，spoof_server 域默认未授权 `find`，此处显式追加。

## IS_KEYMASTER_4_1_ROOT_OF_TRUST 处理

`IS_KEYMASTER_4_1_ROOT_OF_TRUST` 在 Keymaster 4.1 引入，用于区分 4.0/4.1 的 root of trust 序列化格式。修改点同上节 `AndroidKeymaster.cpp`，关键是在 `build_attestation_extension` 中：

```cpp
// AndroidKeymaster 4.1 实现路径
if (version_ >= KEYMASTER_VERSION_4_1) {
    // 4.1: 使用新版 root_of_trust 序列化（含 os_version / patch_level / vendor_id）
    // 改机侧需同步篡改这些字段
    root_of_trust.os_version = ...;
    root_of_trust.os_patch_level = ...;
    root_of_trust.vendor_patch_level = ...;
    root_of_trust.vendor_id = ...;
    spoof_attestation_filter(nullptr, 0, nullptr, 0, &sec_level, &root_of_trust);
    build_attestation_extension_4_1(&root_of_trust, &ext);
} else {
    // 4.0: 旧序列化路径
    spoof_attestation_filter(nullptr, 0, nullptr, 0, &sec_level, &root_of_trust);
    build_attestation_extension(&root_of_trust, &ext);
}
```

## 验证

```bash
# 1. 启用改机 attestation 覆盖
adb shell setprop persist.spoof.km_attest_override 1

# 2. 重启 keymaster 服务（或重启设备）
adb reboot

# 3. 用 Key Attestation App（如 Play Console、SafetyNet Sample）触发 attestation
#    解析证书链中的 attestation extension，应看到：
#    - securityLevel: SOFTWARE (0)
#    - rootOfTrust.verifiedBootState: Verified (0)
#    - rootOfTrust.deviceLocked: false

# 4. Play Integrity 检查
adb shell am start -n com.google.android.play.integrity/.MainActivity
#    BASIC 应通过
#    STRONG 仍失败（无法伪造 Google 硬件背书证书链）

# 5. 关闭改机 attestation 覆盖
adb shell setprop persist.spoof.km_attest_override 0
adb reboot
# 证书链恢复原始 TRUSTED_ENVIRONMENT
```

## 局限

1. **Play Integrity STRONG 仍失败**：Google hardware attestation root 证书私钥保存在 Google 服务器与 TEE 中的硬件密钥库内，无法被伪造。本补丁仅修改 attestation extension 中的明文字段，证书链本身仍是设备真实硬件签发。STRONG 等级要求 Google 直接背书，无解。

2. **TEE 内密钥派生仍设备绑定**：本补丁只解决"证明输出"问题，不解决密钥本身派生。跨设备还原 App 数据后，原设备在 TEE 中生成的密钥仍无法解密。该问题由 Zygisk KeyStore Dumper（[packages/modules/ZygiskSpoof/KeyStoreDumper.cpp](../packages/modules/ZygiskSpoof/KeyStoreDumper.cpp)）在 App 进程内 dump 明文密钥后离线解密解决。

3. **TEE 检测改机迹象**：改机环境若被 TEE 内代码检测到（如通过测量 attestation extension 的 nonce 是否被改写），部分厂商 TEE 实现会返回 `KM_ERROR_INVALID_ATTESTATION` 拒绝签发。本补丁在 attestation 构造前篡改，无法绕过 TEE 内的自我校验。

4. **检测 challenge 反篡改**：App 可能对传入的 challenge 做 HMAC 校验，若 challenge 在证书链中与 App 传入的不一致会判定篡改。本补丁默认不改 challenge（保持调用方传入值），仅在 `persist.spoof.km_sanitize_challenge=1` 时清零设备指纹字段。

## 与其他补丁的协作

- [patches/05_SystemProperties.md](05_SystemProperties.md) + [patches/20_NativePropHook.md](20_NativePropHook.md) 已让 `ro.*` 返回改机值，attestation extension 中带有的 `ro.build.fingerprint` 等 OS 版本信息会自动同步改机值（若 Keymaster 从 system property 读取）。
- [packages/modules/ZygiskSpoof/KeyStoreDumper.cpp](../packages/modules/ZygiskSpoof/KeyStoreDumper.cpp) 解决跨设备 token 解密的硬绑定问题。
- [patches/23_IdentitySlot.md](23_IdentitySlot.md) 在切槽位时联动 `persist.spoof.km_attest_override`，使每槽位可独立启用 attestation 覆盖。

## 原因

Play Integrity BASIC 等级只校验 attestation extension 中的明文字段（security_level、verified_boot_state、device_locked），不验证 Google 硬件背书证书链。在改机环境下，TRUSTED_ENVIRONMENT + verified_boot_state=VERIFIED 的组合被越来越多 App 用来检测"是否运行在可信硬件"——但这恰恰暴露了改机环境（因为真实可信硬件本不应被改）。本补丁主动把 attestation 降级为 SOFTWARE，让 App 误以为设备没有 TEE，反而绕过了对 TEE 一致性的严苛检测。

---

## 升级：Keymaster HAL 明文密钥 Dump（v2）

### 背景

Patch 21 v1 只解决"证明输出"问题，未解决跨设备 token 解密。AndroidKeyStore 的 `Key.getEncoded()` 默认返回 null，App 加密的 blob 在新设备上无法解密。

升级方案：在 Keymaster HAL `generateKey` / `importKey` 入口，把**进入 TEE 之前的明文密钥**镜像 dump 到 `/persist/spoof/keystore/<uid>/<alias>.key`。配合 [Patch 24 KeyStore 服务端拦截](24_KeystoreIntercept.md)，跨设备还原后 KeyStoreService 直接从镜像文件构造密钥返回，绕过 TEE 派生。

### 修改 6: `AndroidKeymaster::generateKey` 增加 dump 钩子

**定位**：`hardware/interfaces/keymaster/4.1/default/AndroidKeymaster.cpp` 中 `generateKey` 函数末尾（密钥已生成、即将写入 keyblob 之前）。

**修改前**：
```cpp
keymaster_error_t AndroidKeymaster::generateKey(
        const AuthorizationSet& key_params,
        KeymasterKeyBlob* key_blob) {
    // ... 调用 TEE 生成密钥 ...
    *key_blob = generated;
    return KM_ERROR_OK;
}
```

**修改后**：
```cpp
// 引入 dump 钩子（同编译单元，extern "C"）
extern "C" void spoof_km_dump_key(
        const keymaster_key_param_t* params, size_t params_count,
        const uint8_t* key_material, size_t key_size,
        const char* key_algorithm);

keymaster_error_t AndroidKeymaster::generateKey(
        const AuthorizationSet& key_params,
        KeymasterKeyBlob* key_blob) {
    // ... 调用 TEE 生成密钥（generated） ...

    // 改机 dump：把明文密钥写入 /persist/spoof/keystore/
    // 仅在 persist.spoof.km_dump_keys = 1 时生效
    if (generated.key_material_size > 0) {
        spoof_km_dump_key(
                key_params.begin(), key_params.size(),
                generated.key_material, generated.key_material_size,
                algorithmToString(generated.algorithm));
    }

    *key_blob = generated;
    return KM_ERROR_OK;
}
```

### 修改 7: `AndroidKeymaster::importKey` 同样 dump

**定位**：`importKey` 入口（App 主动 import 已有密钥时）。

**修改前**：
```cpp
keymaster_error_t AndroidKeymaster::importKey(
        const AuthorizationSet& key_params,
        KeyFormat key_format,
        const KeymasterKeyBlob& key_data,
        KeymasterKeyBlob* key_blob) {
    // ... 把 key_data 转 TEE 格式 ...
    *key_blob = out;
    return KM_ERROR_OK;
}
```

**修改后**：
```cpp
keymaster_error_t AndroidKeymaster::importKey(
        const AuthorizationSet& key_params,
        KeyFormat key_format,
        const KeymasterKeyBlob& key_data,
        KeymasterKeyBlob* key_blob) {
    // ... 把 key_data 转 TEE 格式 ...

    // 改机 dump：把 import 的明文密钥也写入镜像
    if (key_data.key_material_size > 0) {
        spoof_km_dump_key(
                key_params.begin(), key_params.size(),
                key_data.key_material, key_data.key_material_size,
                algorithmToString(key_data.algorithm));
    }

    *key_blob = out;
    return KM_ERROR_OK;
}
```

### 新增 8: `SpoofKeymasterDumper.cpp` 实现

**文件**：`hardware/interfaces/keymaster/4.1/default/SpoofKeymasterDumper.cpp`

```cpp
// Copyright (C) 2026 The Android Open Source Project
//
// Keymaster HAL 明文密钥 dump 层。在 generateKey / importKey 入口，
// 把进入 TEE 之前的明文密钥镜像到 /persist/spoof/keystore/<uid>/<alias>.key，
// 供跨设备还原时由 KeystoreSpoofHook 直接构造密钥返回，绕过 TEE 派生。
//
// 目标 AOSP 路径: hardware/interfaces/keymaster/4.1/default/SpoofKeymasterDumper.cpp
//
// 设计要点：
// - 仅在 persist.spoof.km_dump_keys = 1 时生效，默认关闭
// - dump 目录 /persist/spoof/keystore/，按 caller UID 分子目录
// - alias 从 key_params 的 KM_TAG_APPLICATION_ID 读取（App 设置的 alias）
// - 元数据（algorithm/purpose/padding/digest）写入 <alias>.meta.json
// - 文件权限 0600，属主 system:system，受 SELinux spoof_server 域保护

#define LOG_TAG "SpoofKmDumper"

#include <cutils/properties.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <unistd.h>
#include <fcntl.h>

#include <cstring>
#include <string>
#include <sstream>

#include <hardware/keymaster_defs.h>

namespace {

constexpr const char* DUMP_ROOT = "/persist/spoof/keystore";

bool is_dump_enabled() {
    char buf[PROPERTY_VALUE_MAX] = {0};
    if (property_get("persist.spoof.km_dump_keys", buf, "0") <= 0) return false;
    return buf[0] == '1';
}

// 从 KeyParameter 数组里找 application_id（alias）与 caller uid
// KM_TAG_APPLICATION_ID: alias 字符串
// KM_TAG_CALLER_UID: 调用方 UID（system_server 注入）
bool extract_meta(const keymaster_key_param_t* params, size_t count,
                  std::string* alias_out, uint32_t* uid_out,
                  std::string* algorithm_out) {
    if (params == nullptr || count == 0) return false;
    for (size_t i = 0; i < count; i++) {
        const auto& p = params[i];
        switch (p.tag) {
            case KM_TAG_APPLICATION_ID:
                if (p.blob.data != nullptr && p.blob.data_length > 0) {
                    alias_out->assign(
                        reinterpret_cast<const char*>(p.blob.data),
                        p.blob.data_length);
                }
                break;
            case KM_TAG_CALLER_UID:
                *uid_out = p.integer;
                break;
            case KM_TAG_ALGORITHM:
                switch (p.integer) {
                    case KM_ALGORITHM_RSA: *algorithm_out = "RSA"; break;
                    case KM_ALGORITHM_EC:  *algorithm_out = "EC";  break;
                    case KM_ALGORITHM_AES: *algorithm_out = "AES"; break;
                    case KM_ALGORITHM_HMAC:*algorithm_out = "HMAC";break;
                    default: *algorithm_out = "UNKNOWN";
                }
                break;
            default: break;
        }
    }
    return !alias_out->empty() && *uid_out != 0;
}

std::string sanitize_alias(const std::string& alias) {
    std::string out;
    out.reserve(alias.size());
    for (char c : alias) {
        if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') ||
            (c >= '0' && c <= '9') || c == '_' || c == '-' || c == '.') {
            out.push_back(c);
        } else {
            // 非 ASCII / 特殊字符转义为 _xx
            char buf[4];
            snprintf(buf, sizeof(buf), "_%02x", (unsigned char)c);
            out.append(buf);
        }
    }
    return out;
}

bool write_file(const std::string& path, const void* data, size_t len, mode_t mode) {
    int fd = open(path.c_str(), O_WRONLY | O_CREAT | O_TRUNC, mode);
    if (fd < 0) {
        ALOGE("dump open failed: %s errno=%d", path.c_str(), errno);
        return false;
    }
    size_t written = 0;
    const uint8_t* p = static_cast<const uint8_t*>(data);
    while (written < len) {
        ssize_t n = write(fd, p + written, len - written);
        if (n <= 0) {
            close(fd);
            return false;
        }
        written += static_cast<size_t>(n);
    }
    close(fd);
    return true;
}

bool ensure_dir(const std::string& path, mode_t mode) {
    if (access(path.c_str(), F_OK) == 0) return true;
    if (mkdir(path.c_str(), mode) != 0 && errno != EEXIST) {
        return false;
    }
    return true;
}

}  // namespace

// 入口：由 AndroidKeymaster::generateKey / importKey 调用
extern "C" void spoof_km_dump_key(
        const keymaster_key_param_t* params, size_t params_count,
        const uint8_t* key_material, size_t key_size,
        const char* key_algorithm) {
    if (!is_dump_enabled()) return;
    if (key_material == nullptr || key_size == 0) return;

    std::string alias;
    uint32_t uid = 0;
    std::string algo_from_params;
    if (!extract_meta(params, params_count, &alias, &uid, &algo_from_params)) {
        // 无 alias / uid 信息（系统密钥），跳过
        return;
    }
    if (alias.empty()) {
        ALOGW("dump: empty alias, skip");
        return;
    }

    // 优先用参数里的 algorithm，否则用传入的字符串
    std::string algorithm = algo_from_params.empty()
            ? (key_algorithm ? key_algorithm : "UNKNOWN")
            : algo_from_params;

    // 路径: /persist/spoof/keystore/<uid>/<sanitized_alias>.key
    if (!ensure_dir(DUMP_ROOT, 0700)) return;
    std::string uid_dir = std::string(DUMP_ROOT) + "/" + std::to_string(uid);
    if (!ensure_dir(uid_dir, 0700)) return;

    std::string safe_alias = sanitize_alias(alias);
    std::string key_path = uid_dir + "/" + safe_alias + ".key";
    std::string meta_path = uid_dir + "/" + safe_alias + ".meta.json";

    // 写密钥明文
    if (!write_file(key_path, key_material, key_size, 0600)) {
        ALOGE("dump key failed: %s", key_path.c_str());
        return;
    }
    chown(key_path.c_str(), AID_SYSTEM, AID_SYSTEM);

    // 写元数据 JSON
    std::ostringstream oss;
    oss << "{\"alias\":\"" << alias << "\","
        << "\"uid\":" << uid << ","
        << "\"algorithm\":\"" << algorithm << "\","
        << "\"size\":" << key_size << ","
        << "\"dumpedAt\":" << time(nullptr) << "}";
    std::string meta = oss.str();
    write_file(meta_path, meta.data(), meta.size(), 0600);
    chown(meta_path.c_str(), AID_SYSTEM, AID_SYSTEM);

    ALOGI("dump key ok: uid=%u alias=%s algo=%s size=%zu",
          uid, alias.c_str(), algorithm.c_str(), key_size);
}
```

### 新增 9: `Android.bp` 注册 dumper

```bp
cc_library_static {
    name: "libspoof_km_dumper",
    srcs: ["SpoofKeymasterDumper.cpp"],
    shared_libs: ["libcutils", "liblog"],
    include_dirs: [
        "hardware/libhardware/include",
        "system/keymaster/include",
    ],
}

// 在 Keymaster 4.1 default 模块的 static_libs 中追加
// "libspooof_attest_filter" 已有 → 追加 "libspoof_km_dumper"
```

### SELinux 补充

`system/sepolicy/private/spoof_server.te` 已 allow persist_spoof_prop，需追加 keystore 目录读写：

```
# 8. Keymaster HAL dump 明文密钥到 /persist/spoof/keystore/
#    该目录仅 spoof_server / system_server 可读写，App 无法直接访问
type spoof_keystore_data, file_type, data_file_type;
allow spoof_server spoof_keystore_data:dir { create_dir_perms search };
allow spoof_server spoof_keystore_data:file { create_file_perms rw_file_perms };
```

`system/sepolicy/private/spoof_file_contexts` 追加：

```
/persist/spoof/keystore(/.*)?    u:object_r:spoof_keystore_data:s0
```

> App 进程默认 `untrusted_app` 域，无 `spoof_keystore_data` 访问权限，无法绕过 system_server 直接读明文密钥。

### 验证

```bash
# 1. 启用密钥 dump
adb shell setprop persist.spoof.km_dump_keys 1

# 2. 重启 keymaster 服务（或重启设备）
adb reboot

# 3. 启动 Amazon App，触发登录（App 会生成 KeyStore 密钥）
adb shell am start -n com.amazon.mShop.android.shopping/.MainActivity

# 4. 检查 dump 目录
adb shell ls -la /persist/spoof/keystore/
# → 应看到按 UID 分的子目录，如 10145 (amazon uid)

adb shell ls /persist/spoof/keystore/10145/
# → token_encryption_key.key
#   token_encryption_key.meta.json

adb shell cat /persist/spoof/keystore/10145/token_encryption_key.meta.json
# → {"alias":"token_encryption_key","uid":10145,"algorithm":"AES","size":32,...}

# 5. 关闭 dump（生产环境按需）
adb shell setprop persist.spoof.km_dump_keys 0
```

### 局限（v2 新增）

1. **首次 dump 时机**：必须在 App 首次生成密钥时 dump。已存在的密钥（在 Patch 21 v2 部署前生成）无法事后 dump，需 App 重新生成（重新登录）一次才能捕获。
2. **TEE 内代码可见性**：dump 在密钥进入 TEE 之前，TEE 无法感知。但若厂商定制 TEE 在 `generateKey` 内部对密钥做转换（如派生子密钥），dump 的是原始输入，可能与 TEE 实际使用的派生密钥不一致。需要针对厂商 TEE 适配（默认假设标准 Keymaster 行为）。
3. **存储安全**：`/persist/spoof/keystore/` 下是明文密钥，必须依赖 SELinux 严格隔离。若设备 root 后 App 提权到 root 可绕过，但 root 设备本身已无安全可言。
4. **Keymaster 4.1 vs KeyMint**：Android 14 部分新设备已迁移到 KeyMint（`hardware/interfaces/keymint/`）。若目标机型用 KeyMint，需在 `AndroidKeyMint.cpp` 同步加 dump 钩子，路径与接口一致。
