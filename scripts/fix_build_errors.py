#!/usr/bin/env python3
"""回退stub修改并禁用引用缺失模块的Android.bp"""
import os
import re

AOSP_ROOT = "/root/aosp"

# 1. 回退frameworks/base/media/Android.bp的修改
bp_file = os.path.join(AOSP_ROOT, "frameworks/base/media/Android.bp")
with open(bp_file, "r") as f:
    content = f.read()

# 移除所有stub aidl_interface定义
# 匹配 // === Stub: xxx aidl_interface === 到下一个空行或文件结尾
content = re.sub(
    r'\n*// === Stub: [^\n]+ aidl_interface ===\naidl_interface \{[^}]+\}\n*',
    '\n',
    content
)

with open(bp_file, "w") as f:
    f.write(content)
print("已回退frameworks/base/media/Android.bp的stub修改")

# 2. 删除创建的stub aidl目录
import shutil
aidl_dirs_to_remove = [
    "frameworks/base/media/aidl/android/media/audio/common",
    "frameworks/base/media/aidl/android/media/soundtrigger",
]
for d in aidl_dirs_to_remove:
    full_path = os.path.join(AOSP_ROOT, d)
    if os.path.exists(full_path):
        shutil.rmtree(full_path)
        print(f"已删除: {d}")

# 3. 禁用引用缺失模块的Android.bp文件
# 这些文件引用了android.media.audio.common.types等未定义模块
files_to_disable = [
    "hardware/interfaces/audio/aidl/Android.bp",
    "hardware/interfaces/audio/aidl/vts/Android.bp",
    "hardware/interfaces/audio/aidl/sounddose/vts/Android.bp",
    "hardware/interfaces/audio/aidl/default/Android.bp",
    "hardware/interfaces/audio/aidl/common/Android.bp",
    "hardware/interfaces/audio/core/all-versions/vts/functional/Android.bp",
    "hardware/interfaces/bluetooth/audio/aidl/vts/Android.bp",
    "hardware/interfaces/tv/input/aidl/vts/functional/Android.bp",
    "hardware/interfaces/automotive/audiocontrol/aidl/vts/Android.bp",
    "hardware/interfaces/soundtrigger/aidl/Android.bp",
]

for f in files_to_disable:
    full_path = os.path.join(AOSP_ROOT, f)
    if os.path.exists(full_path):
        # 重命名为.disabled
        disabled_path = full_path + ".disabled"
        if not os.path.exists(disabled_path):
            os.rename(full_path, disabled_path)
            print(f"已禁用: {f}")

print("\n完成")
