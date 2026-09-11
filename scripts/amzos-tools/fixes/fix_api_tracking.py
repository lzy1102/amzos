#!/usr/bin/env python3
"""
Add 'unsafe_ignore_missing_latest_api: true' to java_sdk_library modules
that are missing API tracking files.

Modules to fix:
1. service-media-s in packages/modules/Media/apex/service/Android.bp
2. service-art in art/libartservice/service/Android.bp
"""
import sys
import re

FIXES = [
    {
        "file": "/root/aosp/packages/modules/Media/apex/service/Android.bp",
        "module_name": "service-media-s",
    },
    {
        "file": "/root/aosp/art/libartservice/service/Android.bp",
        "module_name": "service-art",
    },
]

for fix in FIXES:
    filepath = fix["file"]
    module_name = fix["module_name"]

    try:
        with open(filepath, 'r') as f:
            content = f.read()
    except FileNotFoundError:
        print(f"WARNING: file not found: {filepath}")
        continue

    if 'unsafe_ignore_missing_latest_api' in content:
        print(f"INFO: {filepath} already has unsafe_ignore_missing_latest_api, skipping")
        continue

    # Find the module definition and add the property after name line
    # Pattern: name: "module_name",
    pattern = r'(name:\s*"' + re.escape(module_name) + r'",)'
    replacement = r'\1\n    unsafe_ignore_missing_latest_api: true,'

    new_content, count = re.subn(pattern, replacement, content)
    if count == 0:
        print(f"ERROR: could not find module '{module_name}' in {filepath}")
        continue

    with open(filepath, 'w') as f:
        f.write(new_content)
    print(f"OK: added unsafe_ignore_missing_latest_api to '{module_name}' in {filepath}")

print("\n=== DONE ===")
