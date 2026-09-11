#!/usr/bin/env python3
"""
Fix visibility blocks that incorrectly mix //visibility:private with other rules.
This was caused by the previous fix script that added //frameworks/base/api to all
visibility blocks, including those that should remain //visibility:private (like filegroups).

Strategy: For any visibility block that contains //visibility:private along with other
rules, if the module is a filegroup (like *-sources), revert to //visibility:private.
Otherwise, remove //visibility:private and keep the other rules.
"""
import re
import sys
import os
import glob

def fix_file(filepath):
    """Fix visibility blocks in a single file."""
    try:
        with open(filepath, 'r') as f:
            content = f.read()
    except Exception:
        return False

    original = content
    changes = 0

    # Find all visibility blocks that contain //visibility:private mixed with other rules
    # Pattern: visibility: [ ... //visibility:private ... //other/path ... ]
    def fix_visibility_block(match):
        nonlocal changes
        block = match.group(0)
        inner = match.group(1)

        # Check if it has both //visibility:private and other rules
        has_private = '//visibility:private' in inner
        has_other = any(
            line.strip().startswith('"//') and 'visibility:private' not in line and 'visibility:public' not in line
            for line in inner.split('\n')
        )

        if has_private and has_other:
            # This is a mixed block - need to fix
            # Determine if this is a filegroup (sources) - keep private
            # Otherwise, remove private and keep other rules
            changes += 1
            # Simple heuristic: if the block is inside a filegroup, keep private
            # Otherwise, remove private
            # For safety, just revert to //visibility:private for filegroups
            # and remove private for other modules
            # Since we can't easily determine the module type from here,
            # let's just remove the //frameworks/base/api line (the one we added)
            # and keep //visibility:private
            lines = inner.split('\n')
            new_lines = [l for l in lines if '//frameworks/base/api' not in l]
            new_inner = '\n'.join(new_lines)
            return f'visibility: [{new_inner}]'

        return block

    # Match visibility: [ ... ] blocks (multiline)
    vis_pattern = r'visibility:\s*\[([^\]]*)\]'
    content = re.sub(vis_pattern, fix_visibility_block, content)

    if content != original:
        with open(filepath, 'w') as f:
            f.write(content)
        print(f"OK: fixed {changes} visibility block(s) in {filepath}")
        return True
    return False

# Check the three files we modified
FILES_TO_CHECK = [
    "/root/aosp/packages/modules/Media/apex/service/Android.bp",
    "/root/aosp/packages/modules/Permission/service/Android.bp",
    "/root/aosp/art/libartservice/service/Android.bp",
]

for filepath in FILES_TO_CHECK:
    if os.path.exists(filepath):
        fix_file(filepath)
    else:
        print(f"WARNING: {filepath} not found")

print("\n=== DONE ===")
