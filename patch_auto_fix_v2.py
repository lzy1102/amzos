#!/usr/bin/env python3
"""Patch auto_fix_build.py v2:
1. Revert the skip logic for com.android.art.debug (too aggressive)
2. Update 'already defined' pattern to disable dexpreopt instead of removing apex_available
3. Add disable_dexpreopt function"""

import re

FILE = '/root/auto_fix_build.py'

with open(FILE, 'r') as f:
    content = f.read()

# Patch 1: Revert the skip logic for com.android.art.debug
old_skip = '''    # Check if apex_available already contains this APEX
    if f'"{apex_name}"' in block and 'apex_available' in block:
        print(f"  {module_name} already has {apex_name} in apex_available", flush=True)
        return False

    # Skip adding com.android.art.debug if com.android.art is already present
    # (causes dexpreopt duplicate module definition errors)
    if apex_name == "com.android.art.debug" and '"com.android.art"' in block and 'apex_available' in block:
        print(f"  Skipping {apex_name} for {module_name} (already has com.android.art, would cause dexpreopt conflict)", flush=True)
        return False'''

new_skip = '''    # Check if apex_available already contains this APEX
    if f'"{apex_name}"' in block and 'apex_available' in block:
        print(f"  {module_name} already has {apex_name} in apex_available", flush=True)
        return False'''

if old_skip in content:
    content = content.replace(old_skip, new_skip)
    print("Patch 1 applied: reverted skip logic for com.android.art.debug")
else:
    print("Patch 1: pattern not found (may already be reverted)")

# Patch 2: Replace the "already defined" pattern to disable dexpreopt instead
old_pattern = '''    # Pattern 5b: "MODULE.TARGET.ETC... already defined" dexpreopt duplicate
    # Fix: remove com.android.art.debug from apex_available of the conflicting module
    already_defined_errors = re.findall(
        r'error: ([^:]+): MODULE\\.TARGET\\.ETC\\.(\\w+)-dexpreopt-\\S+@com\\.android\\.art@\\S+ already defined by \\1',
        output
    )
    for bp_file, module_name in already_defined_errors:
        bp_file = bp_file.strip()
        if not bp_file.startswith('/'):
            bp_file = os.path.join(AOSP_ROOT, bp_file)
        if os.path.exists(bp_file):
            print(f"Fixing dexpreopt duplicate: removing com.android.art.debug from {module_name} in {bp_file}", flush=True)
            if remove_apex_available(bp_file, module_name, "com.android.art.debug"):
                fixes.append(f"Removed com.android.art.debug from apex_available on {module_name}")'''

new_pattern = '''    # Pattern 5b: "MODULE.TARGET.ETC... already defined" dexpreopt duplicate
    # Fix: disable dex_preopt on the conflicting module (keeps apex_available intact)
    already_defined_errors = re.findall(
        r'error: ([^:]+): MODULE\\.TARGET\\.ETC\\.(\\w+)-dexpreopt-\\S+@com\\.android\\.art@\\S+ already defined by \\1',
        output
    )
    for bp_file, module_name in already_defined_errors:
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

if old_pattern in content:
    content = content.replace(old_pattern, new_pattern)
    print("Patch 2 applied: updated already defined pattern to disable dexpreopt")
else:
    print("Patch 2: pattern not found")

# Patch 3: Add disable_dexpreopt function after remove_apex_available
old_func = '''def remove_apex_available(bp_file, module_name, apex_name):'''

new_func = '''def disable_dexpreopt(bp_file, module_name):
    """Disable dex_preopt on a module by setting enabled: false."""
    with open(bp_file, 'r') as f:
        content = f.read()

    original = content
    start, end, block = find_module_block(content, module_name)
    if block is None:
        print(f"  Could not find module {module_name} in {bp_file}", flush=True)
        return False

    # Check if dex_preopt is already disabled
    if 'dex_preopt: {' in block and 'enabled: false' in block:
        print(f"  {module_name} already has dex_preopt disabled", flush=True)
        return False

    # Check if dex_preopt block exists
    if 'dex_preopt: {' not in block:
        print(f"  {module_name} does not have dex_preopt block", flush=True)
        return False

    # Replace the dex_preopt block with enabled: false
    # Match the entire dex_preopt: { ... } block
    dex_pattern = r'dex_preopt:\s*\{[^}]*\},?'
    new_dex = 'dex_preopt: {\\n        enabled: false,\\n    },'
    new_block = re.sub(dex_pattern, new_dex, block, count=1)
    if new_block != block:
        content = content[:start] + new_block + content[end:]
        print(f"  Disabled dex_preopt on {module_name} in {bp_file}", flush=True)

    if content != original:
        with open(bp_file, 'w') as f:
            f.write(content)
        return True
    return False

def remove_apex_available(bp_file, module_name, apex_name):'''

if old_func in content:
    content = content.replace(old_func, new_func)
    print("Patch 3 applied: added disable_dexpreopt function")
else:
    print("Patch 3: pattern not found")

with open(FILE, 'w') as f:
    f.write(content)

print("Patching complete")
