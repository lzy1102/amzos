#!/usr/bin/env python3
"""Fix all SDK version conflicts by setting min_sdk_version to 30 on conflicting apex modules."""
import re
import os
import subprocess

AOSP_ROOT = '/root/aosp'
BUILD_LOG = '/root/build_auto.log'

def find_apex_modules_with_sdk_conflict():
    """Extract apex module names from 'newer SDK(30)' errors."""
    modules = set()
    try:
        with open(BUILD_LOG, 'r') as f:
            content = f.read()
        # Pattern: for "com.android.xxx": newer SDK(30)
        pattern = r'for "([^"]+)": newer SDK\(30\)'
        for match in re.finditer(pattern, content):
            modules.add(match.group(1))
    except Exception as e:
        print(f"Error reading log: {e}")
    return modules

def find_bp_file_for_module(module_name):
    """Find the .bp file containing an apex module definition."""
    try:
        result = subprocess.run(
            ['grep', '-rl', f'name: "{module_name}"', '--include=*.bp', AOSP_ROOT],
            capture_output=True, text=True, timeout=120
        )
        files = [f for f in result.stdout.strip().split('\n') if f]
        return files[0] if files else None
    except Exception:
        return None

def fix_min_sdk_version(bp_file, module_name):
    """Change min_sdk_version from 29 to 30 for the given module in bp_file."""
    with open(bp_file, 'r') as f:
        content = f.read()

    # Find the module block and change its min_sdk_version
    # Pattern: name: "module_name" ... min_sdk_version: "29"
    pattern = rf'(\{{[^}}]*name:\s*"{re.escape(module_name)}"[^}}]*min_sdk_version:\s*")29(")'

    new_content, count = re.subn(pattern, r'\g<1>30\g<2>', content, flags=re.DOTALL)

    if count > 0:
        with open(bp_file, 'w') as f:
            f.write(new_content)
        print(f"  Fixed: {module_name} in {bp_file} (29 -> 30)")
        return True
    else:
        # Try adding min_sdk_version if not present
        # Find the module block
        name_pattern = rf'(name:\s*"{re.escape(module_name)}",)'
        match = re.search(name_pattern, content)
        if match:
            # Check if min_sdk_version already exists
            block_start = content.rfind('{', 0, match.start())
            brace_count = 0
            block_end = -1
            for i in range(block_start, len(content)):
                if content[i] == '{':
                    brace_count += 1
                elif content[i] == '}':
                    brace_count -= 1
                    if brace_count == 0:
                        block_end = i + 1
                        break

            if block_end > 0:
                block = content[block_start:block_end]
                if 'min_sdk_version' not in block:
                    # Add min_sdk_version after name line
                    new_block = re.sub(
                        name_pattern,
                        f'\\1\n    min_sdk_version: "30",',
                        block
                    )
                    content = content[:block_start] + new_block + content[block_end:]
                    with open(bp_file, 'w') as f:
                        f.write(content)
                    print(f"  Added min_sdk_version: 30 to {module_name} in {bp_file}")
                    return True
                else:
                    # min_sdk_version exists but is not 29 (maybe already 30?)
                    print(f"  {module_name} already has min_sdk_version (not 29) in {bp_file}")
                    return False

    print(f"  Could not fix {module_name} in {bp_file}")
    return False

def main():
    print("=== Finding SDK conflict modules ===")
    modules = find_apex_modules_with_sdk_conflict()
    print(f"Found {len(modules)} modules with SDK conflict: {modules}")

    fixed = 0
    for module in sorted(modules):
        bp_file = find_bp_file_for_module(module)
        if bp_file:
            print(f"\nProcessing: {module} in {bp_file}")
            if fix_min_sdk_version(bp_file, module):
                fixed += 1
        else:
            print(f"  Could not find .bp file for {module}")

    print(f"\n=== Fixed {fixed}/{len(modules)} modules ===")

if __name__ == '__main__':
    main()
