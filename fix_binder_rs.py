#!/usr/bin/env python3
"""Fix duplicate min_sdk_version in libbinder_rs and update the regex pattern."""
import re

# Fix the libbinder_rs module
path = '/root/aosp/frameworks/native/libs/binder/rust/Android.bp'
with open(path, 'r') as f:
    content = f.read()

# Find the libbinder_rs module block
pattern = r'(rust_library \{\s*\n\s*name: "libbinder_rs",)'
match = re.search(pattern, content)
if not match:
    # Try other module types
    pattern = r'(\w+ \{\s*\n\s*name: "libbinder_rs",)'
    match = re.search(pattern, content)

if match:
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

    if block_end > 0:
        block = content[block_start:block_end]
        # Remove the script-added min_sdk_version: "29" (the one right after name)
        # and change any min_sdk_version: "Tiramisu" to min_sdk_version: "29"
        lines = block.split('\n')
        new_lines = []
        skip_next_29 = False
        found_name = False

        for line in lines:
            if 'name: "libbinder_rs"' in line:
                found_name = True
                new_lines.append(line)
                continue

            # Skip the min_sdk_version: "29" that was added right after name
            if found_name and line.strip() == 'min_sdk_version: "29",':
                # Check if this is the one right after name (within 2 lines)
                if len(new_lines) > 0 and 'name:' in new_lines[-1]:
                    print(f"Removing duplicate min_sdk_version: 29 after name")
                    continue

            # Change Tiramisu to 29
            if 'min_sdk_version: "Tiramisu"' in line:
                line = line.replace('min_sdk_version: "Tiramisu"', 'min_sdk_version: "29"')
                print(f"Changed Tiramisu to 29")

            new_lines.append(line)

        new_block = '\n'.join(new_lines)
        content = content[:block_start] + new_block + content[block_end:]

        with open(path, 'w') as f:
            f.write(content)
        print("Fixed libbinder_rs")
else:
    print("ERROR: Could not find libbinder_rs module")
