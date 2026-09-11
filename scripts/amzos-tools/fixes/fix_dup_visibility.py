#!/usr/bin/env python3
"""
Fix duplicate visibility property in service-art module.
1. Remove the duplicate 'visibility: ["//visibility:public"],' line
2. Add "//frameworks/base/api" to the original visibility list
Also check service-media-s for the same issue.
"""
import re
import sys

FILES_TO_CHECK = [
    "/root/aosp/art/libartservice/service/Android.bp",
    "/root/aosp/packages/modules/Media/apex/service/Android.bp",
    "/root/aosp/packages/modules/Permission/service/Android.bp",
]

NEEDED_VIS = "//frameworks/base/api"

for filepath in FILES_TO_CHECK:
    try:
        with open(filepath, 'r') as f:
            content = f.read()
    except FileNotFoundError:
        print(f"WARNING: {filepath} not found")
        continue

    original = content

    # Remove duplicate 'visibility: ["//visibility:public"],' lines
    # that appear right after 'name: "xxx",' and before 'unsafe_ignore_missing_latest_api'
    # Pattern: name: "...",\n    visibility: ["//visibility:public"],\n    unsafe_ignore_missing_latest_api
    pattern = r'(name:\s*"[^"]+",)\n    visibility: \["//visibility:public"\],\n(    unsafe_ignore_missing_latest_api)'
    new_content, count = re.subn(pattern, r'\1\n\2', content)
    if count > 0:
        print(f"OK: removed {count} duplicate visibility line(s) in {filepath}")
        content = new_content

    # Now check if //frameworks/base/api is already in the file
    if NEEDED_VIS in content:
        print(f"INFO: {NEEDED_VIS} already present in {filepath}")
    else:
        # Add //frameworks/base/api to existing visibility lists
        # Pattern: visibility: [\n ... "//something",\n    ],
        # We need to find visibility blocks and add the path
        def add_to_visibility(match):
            block = match.group(0)
            if NEEDED_VIS in block:
                return block
            # Find the closing ] and insert before it
            # Pattern: "something",\n    ],
            inner = match.group(1)
            # Add the new path
            if inner.strip():
                inner = inner.rstrip()
                if not inner.endswith(','):
                    inner += ','
                inner += f'\n        "{NEEDED_VIS}",\n    '
            else:
                inner = f'\n        "{NEEDED_VIS}",\n    '
            return f'visibility: [{inner}]'

        # Match visibility: [ ... ] blocks (multiline)
        vis_pattern = r'visibility:\s*\[([^\]]*)\]'
        new_content = re.sub(vis_pattern, add_to_visibility, content)
        if new_content != content:
            print(f"OK: added '{NEEDED_VIS}' to visibility in {filepath}")
            content = new_content
        else:
            print(f"WARNING: could not add '{NEEDED_VIS}' to {filepath}")

    if content != original:
        with open(filepath, 'w') as f:
            f.write(content)
        print(f"  Wrote {filepath}")

print("\n=== DONE ===")
