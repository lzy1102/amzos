#!/usr/bin/env python3
"""Fix ext module: set installable: false to avoid LOCAL_SOONG_DEX_JAR error."""

BP_FILE = '/root/aosp/frameworks/base/Android.bp'

with open(BP_FILE, 'r') as f:
    content = f.read()

old = '''java_library {
    name: "ext",
    installable: true,
    sdk_version: "core_platform",'''

new = '''java_library {
    name: "ext",
    installable: false,
    sdk_version: "core_platform",'''

if old in content:
    content = content.replace(old, new)
    with open(BP_FILE, 'w') as f:
        f.write(content)
    print(f'Fixed ext installable in {BP_FILE}')
elif 'installable: false' in content and 'name: "ext"' in content:
    print(f'ext already has installable: false')
else:
    print(f'WARNING: Could not find ext module to fix')
