#!/usr/bin/env python3
"""
Add visibility: ["//visibility:public"] to java_sdk_library modules that lack it.
These modules have impl_library_visibility but no visibility, causing Soong to
use default (possibly private) visibility for the stub API library.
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

        original = content

        # Find each java_sdk_library block
        def add_visibility(match):
            global total_changes
            block = match.group(0)
            # Check if block already has visibility (not impl_library_visibility)
            # We need to check for 'visibility:' that is not 'impl_library_visibility:'
            # or 'defaults_visibility:'
            lines = block.split('\n')
            has_vis = False
            for line in lines:
                stripped = line.strip()
                if stripped.startswith('visibility:') or stripped.startswith('visibility :'):
                    has_vis = True
                    break

            if has_vis:
                return block  # Already has visibility

            # Add visibility after the name line
            name_match = re.search(r'(name:\s*"[^"]+",)', block)
            if not name_match:
                return block

            total_changes += 1
            new_block = block.replace(
                name_match.group(0),
                name_match.group(0) + '\n    visibility: ["//visibility:public"],',
                1
            )
            return new_block

        # Match java_sdk_library blocks
        # This is tricky because blocks can have nested braces
        # We need to find each java_sdk_library { ... } block
        idx = 0
        while True:
            idx = content.find('java_sdk_library', idx)
            if idx == -1:
                break

            # Find the opening brace
            brace_idx = content.find('{', idx)
            if brace_idx == -1:
                break

            # Find the matching closing brace
            depth = 1
            pos = brace_idx + 1
            while pos < len(content) and depth > 0:
                if content[pos] == '{':
                    depth += 1
                elif content[pos] == '}':
                    depth -= 1
                pos += 1

            block = content[idx:pos]

            # Check if block already has visibility
            has_vis = False
            for line in block.split('\n'):
                stripped = line.strip()
                if stripped.startswith('visibility:') or stripped.startswith('visibility :'):
                    has_vis = True
                    break

            if not has_vis:
                # Add visibility after name line
                name_match = re.search(r'(name:\s*"[^"]+",)', block)
                if name_match:
                    new_block = block.replace(
                        name_match.group(0),
                        name_match.group(0) + '\n    visibility: ["//visibility:public"],',
                        1
                    )
                    content = content[:idx] + new_block + content[pos:]
                    total_changes += 1
                    print(f"  OK: added visibility to {bp_file}")
                    # Update pos to account for the added text
                    pos = idx + len(new_block)

            idx = pos

        if content != original:
            with open(bp_file, 'w') as f:
                f.write(content)

print(f"\n=== DONE: {total_changes} module(s) updated ===")
