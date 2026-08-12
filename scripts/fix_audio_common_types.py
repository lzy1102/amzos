#!/usr/bin/env python3
"""创建android.media.audio.common.types的aidl_interface stub"""

import os

# 创建aidl源文件目录
AOSP_ROOT = "/root/aosp"
AIDL_DIR = os.path.join(AOSP_ROOT, "frameworks/base/media/aidl/android/media/audio/common")
os.makedirs(AIDL_DIR, exist_ok=True)

# 创建一个最小的aidl文件
aidl_content = '''// Stub AIDL file for android.media.audio.common.types
// This is a placeholder to satisfy build dependencies
package android.media.audio.common;

parcelable AudioChannelLayout {
    int layoutMask;
    int channelMask;
    byte[] indices;
}
'''

with open(os.path.join(AIDL_DIR, "AudioChannelLayout.aidl"), "w") as f:
    f.write(aidl_content)

# 在frameworks/base/media/Android.bp中添加aidl_interface定义
bp_file = os.path.join(AOSP_ROOT, "frameworks/base/media/Android.bp")
with open(bp_file, "r") as f:
    content = f.read()

# 检查是否已添加
if "android.media.audio.common.types" not in content:
    # 在文件末尾添加aidl_interface定义
    stub_def = '''
// === Stub: android.media.audio.common.types aidl_interface ===
aidl_interface {
    name: "android.media.audio.common.types",
    host_supported: true,
    vendor_available: true,
    double_loadable: true,
    local_include_dir: "aidl",
    srcs: [
        "aidl/android/media/audio/common/*.aidl",
    ],
    backend: {
        cpp: {
            enabled: false,
        },
        java: {
            sdk_version: "module_current",
        },
        ndk: {
            enabled: true,
        },
    },
    imports: [
        "media_permission-aidl",
    ],
}
'''
    content += stub_def
    with open(bp_file, "w") as f:
        f.write(content)
    print("已添加android.media.audio.common.types aidl_interface定义")
else:
    print("android.media.audio.common.types已存在")

print("完成")
