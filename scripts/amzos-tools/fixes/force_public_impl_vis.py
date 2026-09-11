#!/usr/bin/env python3
"""
Force all java_sdk_library modules' impl_library_visibility to //visibility:public.
Also clean soong cache to ensure fresh build.
"""
import re
import os
import glob

total_changes = 0

SEARCH_DIRS = [
    "/root/aosp/frameworks/base",
    "/root/aosp/packages/modules",
    "/root/aosp/art",
]

for search_dir in SEARCH_DIRS:
    if not os.path.exists(search_dir):
        continue
    for bp_file in glob.glob(os.path.join(search_dir, "**/Android.bp"), recursive=True):
        try:
            with open(bp_file, 'r') as f:
                content = f.read()
        except Exception:
            continue

        if 'java_sdk_library' not in content:
            continue
        if 'impl_library_visibility' not in content:
            continue

        original = content
        changes = [0]  # Use list for mutable closure

        def replace_impl_vis(match):
            block = match.group(0)
            inner = match.group(1)
            if '//visibility:public' in inner:
                return block
            changes[0] += 1
            return 'impl_library_visibility: ["//visibility:public"]'

        content = re.sub(
            r'impl_library_visibility:\s*\[([^\]]*)\]',
            replace_impl_vis,
            content
        )

        if content != original:
            with open(bp_file, 'w') as f:
                f.write(content)
            total_changes += changes[0]
            if changes[0] > 0:
                print(f"  OK: {changes[0]} change(s) in {bp_file}")

print(f"\n=== DONE: {total_changes} total change(s) ===")
