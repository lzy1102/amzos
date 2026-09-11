#!/usr/bin/env python3
"""Check impl_library_visibility content in framework modules."""
import re

FILES = [
    "/root/aosp/packages/modules/Permission/framework/Android.bp",
    "/root/aosp/packages/modules/Media/apex/framework/Android.bp",
    "/root/aosp/packages/modules/Uwb/framework/Android.bp",
    "/root/aosp/packages/modules/Permission/framework-s/Android.bp",
    "/root/aosp/packages/modules/Permission/service/Android.bp",
]

for filepath in FILES:
    print(f"\n=== {filepath} ===")
    try:
        with open(filepath, 'r') as f:
            content = f.read()
    except FileNotFoundError:
        print("  FILE NOT FOUND")
        continue

    # Find all impl_library_visibility blocks
    for m in re.finditer(r'impl_library_visibility:\s*\[([^\]]*)\]', content):
        block = m.group(0)
        # Find which module this belongs to
        start = m.start()
        # Search backwards for name:
        name_match = None
        search_start = max(0, start - 500)
        for nm in re.finditer(r'name:\s*"([^"]+)"', content[search_start:start]):
            name_match = nm
        module_name = name_match.group(1) if name_match else "unknown"

        vis_items = re.findall(r'"([^"]+)"', m.group(1))
        has_api = "//frameworks/base/api" in vis_items
        has_subpackages = any("//frameworks/base/api:__subpackages__" in v for v in vis_items)
        print(f"  Module: {module_name}")
        print(f"  Items: {vis_items}")
        print(f"  Has //frameworks/base/api: {has_api}")
        print(f"  Has :__subpackages__: {has_subpackages}")

    # Also check visibility blocks
    for m in re.finditer(r'visibility:\s*\[([^\]]*)\]', content):
        block = m.group(0)
        start = m.start()
        name_match = None
        search_start = max(0, start - 500)
        for nm in re.finditer(r'name:\s*"([^"]+)"', content[search_start:start]):
            name_match = nm
        module_name = name_match.group(1) if name_match else "unknown"

        vis_items = re.findall(r'"([^"]+)"', m.group(1))
        has_api = "//frameworks/base/api" in vis_items
        print(f"  Module: {module_name} (visibility)")
        print(f"  Items: {vis_items}")
        print(f"  Has //frameworks/base/api: {has_api}")
