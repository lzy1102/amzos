#!/usr/bin/env python3
"""Add 'frozen: false' to the two new aidl_interface modules in media/Android.bp."""
import sys

BP = "/root/aosp/frameworks/base/media/Android.bp"

with open(BP, 'r') as f:
    content = f.read()

if 'frozen: false' in content:
    print("INFO: 'frozen: false' already present, no change")
    sys.exit(0)

needle = '    stability: "vintf",'
replacement = '    stability: "vintf",\n    frozen: false,'

count = content.count(needle)
if count == 0:
    print("ERROR: could not find 'stability: \"vintf\",' in media/Android.bp")
    sys.exit(1)

content = content.replace(needle, replacement)
with open(BP, 'w') as f:
    f.write(content)

print(f"OK: added 'frozen: false' to {count} location(s) in {BP}")
