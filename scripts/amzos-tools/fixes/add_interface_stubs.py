#!/usr/bin/env python3
"""添加缺失的aidl_interface stub到stub_defaults"""

FILE = "/root/aosp/build/soong/stub_defaults/Android.bp"

with open(FILE, "r") as f:
    content = f.read()

# 需要添加的aidl_interface模块（作为cc_defaults/java_defaults stub）
# 这些模块引用了不存在的aidl_interface，需要创建stub
stubs = {
    # android.media.audio.common.types 相关
    "android.media.audio.common.types_interface": "cc_defaults",
    "android.media.audio.common.types": "cc_defaults",
    # android.media.soundtrigger.types 相关
    "android.media.soundtrigger.types_interface": "cc_defaults",
    "android.media.soundtrigger.types": "cc_defaults",
    # latest_ 前缀的模块（之前可能被误删）
    "latest_android_media_audio_common_types_cpp_export_shared": "cc_defaults",
    "latest_android_media_audio_common_types_cpp_shared": "cc_defaults",
    "latest_android_media_audio_common_types_import_interface": "cc_defaults",
    "latest_android_media_audio_common_types_cpp_static": "cc_defaults",
    "latest_android_media_audio_common_types_ndk_shared": "cc_defaults",
    "latest_android_media_audio_common_types_ndk_static": "cc_defaults",
    "latest_android_media_audio_common_types_cpp_export_static": "cc_defaults",
    "latest_android_media_audio_common_types_cpp_target_shared": "cc_defaults",
    "latest_android_media_soundtrigger_types_import_interface": "cc_defaults",
    "latest_android_media_soundtrigger_types_cpp_shared": "cc_defaults",
    "latest_android_media_soundtrigger_types_ndk_shared": "cc_defaults",
    # hardware audio 相关
    "latest_android_hardware_audio_core_import_interface": "cc_defaults",
    "latest_android_hardware_audio_core_sounddose_ndk_static": "cc_defaults",
    "latest_android_hardware_audio_sounddose_ndk_static": "cc_defaults",
    "latest_android_hardware_audio_common_ndk_shared": "cc_defaults",
    "latest_android_hardware_audio_core_ndk_shared": "cc_defaults",
    "latest_android_hardware_audio_core_sounddose_ndk_shared": "cc_defaults",
    "latest_android_hardware_audio_effect_ndk_shared": "cc_defaults",
}

added = 0
for name, module_type in stubs.items():
    # 检查是否已存在
    pattern = f'name: "{name}"'
    if pattern in content:
        print(f"  已存在: {name}")
        continue

    stub_def = f'''
// === Stub: {name} ===
{module_type} {{
    name: "{name}",
}}
'''
    content += stub_def
    added += 1
    print(f"  添加: {name}")

with open(FILE, "w") as f:
    f.write(content)

print(f"\n总共添加: {added} 个stub")
print("完成")
