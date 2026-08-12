#!/usr/bin/env python3
"""移除AIDL接口的错误stub并搜索真正的定义位置"""
import re
import os
import subprocess

STUB_FILE = "/root/aosp/build/soong/stub_defaults/Android.bp"

# 读取stub文件
content = open(STUB_FILE).read()

# 移除AIDL接口的错误cc_defaults stub
patterns_to_remove = [
    r'cc_defaults \{\s*name: "android\.media\.audio\.common\.types_interface",\s*\}\s*',
    r'cc_defaults \{\s*name: "android\.media\.soundtrigger\.types_interface",\s*\}\s*',
]

removed = 0
for pattern in patterns_to_remove:
    new_content, count = re.subn(pattern, '', content)
    if count > 0:
        content = new_content
        removed += count
        print(f"移除了 {count} 个错误stub")

open(STUB_FILE, 'w').write(content)
print(f"总共移除了 {removed} 个错误stub")

# 搜索android.media.audio.common.types AIDL接口定义
print("\n=== 搜索android.media.audio.common.types AIDL定义 ===")
result = subprocess.run(
    ["bash", "-c", "cd /root/aosp && grep -rn 'name:.*android.media.audio.common.types' --include='*.bp' . 2>/dev/null | head -10"],
    capture_output=True, text=True
)
print(result.stdout if result.stdout else "未找到")

# 搜索AIDL源文件
print("\n=== 搜索android/media/audio/common/types AIDL文件 ===")
result = subprocess.run(
    ["bash", "-c", "cd /root/aosp && find . -path '*/android/media/audio/common/types/*.aidl' 2>/dev/null | head -5"],
    capture_output=True, text=True
)
print(result.stdout if result.stdout else "未找到AIDL文件")

# 检查frameworks/av目录
print("\n=== 检查frameworks/av/media/aidl ===")
result = subprocess.run(
    ["bash", "-c", "cd /root/aosp && find frameworks/av -name '*.aidl' -path '*media*common*types*' 2>/dev/null | head -5; ls frameworks/av/media/aidl/ 2>/dev/null | head -5"],
    capture_output=True, text=True
)
print(result.stdout if result.stdout else "未找到")
