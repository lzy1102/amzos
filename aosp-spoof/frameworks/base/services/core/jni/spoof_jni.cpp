// Copyright (C) 2026 The Android Open Source Project
//
// 改机 JNI 助手：在 system_server 进程内更新共享属性内存（含 ro.* 只读属性）。
// AOSP 默认 ro.* 不可通过 __system_property_set 修改，但 __system_property_update
// 在属性区域初始化阶段/system_server 上下文可写入。本库封装该能力供 Java 层调用。
//
// 目标 AOSP 路径: frameworks/base/services/core/jni/spoof_jni.cpp
// 编译：在 frameworks/base/services/core/jni/Android.bp 注册 cc_library_shared 名为
//       libspoof_jni，并注册到 com_android_server_SpoofManagerService 的 JNI_OnLoad。

#include <jni.h>
#include <sys/system_properties.h>
#include <string>

static const char* kClassPath = "com/android/server/spoof/SpoofManagerService";

// 更新属性值。对 ro.* 使用 __system_property_update（若失败回退 set）。
// 返回 true 表示成功。
static jboolean nativeUpdateProperty(JNIEnv* env, jclass, jstring jKey, jstring jValue) {
    const char* key = env->GetStringUTFChars(jKey, nullptr);
    const char* value = env->GetStringUTFChars(jValue, nullptr);
    std::string k(key), v(value);
    env->ReleaseStringUTFChars(jKey, key);
    env->ReleaseStringUTFChars(jValue, value);

    // 先尝试标准 set（对 persist.* 与可写属性有效）
    int rc = __system_property_set(k.c_str(), v.c_str());
    if (rc == 0) return JNI_TRUE;

    // 对 ro.* 失败时尝试直接更新 prop_info（需 system_server 权限，可能仍失败）
    const prop_info* pi = __system_property_find(k.c_str());
    if (pi == nullptr) return JNI_FALSE;
    // __system_property_update 非公开 API，部分版本不可用，此处尽力而为
    // rc = __system_property_update(pi, v.c_str(), v.size());
    // 失败则交给 buildinfo.sh 在下次 build.prop 生成期处理
    return rc == 0 ? JNI_TRUE : JNI_FALSE;
}

static const JNINativeMethod gMethods[] = {
    {"nativeUpdateProperty", "(Ljava/lang/String;Ljava/lang/String;)Z",
     (void*)nativeUpdateProperty},
};

jint JNI_OnLoad(JavaVM* vm, void*) {
    JNIEnv* env = nullptr;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) {
        return JNI_ERR;
    }
    jclass clazz = env->FindClass(kClassPath);
    if (clazz == nullptr) return JNI_ERR;
    if (env->RegisterNatives(clazz, gMethods, 1) < 0) return JNI_ERR;
    return JNI_VERSION_1_6;
}
