#!/usr/bin/env python3
"""移除重复的hardware相关stub"""

FILE = "/root/aosp/build/soong/stub_defaults/Android.bp"

with open(FILE, "r") as f:
    content = f.read()

# 需要移除的重复模块（hardware相关，已经在hardware/interfaces中定义）
to_remove = [
    "latest_android_hardware_audio_core_import_interface",
    "latest_android_hardware_audio_core_sounddose_ndk_static",
    "latest_android_hardware_audio_sounddose_ndk_static",
    "latest_android_hardware_audio_common_ndk_shared",
    "latest_android_hardware_audio_core_ndk_shared",
    "latest_android_hardware_audio_core_sounddose_ndk_shared",
    "latest_android_hardware_audio_effect_ndk_shared",
]

import re
removed = 0
for name in to_remove:
    # 匹配整个stub块
    pattern = f'\n*// === Stub: {re.escape(name)} ===\n[^}]+\\}}\n*'
    new_content = re.sub(pattern, '\n', content)
    if new_content != content:
        content = new_content
        removed += 1
        print(f"  移除: {name}")

with open(FILE, "w") as f:
    f.write(content)

print(f"\n总共移除: {removed} 个重复stub")
print("完成")
