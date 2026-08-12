#!/usr/bin/env python3
"""移除stub中的imports字段"""
FILE = "/root/aosp/frameworks/base/media/Android.bp"

with open(FILE, "r") as f:
    content = f.read()

# 移除stub中的imports字段
old = '''    imports: [
        "media_permission-aidl",
    ],
'''
content = content.replace(old, "")

with open(FILE, "w") as f:
    f.write(content)

print("已移除imports")
