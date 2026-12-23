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
//
// 配套：
//   - 调用点见 patches/21_KeymasterHAL.md 升级章节（AndroidKeymaster.cpp 修改 6/7）
//   - SELinux 见 patches/21 的 spoof_keystore_data 类型声明
//   - Java 侧拦截见 KeystoreSpoofHook.java + patches/24_KeystoreIntercept.md

#define LOG_TAG "SpoofKmDumper"

#include <cutils/properties.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <unistd.h>
#include <fcntl.h>
#include <time.h>
#include <errno.h>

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
                  std::string* algorithm_out, std::string* digest_out) {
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
                    case KM_ALGORITHM_RSA:  *algorithm_out = "RSA";  break;
                    case KM_ALGORITHM_EC:   *algorithm_out = "EC";   break;
                    case KM_ALGORITHM_AES:  *algorithm_out = "AES";  break;
                    case KM_ALGORITHM_HMAC: *algorithm_out = "HMAC"; break;
                    default: *algorithm_out = "UNKNOWN";
                }
                break;
            case KM_TAG_DIGEST:
                switch (p.integer) {
                    case KM_DIGEST_SHA1:      *digest_out = "SHA1";   break;
                    case KM_DIGEST_SHA_2_224: *digest_out = "SHA224"; break;
                    case KM_DIGEST_SHA_2_256: *digest_out = "SHA256"; break;
                    case KM_DIGEST_SHA_2_384: *digest_out = "SHA384"; break;
                    case KM_DIGEST_SHA_2_512: *digest_out = "SHA512"; break;
                    default: break;
                }
                break;
            default: break;
        }
    }
    return !alias_out->empty() && *uid_out != 0;
}

// alias 文件名转义：仅保留 [a-zA-Z0-9_.-]，其余转 _xx
std::string sanitize_alias(const std::string& alias) {
    std::string out;
    out.reserve(alias.size());
    for (char c : alias) {
        if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') ||
            (c >= '0' && c <= '9') || c == '_' || c == '-' || c == '.') {
            out.push_back(c);
        } else {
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
// 在密钥进入 TEE 之前，把明文密钥与元数据写入 /persist/spoof/keystore/<uid>/<alias>.{key,meta.json}
extern "C" void spoof_km_dump_key(
        const keymaster_key_param_t* params, size_t params_count,
        const uint8_t* key_material, size_t key_size,
        const char* key_algorithm) {
    if (!is_dump_enabled()) return;
    if (key_material == nullptr || key_size == 0) return;

    std::string alias;
    uint32_t uid = 0;
    std::string algo_from_params;
    std::string digest;
    if (!extract_meta(params, params_count, &alias, &uid, &algo_from_params, &digest)) {
        // 无 alias/uid 的系统密钥静默跳过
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
        << "\"digest\":\"" << digest << "\","
        << "\"size\":" << key_size << ","
        << "\"dumpedAt\":" << static_cast<long long>(time(nullptr)) << "}";
    std::string meta = oss.str();
    write_file(meta_path, meta.data(), meta.size(), 0600);
    chown(meta_path.c_str(), AID_SYSTEM, AID_SYSTEM);

    ALOGI("dump key ok: uid=%u alias=%s algo=%s size=%zu",
          uid, alias.c_str(), algorithm.c_str(), key_size);
}
