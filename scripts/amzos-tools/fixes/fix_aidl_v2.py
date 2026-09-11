#!/usr/bin/env python3
"""Fix aidl_interface: disable VNDK to avoid needing frozen API directories."""
import re

fp = '/root/aosp/frameworks/base/media/Android.bp'
with open(fp) as f:
    content = f.read()

def fix_aidl_interface_v2(content, module_name, has_imports=False):
    """Fix aidl_interface: frozen:false, no vndk, no versions_with_info."""
    name_pattern = 'name: "' + module_name + '"'
    idx = content.find(name_pattern)
    if idx == -1:
        print("Module {} not found".format(module_name))
        return content

    block_start = content.rfind('aidl_interface {', 0, idx)
    if block_start == -1:
        return content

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

    changed = False

    # 1. frozen: true -> frozen: false
    if 'frozen: true,' in block:
        block = block.replace('frozen: true,', 'frozen: false,', 1)
        print("  OK: frozen: true -> false")
        changed = True
    elif 'frozen: false,' not in block:
        # Add frozen: false after stability line
        block = re.sub(r'(stability:\s*"vintf",)', r'\1\n    frozen: false,', block, count=1)
        print("  OK: added frozen: false")
        changed = True

    # 2. Disable VNDK in ndk backend: vndk: { enabled: true } -> vndk: { enabled: false }
    new_block = block.replace('vndk: {\n                enabled: true,\n            },', 'vndk: {\n                enabled: false,\n            },')
    new_block = new_block.replace('vndk: {\n            enabled: true,\n        },', 'vndk: {\n            enabled: false,\n        },')
    # Also handle single-line format
    new_block = re.sub(r'vndk:\s*\{\s*enabled:\s*true,?\s*\}', 'vndk: { enabled: false }', new_block)
    if new_block != block:
        print("  OK: disabled VNDK")
        block = new_block
        changed = True

    # 3. Fix imports: remove -V1 suffix (unfrozen interface has no version)
    if has_imports:
        new_block = block.replace('android.media.audio.common.types-V1', 'android.media.audio.common.types')
        if new_block != block:
            print("  OK: removed -V1 suffix from imports")
            block = new_block
            changed = True

    if changed:
        content = content[:block_start] + block + content[block_end:]
        print("  OK: {} fixed".format(module_name))
    else:
        print("  SKIP: {} no changes needed".format(module_name))

    return content

print("=== Fixing android.media.audio.common.types ===")
content = fix_aidl_interface_v2(content, "android.media.audio.common.types", has_imports=False)

print("\n=== Fixing android.media.soundtrigger.types ===")
content = fix_aidl_interface_v2(content, "android.media.soundtrigger.types", has_imports=True)

with open(fp, 'w') as f:
    f.write(content)

# Verify balance
brace_count = 0
bracket_count = 0
for char in content:
    if char == '{':
        brace_count += 1
    elif char == '}':
        brace_count -= 1
    elif char == '[':
        bracket_count += 1
    elif char == ']':
        bracket_count -= 1
print("\nBrace balance: {} (should be 0)".format(brace_count))
print("Bracket balance: {} (should be 0)".format(bracket_count))
