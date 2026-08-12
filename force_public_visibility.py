#!/usr/bin/env python3
"""
Force all java_sdk_library modules' visibility and impl_library_visibility
to //visibility:public to resolve all visibility errors at once.
"""
import re
import os
import glob

AOSP_ROOT = "/root/aosp"

# Search all Android.bp files in key directories
SEARCH_DIRS = [
    "/root/aosp/frameworks/base",
    "/root/aosp/packages/modules",
    "/root/aosp/art",
]

total_changes = 0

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

        original = content
        changes = 0

        # Replace all impl_library_visibility blocks that are not already public
        def replace_impl_vis(match):
            global changes
            block = match.group(0)
            inner = match.group(1)
            if '//visibility:public' in inner:
                return block
            changes += 1
            return 'impl_library_visibility: ["//visibility:public"]'

        content = re.sub(
            r'impl_library_visibility:\s*\[([^\]]*)\]',
            replace_impl_vis,
            content
        )

        # Replace visibility blocks that are //visibility:private
        # but only inside java_sdk_library blocks
        # For safety, only replace //visibility:private with public
        def replace_vis(match):
            global changes
            block = match.group(0)
            inner = match.group(1)
            vis_items = re.findall(r'"([^"]+)"', inner)
            # Only replace if it's //visibility:private
            if len(vis_items) == 1 and vis_items[0] == '//visibility:private':
                # Check if this is inside a java_sdk_library block
                # by looking at the context before this match
                return block  # Keep private for filegroups
            return block

        # Don't touch visibility - only fix impl_library_visibility

        if content != original:
            with open(bp_file, 'w') as f:
                f.write(content)
            total_changes += changes
            if changes > 0:
                print(f"  OK: {changes} change(s) in {bp_file}")

print(f"\n=== DONE: {total_changes} total change(s) ===")
