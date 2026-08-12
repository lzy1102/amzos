#!/usr/bin/env python3
"""Add min_sdk_version to com.android.adbd-defaults."""

fp = '/root/aosp/packages/modules/adb/apex/Android.bp'
with open(fp) as f:
    content = f.read()

# Add min_sdk_version after compressible: true,
old = '    compressible: true,\n}'
new = '    compressible: true,\n    min_sdk_version: "29",\n}'

if old in content:
    content = content.replace(old, new, 1)
    with open(fp, 'w') as f:
        f.write(content)
    print("OK: added min_sdk_version: 29")
else:
    print("Pattern not found")
    if 'min_sdk_version' in content:
        print("Already has min_sdk_version")
