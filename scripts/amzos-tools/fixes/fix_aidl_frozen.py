#!/usr/bin/env python3
"""Fix aidl_interface versioning: set frozen:true, remove vndk_use_version and versions_with_info."""
import re

fp = '/root/aosp/frameworks/base/media/Android.bp'
with open(fp) as f:
    content = f.read()

# Fix 1: android.media.audio.common.types
# Change frozen: false -> frozen: true (only for this module, need to be careful)
# Remove vndk_use_version: "1",
# Remove versions_with_info section

# Strategy: work on each module block separately

def fix_aidl_interface(content, module_name):
    """Fix a specific aidl_interface block."""
    # Find the module block
    name_pattern = 'name: "' + module_name + '"'
    idx = content.find(name_pattern)
    if idx == -1:
        print("Module {} not found".format(module_name))
        return content

    # Find block start (the opening { before aidl_interface)
    block_start = content.rfind('aidl_interface {', 0, idx)
    if block_start == -1:
        print("aidl_interface block not found for {}".format(module_name))
        return content

    # Find block end by matching braces
    brace_start = content.find('{', block_start)
    depth = 1
    pos = brace_start + 1
    while pos < len(content) and depth > 0:
        if content[pos] == '{':
            depth += 1
        elif content[pos] == '}':
            depth -= 1
        pos += 1
    block_end = pos
    block = content[block_start:block_end]

    print("  Block length: {} chars".format(len(block)))

    changed = False

    # 1. Change frozen: false -> frozen: true
    new_block = block.replace('frozen: false,', 'frozen: true,', 1)
    if new_block != block:
        print("  OK: frozen: false -> frozen: true")
        block = new_block
        changed = True

    # 2. Remove vndk_use_version: "1",
    new_block = re.sub(r'\s*vndk_use_version:\s*"[^"]*",', '', block)
    if new_block != block:
        print("  OK: removed vndk_use_version")
        block = new_block
        changed = True

    # 3. Remove versions_with_info section
    # Pattern: versions_with_info: [ ... ],
    new_block = re.sub(r'\s*versions_with_info:\s*\[[^\]]*\],?', '', block, flags=re.DOTALL)
    if new_block != block:
        print("  OK: removed versions_with_info")
        block = new_block
        changed = True

    if changed:
        content = content[:block_start] + block + content[block_end:]
        print("  OK: {} fixed".format(module_name))
    else:
        print("  SKIP: {} no changes needed".format(module_name))

    return content

print("=== Fixing android.media.audio.common.types ===")
content = fix_aidl_interface(content, "android.media.audio.common.types")

print("\n=== Fixing android.media.soundtrigger.types ===")
content = fix_aidl_interface(content, "android.media.soundtrigger.types")

with open(fp, 'w') as f:
    f.write(content)

print("\n=== DONE ===")
