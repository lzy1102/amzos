#!/usr/bin/env python3
"""Revert sdk_version change on service-permission and use platform_apis: true instead."""
import re

path = '/root/aosp/packages/modules/Permission/service/Android.bp'
with open(path, 'r') as f:
    content = f.read()

original = content

# Find the service-permission module block
pattern = r'(java_sdk_library \{\s*\n\s*name: "service-permission",)'
match = re.search(pattern, content)
if not match:
    print("ERROR: Could not find service-permission module")
    exit(1)

# Find the block boundaries
block_start = match.start()
brace_count = 0
block_end = -1
for i in range(match.end(), len(content)):
    if content[i] == '{':
        brace_count += 1
    elif content[i] == '}':
        if brace_count == 0:
            block_end = i + 1
            break
        brace_count -= 1

block = content[block_start:block_end]

# 1. Revert sdk_version: "core_platform" back to "system_server_current"
# Only in the service-permission block (not other modules)
new_block = block.replace('sdk_version: "core_platform"', 'sdk_version: "system_server_current"')
if new_block != block:
    print("Reverted sdk_version to system_server_current")
    block = new_block

# 2. Add platform_apis: true if not already present
if 'platform_apis: true' not in block:
    # Add after the name line
    name_pattern = r'(name: "service-permission",)'
    block = re.sub(name_pattern, r'\1\n    platform_apis: true,', block, count=1)
    print("Added platform_apis: true")
else:
    print("platform_apis: true already present")

content = content[:block_start] + block + content[block_end:]

if content != original:
    with open(path, 'w') as f:
        f.write(content)
    print("File saved successfully")
else:
    print("No changes made")
