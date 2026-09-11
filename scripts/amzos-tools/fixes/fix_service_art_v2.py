#!/usr/bin/env python3
"""Fix service-art: remove com.android.art.debug from apex_available (robust version)."""
import re

BP_FILE = '/root/aosp/art/libartservice/service/Android.bp'

with open(BP_FILE, 'r') as f:
    content = f.read()

# Find the service-art java_sdk_library block
block_start = content.find('java_sdk_library {')
if block_start == -1:
    print("Could not find java_sdk_library block")
    exit(1)

# Find the name: "service-art" within this block
name_pos = content.find('name: "service-art"', block_start)
if name_pos == -1:
    print("Could not find service-art module")
    exit(1)

# Find the end of the block (matching braces)
brace_pos = content.rfind('{', block_start, name_pos)
brace_count = 0
block_end = -1
for i in range(brace_pos, len(content)):
    if content[i] == '{':
        brace_count += 1
    elif content[i] == '}':
        brace_count -= 1
        if brace_count == 0:
            block_end = i + 1
            break

if block_end == -1:
    print("Could not find end of service-art block")
    exit(1)

block = content[block_start:block_end]
print(f"Found service-art block at lines {block_start}-{block_end}")

# Remove any line containing "com.android.art.debug" from the block
# Use regex to handle any indentation
new_block = re.sub(r'\n\s*"com\.android\.art\.debug",?', '', block)

if new_block != block:
    content = content[:block_start] + new_block + content[block_end:]
    with open(BP_FILE, 'w') as f:
        f.write(content)
    print("Removed com.android.art.debug from service-art apex_available")
else:
    print("No com.android.art.debug found in service-art block (already clean)")
