#!/usr/bin/env python3
"""Add min_sdk_version: "29" to ADB-related libraries."""

files_to_fix = [
    "/root/aosp/packages/modules/adb/pairing_connection/Android.bp",
    "/root/aosp/packages/modules/adb/libs/adbconnection/Android.bp",
]

import re

for fp in files_to_fix:
    with open(fp) as f:
        content = f.read()

    if 'min_sdk_version' in content:
        print("SKIP: {} already has min_sdk_version".format(fp))
        continue

    # Add min_sdk_version: "29" after the name: line in cc_library modules
    # Find all cc_library blocks and add min_sdk_version
    # Simple approach: add after srcs or first property

    # Pattern: find "name: "xxx"," lines and add min_sdk_version after
    # But only for cc_library modules
    lines = content.split('\n')
    new_lines = []
    in_cc_library = False
    added = False

    for i, line in enumerate(lines):
        new_lines.append(line)
        if 'cc_library' in line and '{' in line:
            in_cc_library = True
            added = False
        elif in_cc_library and not added and 'name:' in line:
            # Add min_sdk_version after this line
            indent = line[:len(line) - len(line.lstrip())]
            new_lines.append(indent + 'min_sdk_version: "29",')
            added = True
            in_cc_library = False

    new_content = '\n'.join(new_lines)
    if new_content != content:
        with open(fp, 'w') as f:
            f.write(new_content)
        print("OK: added min_sdk_version to {}".format(fp))
    else:
        print("WARN: no changes made to {}".format(fp))
