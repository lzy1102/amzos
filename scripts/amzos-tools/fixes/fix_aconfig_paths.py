#!/usr/bin/env python3
"""Fix aconfig stub srcs paths."""

fp = '/root/aosp/build/soong/stub_defaults/Android.bp'
with open(fp) as f:
    content = f.read()

content = content.replace(
    'srcs: ["chre_flags.aconfig"]',
    'srcs: ["build/soong/stub_defaults/chre_flags.aconfig"]'
)
content = content.replace(
    'srcs: ["telecom_flags.aconfig"]',
    'srcs: ["build/soong/stub_defaults/telecom_flags.aconfig"]'
)

with open(fp, 'w') as f:
    f.write(content)

print("OK: fixed srcs paths")
