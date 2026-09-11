#!/usr/bin/env python3
"""Fix java_sdk_library modules that had sdk_version incorrectly changed to core_platform.
Revert sdk_version and add platform_apis: true instead."""
import re

def fix_java_sdk_library(path, module_name):
    """Fix a java_sdk_library module by reverting sdk_version and adding platform_apis: true."""
    with open(path, 'r') as f:
        content = f.read()

    original = content

    # Find the module block
    pattern = rf'(java_sdk_library \{{\s*\n\s*name: "{re.escape(module_name)}",)'
    match = re.search(pattern, content)
    if not match:
        print(f"  Could not find {module_name} in {path}")
        return False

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

    if block_end == -1:
        print(f"  Could not find end of block for {module_name}")
        return False

    block = content[block_start:block_end]
    new_block = block

    # 1. Remove sdk_version: "core_platform" from the block (it was incorrectly added)
    new_block = re.sub(r'\n\s*sdk_version:\s*"core_platform",', '', new_block)

    # 2. Add platform_apis: true if not already present
    if 'platform_apis: true' not in new_block:
        name_pattern = rf'(name: "{re.escape(module_name)}",)'
        new_block = re.sub(name_pattern, r'\1\n    platform_apis: true,', new_block, count=1)
        print(f"  Added platform_apis: true to {module_name}")
    else:
        print(f"  {module_name} already has platform_apis: true")

    # 3. Also remove any incorrectly added platform_apis: true that was added as a separate line
    # (from the earlier fix attempt on framework-connectivity-pre-jarjar which is a different module)

    content = content[:block_start] + new_block + content[block_end:]

    if content != original:
        with open(path, 'w') as f:
            f.write(content)
        print(f"  Fixed {module_name} in {path}")
        return True
    else:
        print(f"  No changes needed for {module_name}")
        return False

# Fix framework-connectivity
fix_java_sdk_library('/root/aosp/packages/modules/Connectivity/framework/Android.bp', 'framework-connectivity')

# Fix framework-connectivity-t
fix_java_sdk_library('/root/aosp/packages/modules/Connectivity/framework-t/Android.bp', 'framework-connectivity-t')

print("Done!")
