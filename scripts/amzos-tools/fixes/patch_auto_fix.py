#!/usr/bin/env python3
"""Patch auto_fix_build.py to:
1. Skip adding com.android.art.debug to modules that already have com.android.art
   (avoids dexpreopt duplicate module definition errors)
2. Add pattern to handle 'MODULE.TARGET.ETC... already defined' errors by removing
   com.android.art.debug from apex_available"""

import re

FILE = '/root/auto_fix_build.py'

with open(FILE, 'r') as f:
    content = f.read()

# Patch 1: Add check in add_apex_available to skip com.android.art.debug if com.android.art exists
old_check = '''    # Check if apex_available already contains this APEX
    if f'"{apex_name}"' in block and 'apex_available' in block:
        print(f"  {module_name} already has {apex_name} in apex_available", flush=True)
        return False'''

new_check = '''    # Check if apex_available already contains this APEX
    if f'"{apex_name}"' in block and 'apex_available' in block:
        print(f"  {module_name} already has {apex_name} in apex_available", flush=True)
        return False

    # Skip adding com.android.art.debug if com.android.art is already present
    # (causes dexpreopt duplicate module definition errors)
    if apex_name == "com.android.art.debug" and '"com.android.art"' in block and 'apex_available' in block:
        print(f"  Skipping {apex_name} for {module_name} (already has com.android.art, would cause dexpreopt conflict)", flush=True)
        return False'''

if old_check in content:
    content = content.replace(old_check, new_check)
    print("Patch 1 applied: add_apex_available skip logic")
else:
    print("Patch 1: already applied or pattern not found")

# Patch 2: Add pattern for "already defined" dexpreopt errors
# Insert before Pattern 6 (LOCAL_SOONG_DEX_JAR)
old_pattern6 = '''    # Pattern 6: "Installable device module must have LOCAL_SOONG_DEX_JAR set"'''

new_pattern6 = '''    # Pattern 5b: "MODULE.TARGET.ETC... already defined" dexpreopt duplicate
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
                fixes.append(f"Removed com.android.art.debug from apex_available on {module_name}")

    # Pattern 6: "Installable device module must have LOCAL_SOONG_DEX_JAR set"'''

if old_pattern6 in content:
    content = content.replace(old_pattern6, new_pattern6)
    print("Patch 2 applied: already defined pattern")
else:
    print("Patch 2: already applied or pattern not found")

# Patch 3: Add remove_apex_available function before add_apex_available
old_func_start = '''def add_apex_available(bp_file, module_name, apex_name):'''

new_func_start = '''def remove_apex_available(bp_file, module_name, apex_name):
    """Remove an APEX name from a module's apex_available list."""
    with open(bp_file, 'r') as f:
        content = f.read()

    original = content
    start, end, block = find_module_block(content, module_name)
    if block is None:
        print(f"  Could not find module {module_name} in {bp_file}", flush=True)
        return False

    # Check if apex_available contains this APEX
    if f'"{apex_name}"' not in block or 'apex_available' not in block:
        print(f"  {module_name} does not have {apex_name} in apex_available", flush=True)
        return False

    # Remove the APEX from the apex_available list
    # Match patterns like:  "com.android.art.debug",  or  "com.android.art.debug"
    patterns = [
        rf'(\\s*)"{re.escape(apex_name)}",\\n',  # with trailing comma and newline
        rf'(\\s*)"{re.escape(apex_name)}",?',    # with optional trailing comma
    ]
    for pat in patterns:
        new_block = re.sub(pat, '', block)
        if new_block != block:
            content = content[:start] + new_block + content[end:]
            print(f"  Removed {apex_name} from apex_available on {module_name} in {bp_file}", flush=True)
            break

    if content != original:
        with open(bp_file, 'w') as f:
            f.write(content)
        return True
    return False

def add_apex_available(bp_file, module_name, apex_name):'''

if old_func_start in content:
    content = content.replace(old_func_start, new_func_start)
    print("Patch 3 applied: remove_apex_available function")
else:
    print("Patch 3: already applied or pattern not found")

with open(FILE, 'w') as f:
    f.write(content)

print("Patching complete")
