#!/usr/bin/env python3
"""Fix UWB aidl_interface min_sdk_version: Tiramisu -> 29, add to java backend."""
import re

BP_FILE = '/root/aosp/hardware/interfaces/uwb/aidl/Android.bp'

with open(BP_FILE, 'r') as f:
    content = f.read()

original = content

# Fix 1: Replace all min_sdk_version: "Tiramisu" with "29"
content = content.replace('min_sdk_version: "Tiramisu"', 'min_sdk_version: "29"')

# Fix 2: Add min_sdk_version: "29" to java backends that don't have it
# Find java backend blocks within aidl_interface and add min_sdk_version if missing
# Pattern: java: { sdk_version: "...", enabled: true, ... } without min_sdk_version
def add_min_sdk_to_java_backend(content):
    # Find "java: {" blocks
    pattern = r'(java:\s*\{[^}]*?sdk_version:\s*"[^"]*",\s*\n\s*enabled:\s*true,)'
    matches = list(re.finditer(pattern, content))
    for match in reversed(matches):  # Reverse to preserve indices
        block = match.group(1)
        if 'min_sdk_version' not in block:
            # Add min_sdk_version after enabled: true,
            new_block = block.replace(
                'enabled: true,',
                'enabled: true,\n            min_sdk_version: "29",'
            )
            content = content[:match.start()] + new_block + content[match.end():]
    return content

content = add_min_sdk_to_java_backend(content)

if content != original:
    with open(BP_FILE, 'w') as f:
        f.write(content)
    print(f'Fixed UWB min_sdk_version in {BP_FILE}')
else:
    print(f'No changes needed in {BP_FILE}')
