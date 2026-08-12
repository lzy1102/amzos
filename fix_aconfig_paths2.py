#!/usr/bin/env python3
"""Fix aconfig stub srcs paths - use relative path."""

fp = '/root/aosp/build/soong/stub_defaults/Android.bp'
with open(fp) as f:
    content = f.read()

# The srcs are relative to the Android.bp file location
# Since the Android.bp is in build/soong/stub_defaults/, just use the filename
content = content.replace(
    'srcs: ["build/soong/stub_defaults/chre_flags.aconfig"]',
    'srcs: ["chre_flags.aconfig"]'
)
content = content.replace(
    'srcs: ["build/soong/stub_defaults/telecom_flags.aconfig"]',
    'srcs: ["telecom_flags.aconfig"]'
)

with open(fp, 'w') as f:
    f.write(content)

print("OK: fixed srcs paths to relative")
