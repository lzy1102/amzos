#!/usr/bin/env python3
"""Fix microdroid kernel panic: nil check in Soong + comment out module chain."""
import re
import sys

# Fix 1: Add nil check in avb_add_hash_footer.go
SOONG_FILE = '/root/aosp/build/soong/filesystem/avb_add_hash_footer.go'

with open(SOONG_FILE, 'r') as f:
    content = f.read()

old = (
    '\tinput := android.PathForModuleSrc(ctx, proptools.String(a.properties.Src))\n'
    '\ta.output = android.PathForModuleOut(ctx, a.installFileName()).OutputPath\n'
    '\tbuilder.Command().Text("cp").Input(input).Output(a.output)'
)

new = (
    '\tinput := android.PathForModuleSrc(ctx, proptools.String(a.properties.Src))\n'
    '\tif input == nil {\n'
    '\t\tctx.PropertyErrorf("src", "source path resolved to nil")\n'
    '\t\treturn\n'
    '\t}\n'
    '\ta.output = android.PathForModuleOut(ctx, a.installFileName()).OutputPath\n'
    '\tbuilder.Command().Text("cp").Input(input).Output(a.output)'
)

if old in content:
    content = content.replace(old, new)
    with open(SOONG_FILE, 'w') as f:
        f.write(content)
    print(f'Fixed nil check in {SOONG_FILE}')
elif 'source path resolved to nil' in content:
    print(f'Nil check already present in {SOONG_FILE}')
else:
    print(f'WARNING: Could not find target code in {SOONG_FILE}')
    sys.exit(1)

# Fix 2: Comment out entire microdroid_gki-android14-6.1 kernel module chain
BP_FILE = '/root/aosp/packages/modules/Virtualization/microdroid/Android.bp'

MODULES_TO_DISABLE = [
    'microdroid_gki-android14-6.1_kernel_signed',
    'microdroid_gki-android14-6.1_kernel_signed-lz4',
    'microdroid_gki-android14-6.1_kernel',
    'microdroid_kernel_hashes_rs',
    'libmicrodroid_kernel_hashes',
    'microdroid_gki-android14-6.1_initrd_normal_hashdesc',
    'microdroid_gki-android14-6.1_initrd_debug_hashdesc',
]

with open(BP_FILE, 'r') as f:
    content = f.read()

def find_module_block(content, module_name):
    pattern = rf'\w+ \{{\s*\n\s*name: "{re.escape(module_name)}",'
    match = re.search(pattern, content)
    if not match:
        return None, None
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
        return None, None
    # Extend to include trailing newline
    if block_end < len(content) and content[block_end] == '\n':
        block_end += 1
    return block_start, block_end

changed = False
for module_name in MODULES_TO_DISABLE:
    start, end = find_module_block(content, module_name)
    if start is None:
        # Check if already commented out
        if f'DISABLED: {module_name}' in content:
            print(f'  {module_name}: already commented out')
        else:
            print(f'  {module_name}: not found (may not exist)')
        continue

    block = content[start:end]
    # Check if already commented out
    if f'DISABLED: {module_name}' in content:
        print(f'  {module_name}: already commented out')
        continue

    # Comment out the block
    commented = f'/* DISABLED: {module_name} (microdroid kernel chain - sparse checkout)\n{block}*/\n'
    content = content[:start] + commented + content[end:]
    changed = True
    print(f'  {module_name}: commented out')

if changed:
    with open(BP_FILE, 'w') as f:
        f.write(content)
    print(f'Updated {BP_FILE}')
else:
    print(f'No changes needed to {BP_FILE}')
