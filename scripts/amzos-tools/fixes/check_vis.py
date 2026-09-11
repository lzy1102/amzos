#!/usr/bin/env python3
"""Check visibility settings in framework module Android.bp files."""
import re

FILES = [
    "/root/aosp/packages/modules/Permission/framework/Android.bp",
    "/root/aosp/packages/modules/Media/apex/framework/Android.bp",
    "/root/aosp/packages/modules/Uwb/framework/Android.bp",
    "/root/aosp/packages/modules/Permission/framework-s/Android.bp",
    "/root/aosp/packages/modules/Permission/service/Android.bp",
]

for filepath in FILES:
    print(f"\n=== {filepath} ===")
    try:
        with open(filepath, 'r') as f:
            lines = f.readlines()
        for i, line in enumerate(lines, 1):
            if 'visibility' in line.lower() or 'name:' in line or 'java_sdk_library' in line:
                print(f"  {i}: {line.rstrip()}")
    except FileNotFoundError:
        print(f"  FILE NOT FOUND")
