#!/usr/bin/env python3
"""Fix all duplicate min_sdk_version properties in .bp files.
When a duplicate is found (one added by script after name, and original elsewhere),
remove the script-added one and change the original to '29'."""
import os
import re

AOSP_ROOT = '/root/aosp'

def fix_duplicate_min_sdk(bp_file):
    """Fix duplicate min_sdk_version in a single .bp file."""
    with open(bp_file, 'r') as f:
        content = f.read()

    original = content
    lines = content.split('\n')
    new_lines = []
    i = 0
    changed = False

    while i < len(lines):
        line = lines[i]

        # Check if this line has a module definition with name
        name_match = re.search(r'name:\s*"([^"]+)"', line)

        # If we see min_sdk_version: "29" right after a name line, check for duplicate
        if (i > 0 and 'min_sdk_version: "29"' in line and
            re.search(r'name:\s*"', lines[i-1] if i > 0 else '')):

            # This might be a script-added min_sdk_version. Check if there's another
            # min_sdk_version in the same module block
            # Find the end of this module block
            brace_count = 0
            found_open = False
            block_end = i
            for j in range(i, min(i + 200, len(lines))):
                if '{' in lines[j]:
                    brace_count += lines[j].count('{')
                    found_open = True
                if '}' in lines[j]:
                    brace_count -= lines[j].count('}')
                    if found_open and brace_count <= 0:
                        block_end = j
                        break

            # Check for another min_sdk_version in the block (excluding current line)
            has_other = False
            other_line_idx = -1
            for j in range(i+1, block_end+1):
                if 'min_sdk_version' in lines[j] and j != i:
                    has_other = True
                    other_line_idx = j
                    break

            if has_other:
                # Skip this line (remove the duplicate) and change the other one to "29"
                print(f"  {bp_file}:{i+1}: removing duplicate min_sdk_version: 29")
                # Change the other min_sdk_version to "29"
                other_line = lines[other_line_idx]
                lines[other_line_idx] = re.sub(
                    r'min_sdk_version:\s*"[^"]*"',
                    'min_sdk_version: "29"',
                    other_line
                )
                print(f"  {bp_file}:{other_line_idx+1}: changed to min_sdk_version: 29")
                changed = True
                i += 1
                continue

        new_lines.append(line)
        i += 1

    if changed:
        with open(bp_file, 'w') as f:
            f.write('\n'.join(new_lines))
        return True
    return False

# Find all .bp files with potential duplicates
# Search for files that have min_sdk_version: "29" on a line right after a name line
result = os.popen(
    f'grep -rl --include="*.bp" "min_sdk_version" {AOSP_ROOT} 2>/dev/null'
).read().strip().split('\n')

total_fixed = 0
for bp_file in result:
    if bp_file and os.path.exists(bp_file):
        if fix_duplicate_min_sdk(bp_file):
            total_fixed += 1

print(f"\nTotal files fixed: {total_fixed}")
