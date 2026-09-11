#!/usr/bin/env python3
"""
Fix visibility issues for service-art, service-media-s, service-permission modules.
Add "//frameworks/base/api" to their visibility, or change //visibility:private to public.
"""
import re
import sys

MODULES = [
    {
        "file": "/root/aosp/art/libartservice/service/Android.bp",
        "name": "service-art",
    },
    {
        "file": "/root/aosp/packages/modules/Media/apex/service/Android.bp",
        "name": "service-media-s",
    },
    {
        "file": "/root/aosp/packages/modules/Permission/service/Android.bp",
        "name": "service-permission",
    },
]

NEEDED_VIS = "//frameworks/base/api"

for mod in MODULES:
    filepath = mod["file"]
    name = mod["name"]

    try:
        with open(filepath, 'r') as f:
            content = f.read()
    except FileNotFoundError:
        print(f"ERROR: file not found: {filepath}")
        continue

    # Find the java_sdk_library block for this module
    # We need to find the block that contains name: "xxx"
    pattern = r'(java_sdk_library\s*\{[^}]*?name:\s*"' + re.escape(name) + r'"[^}]*?\})'
    m = re.search(pattern, content, re.DOTALL)
    if not m:
        # Try with deeper nesting (visibility list may have nested brackets)
        # Find the module block manually
        idx = content.find('name: "' + name + '"')
        if idx == -1:
            print(f"ERROR: could not find module '{name}' in {filepath}")
            continue
        # Find the start of the block (search backwards for '{')
        start = content.rfind('{', 0, idx)
        # Find the end of the block (match braces)
        depth = 1
        pos = idx
        while pos < len(content) and depth > 0:
            if content[pos] == '{':
                depth += 1
            elif content[pos] == '}':
                depth -= 1
            pos += 1
        block = content[start:pos]
        block_start = start
        block_end = pos
    else:
        block = m.group(0)
        block_start = m.start()
        block_end = m.end()

    # Check if visibility already includes the needed path
    if NEEDED_VIS in block:
        print(f"INFO: '{name}' in {filepath} already has visibility '{NEEDED_VIS}'")
        continue

    # Check current visibility
    vis_match = re.search(r'visibility:\s*\[([^\]]*)\]', block)
    if vis_match:
        vis_content = vis_match.group(1)
        if '//visibility:private' in vis_content:
            # Replace private with public
            new_block = block.replace(
                'visibility: ["//visibility:private"]',
                'visibility: ["//visibility:public"]'
            )
            if new_block == block:
                # Try alternate formatting
                new_block = block.replace(
                    '//visibility:private',
                    '//visibility:public'
                )
            content = content[:block_start] + new_block + content[block_end:]
            print(f"OK: changed '{name}' visibility from private to public in {filepath}")
        elif '//visibility:public' in vis_content:
            print(f"INFO: '{name}' already has public visibility")
            continue
        else:
            # Add to existing visibility list
            new_vis = vis_content.rstrip()
            if new_vis.endswith(','):
                pass
            elif new_vis.strip():
                new_vis += ','
            new_vis += f'\n        "{NEEDED_VIS}",\n    '
            new_block = block[:vis_match.start()] + f'visibility: [{new_vis}]' + block[vis_match.end():]
            content = content[:block_start] + new_block + content[block_end:]
            print(f"OK: added '{NEEDED_VIS}' to '{name}' visibility in {filepath}")
    else:
        # No visibility property, add one after name line
        name_pattern = r'(name:\s*"' + re.escape(name) + r'",)'
        new_block = re.sub(
            name_pattern,
            r'\1\n    visibility: ["//visibility:public"],',
            block,
            count=1
        )
        if new_block == block:
            print(f"ERROR: could not add visibility to '{name}' in {filepath}")
            continue
        content = content[:block_start] + new_block + content[block_end:]
        print(f"OK: added public visibility to '{name}' in {filepath}")

    with open(filepath, 'w') as f:
        f.write(content)

print("\n=== DONE ===")
