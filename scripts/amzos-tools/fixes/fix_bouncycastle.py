#!/usr/bin/env python3
"""Add apex_available to bouncycastle stub module."""

BP_FILE = '/root/aosp/build/soong/stub_defaults/Android.bp'

with open(BP_FILE, 'r') as f:
    content = f.read()

old = '''java_library {
    name: "bouncycastle",
    srcs: [],
    sdk_version: "core_current",
}'''

new = '''java_library {
    name: "bouncycastle",
    srcs: [],
    sdk_version: "core_current",
    apex_available: [
        "//apex_available:platform",
        "com.android.art",
        "com.android.art.debug",
    ],
}'''

if old in content:
    content = content.replace(old, new)
    with open(BP_FILE, 'w') as f:
        f.write(content)
    print(f'Fixed bouncycastle apex_available in {BP_FILE}')
elif 'apex_available' in content and 'com.android.art' in content:
    print(f'bouncycastle already has apex_available with com.android.art')
else:
    print(f'WARNING: Could not find bouncycastle stub to fix')
