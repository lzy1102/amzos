#!/usr/bin/env python3
"""Fix auto_fix_build.py to handle directory paths in 'already defined' errors.
Also fix service-permission by adding dex_preopt: { enabled: false }."""
import re
import os

# Fix 1: Patch auto_fix_build.py to handle directory paths
AUTO_FIX_FILE = '/root/auto_fix_build.py'

with open(AUTO_FIX_FILE, 'r') as f:
    content = f.read()

# Find the pattern 5b code and add directory handling
old_code = '''    for bp_file, module_name in already_defined_errors:
        bp_file = bp_file.strip()
        if not bp_file.startswith('/'):
            bp_file = os.path.join(AOSP_ROOT, bp_file)
        if bp_file and os.path.exists(bp_file):
            print(f"Fixing dexpreopt duplicate: disabling dex_preopt on {module_name} in {bp_file}", flush=True)
            if disable_dexpreopt(bp_file, module_name):
                fixes.append(f"Disabled dex_preopt on {module_name}")
        else:
            # Try to find the module's bp file
            found_file = find_bp_file_for_module(module_name)
            if found_file:
                print(f"Found module in {found_file}, disabling dex_preopt on {module_name}", flush=True)
                if disable_dexpreopt(found_file, module_name):
                    fixes.append(f"Disabled dex_preopt on {module_name}")
            else:
                print(f"  WARNING: Could not find bp file for {module_name}", flush=True)'''

new_code = '''    for bp_file, module_name in already_defined_errors:
        bp_file = bp_file.strip()
        if not bp_file.startswith('/'):
            bp_file = os.path.join(AOSP_ROOT, bp_file)
        # Handle directory paths - look for Android.bp inside
        if bp_file and os.path.isdir(bp_file):
            bp_file = os.path.join(bp_file, 'Android.bp')
        if bp_file and os.path.isfile(bp_file):
            print(f"Fixing dexpreopt duplicate: disabling dex_preopt on {module_name} in {bp_file}", flush=True)
            if disable_dexpreopt(bp_file, module_name):
                fixes.append(f"Disabled dex_preopt on {module_name}")
            else:
                # If module not found in the file, search for it
                found_file = find_bp_file_for_module(module_name)
                if found_file and found_file != bp_file:
                    print(f"  Found module in {found_file} instead", flush=True)
                    if disable_dexpreopt(found_file, module_name):
                        fixes.append(f"Disabled dex_preopt on {module_name}")
        else:
            # Try to find the module's bp file
            found_file = find_bp_file_for_module(module_name)
            if found_file:
                print(f"Found module in {found_file}, disabling dex_preopt on {module_name}", flush=True)
                if disable_dexpreopt(found_file, module_name):
                    fixes.append(f"Disabled dex_preopt on {module_name}")
            else:
                print(f"  WARNING: Could not find bp file for {module_name}", flush=True)'''

if old_code in content:
    content = content.replace(old_code, new_code)
    print("Patched auto_fix_build.py: directory handling for already_defined errors")
else:
    print("Pattern not found in auto_fix_build.py (may already be patched)")

with open(AUTO_FIX_FILE, 'w') as f:
    f.write(content)

# Fix 2: Add dex_preopt: { enabled: false } to service-permission
BP_FILE = '/root/aosp/packages/modules/Permission/service/Android.bp'

with open(BP_FILE, 'r') as f:
    content = f.read()

# Find the service-permission java_sdk_library block
block_start = content.find('java_sdk_library {')
while block_start != -1:
    name_pos = content.find('name: "service-permission"', block_start)
    if name_pos != -1 and name_pos - block_start < 200:  # Make sure it's in this block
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

        if block_end != -1:
            block = content[block_start:block_end]

            # Check if dex_preopt is already in the block
            if 'dex_preopt:' not in block:
                # Add dex_preopt: { enabled: false } after the name line
                name_pattern = r'(name: "service-permission",)'
                new_block = re.sub(name_pattern, r'\1\n    dex_preopt: {\n        enabled: false,\n    },', block, count=1)
                content = content[:block_start] + new_block + content[block_end:]
                print("Added dex_preopt: { enabled: false } to service-permission")
            elif 'enabled: false' in block:
                print("service-permission already has dex_preopt disabled")
            else:
                print("service-permission has dex_preopt but not disabled")
        break
    block_start = content.find('java_sdk_library {', block_start + 1)

with open(BP_FILE, 'w') as f:
    f.write(content)

print("All fixes complete")
