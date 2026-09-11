#!/usr/bin/env python3
"""Print the framework-uwb java_sdk_library block."""
import re

FILES = [
    ("framework-uwb", "/root/aosp/packages/modules/Uwb/framework/Android.bp"),
    ("framework-media", "/root/aosp/packages/modules/Media/apex/framework/Android.bp"),
    ("service-permission", "/root/aosp/packages/modules/Permission/service/Android.bp"),
]

for name, filepath in FILES:
    print(f"\n=== {name} in {filepath} ===")
    try:
        with open(filepath, 'r') as f:
            content = f.read()
    except FileNotFoundError:
        print("  FILE NOT FOUND")
        continue

    idx = content.find('name: "' + name + '"')
    if idx == -1:
        print(f"  Module '{name}' not found")
        continue

    start = content.rfind('{', 0, idx)
    depth = 1
    pos = idx
    while pos < len(content) and depth > 0:
        if content[pos] == '{':
            depth += 1
        elif content[pos] == '}':
            depth -= 1
        pos += 1

    print(content[start:pos])
