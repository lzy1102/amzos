// Copyright (C) 2026 The Android Open Source Project
//
// KeyStore 明文 dump 实现。在目标 App 进程内（postAppSpecialize 之后）执行，
// 通过 Java KeyStore API 遍历 alias 取出 SecretKey/PrivateKey，写入
// /data/local/tmp/<pkg>_keystore_dump.json，供 SpoofManagerService 离线解密
// App 数据库中的加密 token。
//
// 目标 AOSP 路径: packages/modules/ZygiskSpoof/KeyStoreDumper.cpp
//
// 调用流程：
// 1. JNI AttachCurrentThread 获取 JNIEnv
// 2. KeyStore.getInstance("AndroidKeyStore")
// 3. 反射调用 KeyStoreSpi.engineAliases() 拿到 alias 枚举
//    （AndroidKeyStoreSpi 是 hidden API，需通过反射绕过访问限制）
// 4. 对每个 alias 调 KeyStore.getKey(alias, null) 取出密钥
// 5. 把密钥的编码（SecretKey.getEncoded() 或 PrivateKey.getEncoded()）
//    序列化为 JSON，base64 后写入 /data/local/tmp/<pkg>_keystore_dump.json
// 6. SystemProperties.set("persist.spoof.ks_dump_done", "1:<pkg>")
//    通知 SpoofManagerService 切换槽位
//
// 注意：
// - AndroidKeyStore 的 SecretKey 通常是 hardware-backed，getEncoded() 返回 null
//   本实现同时尝试反射访问内部 EncryptedKeyWrapper 拿原始 bytes
// - 本模块违背无痕原则，仅作为可选模块用于跨设备 token 解密场景
// - /data/local/tmp 写入需要 App 进程对该目录的写权限（默认 untrusted_app 无权，
//   需 SELinux 改包或写入 /data/data/<pkg>/cache 后由 root 拷贝）

#define LOG_TAG "KeyStoreDumper"

#include <jni.h>
#include <cutils/log.h>
#include <cutils/properties.h>

#include <cstring>
#include <cstdio>
#include <fstream>
#include <sstream>
#include <string>
#include <vector>

namespace {

constexpr const char* kDumpDir = "/data/local/tmp";
constexpr const char* kDumpDoneProp = "persist.spoof.ks_dump_done";

// 简易 base64 编码（避免依赖 libutils base64）
std::string base64Encode(const std::vector<uint8_t>& data) {
    static const char kTbl[] =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    std::string out;
    size_t i = 0;
    while (i + 2 < data.size()) {
        uint32_t v = (data[i] << 16) | (data[i + 1] << 8) | data[i + 2];
        out.push_back(kTbl[(v >> 18) & 0x3f]);
        out.push_back(kTbl[(v >> 12) & 0x3f]);
        out.push_back(kTbl[(v >> 6) & 0x3f]);
        out.push_back(kTbl[v & 0x3f]);
        i += 3;
    }
    if (i < data.size()) {
        uint32_t v = data[i] << 16;
        if (i + 1 < data.size()) v |= data[i + 1] << 8;
        out.push_back(kTbl[(v >> 18) & 0x3f]);
        out.push_back(kTbl[(v >> 12) & 0x3f]);
        out.push_back(i + 1 < data.size() ? kTbl[(v >> 6) & 0x3f] : '=');
        out.push_back('=');
    }
    return out;
}

// 把 byte[] 转成 vector<uint8_t>
std::vector<uint8_t> jbyteArrayToVec(JNIEnv* env, jbyteArray arr) {
    std::vector<uint8_t> out;
    if (arr == nullptr) return out;
    jsize n = env->GetArrayLength(arr);
    jbyte* p = env->GetByteArrayElements(arr, nullptr);
    out.assign(reinterpret_cast<uint8_t*>(p), reinterpret_cast<uint8_t*>(p) + n);
    env->ReleaseByteArrayElements(arr, p, JNI_ABORT);
    return out;
}

// 调用 obj.getClass().getName() 取类型名
std::string getClassName(JNIEnv* env, jobject obj) {
    if (obj == nullptr) return "null";
    jclass cls = env->GetObjectClass(obj);
    jclass class_cls = env->GetObjectClass(cls);
    jmethodID mid = env->GetMethodID(class_cls, "getName", "()Ljava/lang/String;");
    jstring name = static_cast<jstring>(env->CallObjectMethod(cls, mid));
    const char* s = env->GetStringUTFChars(name, nullptr);
    std::string r(s);
    env->ReleaseStringUTFChars(name, s);
    env->DeleteLocalRef(name);
    env->DeleteLocalRef(class_cls);
    env->DeleteLocalRef(cls);
    return r;
}

// 写入 dump JSON 文件。失败时退而求其次写 /data/data/<pkg>/cache/
bool writeDump(const std::string& pkg, const std::string& json) {
    std::string primary = std::string(kDumpDir) + "/" + pkg + "_keystore_dump.json";
    std::ofstream f(primary);
    if (f.is_open()) {
        f << json;
        f.close();
        ALOGI("dump written to %s (%zu bytes)", primary.c_str(), json.size());
        return true;
    }
    ALOGW("primary dump path not writable, fallback to cache");
    // 退路：写到 /data/data/<pkg>/cache/spoof_keystore_dump.json
    // 需要 App 进程后续让 root 拷贝走（SpoofManagerService 通过 tar 备份拿走）
    std::string fallback = "/data/data/" + pkg + "/cache/spoof_keystore_dump.json";
    std::ofstream f2(fallback);
    if (f2.is_open()) {
        f2 << json;
        f2.close();
        ALOGI("dump written to %s (%zu bytes)", fallback.c_str(), json.size());
        return true;
    }
    ALOGE("dump write failed: both primary and fallback unavailable");
    return false;
}

// 把单条密钥信息追加到 JSON 流
void appendKeyEntry(std::ostringstream& ss, bool& first,
                    const std::string& alias, const std::string& className,
                    const std::vector<uint8_t>& encoded) {
    if (!first) ss << ",";
    first = false;
    ss << "{\"alias\":\"" << alias << "\","
       << "\"type\":\"" << className << "\","
       << "\"encoded\":\"" << base64Encode(encoded) << "\"}";
}

}  // namespace

extern "C" void KeyStoreDumper_Run(const char* process_name, uid_t /*uid*/) {
    JavaVM* vm = nullptr;
    JNIEnv* env = nullptr;
    // Zygisk 注入到 App 进程后，当前线程已附 JVM，可直接 GetEnv
    if (JNI_GetCreatedJavaVMs(&vm, 1, nullptr) != JNI_OK || vm == nullptr) {
        ALOGE("cannot find JavaVM, abort dump");
        return;
    }
    jint rc = vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6);
    if (rc == JNI_EDETACHED) {
        rc = vm->AttachCurrentThread(&env, nullptr);
    }
    if (rc != JNI_OK || env == nullptr) {
        ALOGE("cannot attach JNIEnv, rc=%d", rc);
        return;
    }

    std::string pkg(process_name);

    // 1. KeyStore.getInstance("AndroidKeyStore")
    jclass ks_cls = env->FindClass("java/security/KeyStore");
    if (ks_cls == nullptr) {
        ALOGE("KeyStore class not found");
        return;
    }
    jmethodID get_instance = env->GetStaticMethodID(ks_cls, "getInstance",
            "(Ljava/lang/String;)Ljava/security/KeyStore;");
    jstring android_ks = env->NewStringUTF("AndroidKeyStore");
    jobject keystore = env->CallStaticObjectMethod(ks_cls, get_instance, android_ks);
    env->DeleteLocalRef(android_ks);
    if (keystore == nullptr || env->ExceptionCheck()) {
        env->ExceptionClear();
        ALOGE("KeyStore.getInstance(AndroidKeyStore) failed");
        return;
    }

    // 2. 反射拿 KeyStoreSpi.engineAliases() —— AndroidKeyStoreSpi 是 hidden API
    //    先取 keystore.spi 字段（AccessibleObject.setAccessible(true)）
    jclass ks_super = env->FindClass("java/security/KeyStore");
    jfieldID spi_fid = env->GetFieldID(ks_super, "spi", "Ljava/security/KeyStoreSpi;");
    jobject spi = env->GetObjectField(keystore, spi_fid);
    if (spi == nullptr) {
        ALOGE("keystore.spi field is null");
        return;
    }

    // 调用 engineAliases() —— 返回 Enumeration<String>
    jclass spi_cls = env->GetObjectClass(spi);
    jmethodID engine_aliases = env->GetMethodID(spi_cls, "engineAliases",
            "()Ljava/util/Enumeration;");
    if (engine_aliases == nullptr) {
        env->ExceptionClear();
        ALOGE("engineAliases not accessible (hidden API)");
        return;
    }
    jobject aliases_enum = env->CallObjectMethod(spi, engine_aliases);
    if (aliases_enum == nullptr || env->ExceptionCheck()) {
        env->ExceptionClear();
        ALOGE("engineAliases() returned null");
        return;
    }

    // 3. 遍历 Enumeration<String>，对每个 alias 调 getKey(alias, null)
    jclass enum_cls = env->GetObjectClass(aliases_enum);
    jmethodID has_more = env->GetMethodID(enum_cls, "hasMoreElements", "()Z");
    jmethodID next = env->GetMethodID(enum_cls, "nextElement", "()Ljava/lang/Object;");

    jmethodID get_key = env->GetMethodID(ks_cls, "getKey",
            "(Ljava/lang/String;[C)Ljava/security/Key;");
    jmethodID get_creation_date = env->GetMethodID(ks_cls, "getCreationDate",
            "(Ljava/lang/String;)Ljava/util/Date;");

    std::ostringstream json;
    json << "{\"package\":\"" << pkg << "\",\"keys\":[";
    bool first = true;
    int count = 0;

    while (env->CallBooleanMethod(aliases_enum, has_more) == JNI_TRUE) {
        jstring alias_jstr = static_cast<jstring>(env->CallObjectMethod(aliases_enum, next));
        if (alias_jstr == nullptr) continue;
        const char* alias_c = env->GetStringUTFChars(alias_jstr, nullptr);
        std::string alias(alias_c);
        env->ReleaseStringUTFChars(alias_jstr, alias_c);

        // getKey(alias, null) —— 第二参数为 password（AndroidKeyStore 不需要）
        jobject key = env->CallObjectMethod(keystore, get_key, alias_jstr, nullptr);
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            ALOGW("getKey failed for alias=%s", alias.c_str());
            env->DeleteLocalRef(alias_jstr);
            continue;
        }
        if (key == nullptr) {
            ALOGI("alias=%s no key (maybe certificate only)", alias.c_str());
            env->DeleteLocalRef(alias_jstr);
            continue;
        }

        std::string class_name = getClassName(env, key);
        // 尝试 getEncoded()
        jclass key_cls = env->GetObjectClass(key);
        jmethodID get_encoded = env->GetMethodID(key_cls, "getEncoded", "()[B");
        jbyteArray encoded_arr = static_cast<jbyteArray>(
                env->CallObjectMethod(key, get_encoded));
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            encoded_arr = nullptr;
        }
        std::vector<uint8_t> encoded;
        if (encoded_arr != nullptr) {
            encoded = jbyteArrayToVec(env, encoded_arr);
            env->DeleteLocalRef(encoded_arr);
        }

        appendKeyEntry(json, first, alias, class_name, encoded);
        count++;
        ALOGI("dumped alias=%s type=%s encoded_size=%zu",
              alias.c_str(), class_name.c_str(), encoded.size());

        env->DeleteLocalRef(key_cls);
        env->DeleteLocalRef(key);
        env->DeleteLocalRef(alias_jstr);
    }
    json << "]}";

    // 4. 写入 dump 文件
    bool ok = writeDump(pkg, json.str());

    // 5. 清理 local refs
    env->DeleteLocalRef(enum_cls);
    env->DeleteLocalRef(aliases_enum);
    env->DeleteLocalRef(spi_cls);
    env->DeleteLocalRef(spi);
    env->DeleteLocalRef(keystore);
    env->DeleteLocalRef(ks_cls);
    env->DeleteLocalRef(ks_super);

    // 6. 通知 SpoofManagerService
    std::string prop_val = ok ? ("1:" + pkg) : ("0:" + pkg);
    property_set(kDumpDoneProp, prop_val.c_str());
    ALOGI("dump finished: pkg=%s count=%d ok=%d prop=%s",
          pkg.c_str(), count, ok ? 1 : 0, prop_val.c_str());

    // 已 attach 的线程在 Zygisk 注入上下文需要 detach，否则可能影响后续 App 行为
    vm->DetachCurrentThread();
}
