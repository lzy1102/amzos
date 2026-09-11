#!/usr/bin/env python3
"""
Fix remaining visibility issues:
1. framework-location: ensure impl_library_visibility is set to public
2. framework-connectivity-tiramisu-updatable-sources: add //frameworks/base/api to visibility
"""
import re

FIXES = [
    # (filepath, module_name, needed_visibility, property_to_fix)
    # property_to_fix can be 'visibility', 'impl_library_visibility', or 'both'
    ("/root/aosp/frameworks/base/location/Android.bp", "framework-location", "//frameworks/base/api", "impl_library_visibility"),
    ("/root/aosp/packages/modules/Connectivity/framework-t/Android.bp", "framework-connectivity-tiramisu-updatable-sources", "//frameworks/base/api", "visibility"),
]

for filepath, module_name, needed_vis, prop in FIXES:
    print(f"\n=== Fixing {module_name} in {filepath} ===")
    try:
        with open(filepath, 'r') as f:
            content = f.read()
    except FileNotFoundError:
        print(f"  FILE NOT FOUND")
        continue

    # Find the module block
    idx = content.find('name: "' + module_name + '"')
    if idx == -1:
        print(f"  Module '{module_name}' not found, trying partial match...")
        # Try partial match
        idx = content.find('name: "' + module_name.split('.')[0] + '"')
        if idx == -1:
            print(f"  Still not found")
            continue
        # Get the actual name
        name_match = re.search(r'name:\s*"([^"]+)"', content[idx:idx+100])
        if name_match:
            print(f"  Found module: {name_match.group(1)}")
            module_name = name_match.group(1)

    block_start = content.rfind('{', 0, idx)
    if block_start == -1:
        print(f"  Could not find block start")
        continue

    depth = 1
    pos = idx
    while pos < len(content) and depth > 0:
        if content[pos] == '{':
            depth += 1
        elif content[pos] == '}':
            depth -= 1
        pos += 1
    block_end = pos
    block = content[block_start:block_end]

    print(f"  Block size: {len(block)} chars")

    # Check what visibility properties exist
    for p in ['visibility', 'impl_library_visibility']:
        vis_match = re.search(p + r':\s*\[([^\]]*)\]', block)
        if vis_match:
            vis_items = re.findall(r'"([^"]+)"', vis_match.group(1))
            print(f"  {p}: {vis_items}")
            if needed_vis in vis_items:
                print(f"    -> Already has {needed_vis}")
            elif '//visibility:public' in vis_items:
                print(f"    -> Already public")
        else:
            print(f"  {p}: not set")

    # Fix the specified property
    if prop == 'impl_library_visibility':
        vis_match = re.search(r'impl_library_visibility:\s*\[([^\]]*)\]', block)
        if vis_match:
            vis_content = vis_match.group(1)
            if needed_vis in vis_content:
                print(f"  Already has {needed_vis} in impl_library_visibility")
                continue
            if '//visibility:public' in vis_content:
                print(f"  Already public in impl_library_visibility")
                continue
            # Add to existing
            new_vis = vis_content.rstrip()
            if new_vis.strip() and not new_vis.rstrip().endswith(','):
                new_vis += ','
            new_vis += '\n        "' + needed_vis + '",\n    '
            new_block = block[:vis_match.start()] + 'impl_library_visibility: [' + new_vis + ']' + block[vis_match.end():]
        else:
            # Add impl_library_visibility after name line
            name_pattern = r'(name:\s*"' + re.escape(module_name) + r'",)'
            new_block = re.sub(
                name_pattern,
                '\\1\n    impl_library_visibility: ["//visibility:public"],',
                block,
                count=1
            )
            if new_block == block:
                print(f"  Could not add impl_library_visibility")
                continue
    elif prop == 'visibility':
        vis_match = re.search(r'visibility:\s*\[([^\]]*)\]', block)
        if vis_match:
            vis_content = vis_match.group(1)
            if needed_vis in vis_content:
                print(f"  Already has {needed_vis} in visibility")
                continue
            if '//visibility:public' in vis_content:
                print(f"  Already public in visibility")
                continue
            # Add to existing
            new_vis = vis_content.rstrip()
            if new_vis.strip() and not new_vis.rstrip().endswith(','):
                new_vis += ','
            new_vis += '\n        "' + needed_vis + '",\n    '
            new_block = block[:vis_match.start()] + 'visibility: [' + new_vis + ']' + block[vis_match.end():]
        else:
            # Add visibility after name line
            name_pattern = r'(name:\s*"' + re.escape(module_name) + r'",)'
            new_block = re.sub(
                name_pattern,
                '\\1\n    visibility: ["//visibility:public"],',
                block,
                count=1
            )
            if new_block == block:
                print(f"  Could not add visibility")
                continue

    content = content[:block_start] + new_block + content[block_end:]
    with open(filepath, 'w') as f:
        f.write(content)
    print(f"  OK: fixed")

print("\n=== DONE ===")
