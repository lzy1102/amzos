#!/usr/bin/env python3
"""
Auto-fix all visibility errors by parsing build log and adding //frameworks/base/api
to the visibility of all modules that are reported as 'not visible'.
"""
import re
import sys
import os

LOG_FILE = "/root/build_aosp_full.log"
AOSP_ROOT = "/root/aosp"
NEEDED_VIS = "//frameworks/base/api"

def parse_log():
    """Extract (module_path, module_name) from build log."""
    results = []
    try:
        with open(LOG_FILE, 'r') as f:
            for line in f:
                # Pattern: depends on //path:module which is not visible
                m = re.search(r'depends on //(\S+):(\S+) which is not visible', line)
                if m:
                    path = m.group(1)
                    module = m.group(2)
                    filepath = os.path.join(AOSP_ROOT, path, "Android.bp")
                    results.append((filepath, module))
    except FileNotFoundError:
        print(f"WARNING: {LOG_FILE} not found")
    return results

def fix_visibility(filepath, module_name):
    """Add //frameworks/base/api to module's visibility."""
    try:
        with open(filepath, 'r') as f:
            content = f.read()
    except FileNotFoundError:
        print(f"  ERROR: file not found: {filepath}")
        return False

    # Find the module block containing name: "module_name"
    idx = content.find('name: "' + module_name + '"')
    if idx == -1:
        print(f"  ERROR: could not find module '{module_name}' in {filepath}")
        return False

    # Find the start of the module block (search backwards for '{')
    block_start = content.rfind('{', 0, idx)
    if block_start == -1:
        print(f"  ERROR: could not find block start for '{module_name}'")
        return False

    # Find the end of the block (match braces)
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

    # Check if block already has //frameworks/base/api
    if NEEDED_VIS in block:
        print(f"  INFO: '{module_name}' already has '{NEEDED_VIS}'")
        return False

    # Find visibility in the block
    vis_match = re.search(r'visibility:\s*\[([^\]]*)\]', block)
    if vis_match:
        vis_content = vis_match.group(1)
        vis_items = re.findall(r'"([^"]+)"', vis_content)

        if len(vis_items) == 1 and vis_items[0] == '//visibility:private':
            # Change to public
            new_block = block.replace(
                vis_match.group(0),
                'visibility: ["//visibility:public"]'
            )
        elif '//visibility:public' in vis_content:
            print(f"  INFO: '{module_name}' already has public visibility")
            return False
        else:
            # Add to existing visibility list
            new_vis = vis_content.rstrip()
            if new_vis.strip() and not new_vis.rstrip().endswith(','):
                new_vis += ','
            new_vis += '\n        "' + NEEDED_VIS + '",\n    '
            new_block = block[:vis_match.start()] + 'visibility: [' + new_vis + ']' + block[vis_match.end():]
    else:
        # No visibility property, add one after name line
        name_pattern = r'(name:\s*"' + re.escape(module_name) + r'",)'
        new_block = re.sub(
            name_pattern,
            '\\1\n    visibility: ["//visibility:public"],',
            block,
            count=1
        )
        if new_block == block:
            print(f"  ERROR: could not add visibility to '{module_name}'")
            return False

    content = content[:block_start] + new_block + content[block_end:]

    with open(filepath, 'w') as f:
        f.write(content)
    print(f"  OK: fixed '{module_name}' in {filepath}")
    return True

if __name__ == "__main__":
    print("=== Step 1: Parse build log ===")
    errors = parse_log()
    if errors:
        print(f"Found {len(errors)} visibility error(s):")
        for fp, mn in errors:
            print(f"  {mn} -> {fp}")
    else:
        print("No visibility errors found in log")
        sys.exit(0)

    # Deduplicate
    errors = list(set(errors))

    print(f"\n=== Step 2: Fix {len(errors)} module(s) ===")
    fixed = 0
    for filepath, module_name in errors:
        if fix_visibility(filepath, module_name):
            fixed += 1

    print(f"\n=== DONE: fixed {fixed} module(s) ===")
