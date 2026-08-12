#!/usr/bin/env python3
"""Fix all apex modules with min_sdk_version 29 -> 30 to resolve SDK conflicts."""
import os
import re
import subprocess

AOSP_ROOT = '/root/aosp'

def find_all_apex_with_min_sdk_29():
    """Find all .bp files with apex modules that have min_sdk_version: '29'."""
    results = []
    # Search in common apex locations
    search_dirs = [
        'frameworks/av/apex',
        'packages/modules',
        'system/apex',
    ]

    for search_dir in search_dirs:
        full_dir = os.path.join(AOSP_ROOT, search_dir)
        if not os.path.exists(full_dir):
            continue
        for root, dirs, files in os.walk(full_dir):
            for f in files:
                if f.endswith('.bp'):
                    bp_path = os.path.join(root, f)
                    try:
                        with open(bp_path, 'r') as fh:
                            content = fh.read()
                        # Find apex blocks with min_sdk_version: "29"
                        # Simple pattern: look for apex { ... name: "xxx" ... min_sdk_version: "29" ... }
                        pattern = r'(apex\s*\{[^}]*?name:\s*"([^"]+)"[^}]*?min_sdk_version:\s*"29"[^}]*?\})'
                        for match in re.finditer(pattern, content, re.DOTALL):
                            full_block = match.group(1)
                            module_name = match.group(2)
                            results.append((bp_path, module_name, full_block, content))
                    except Exception:
                        pass

    return results

def fix_apex_min_sdk(bp_path, module_name, content):
    """Change min_sdk_version from 29 to 30 for the given apex module."""
    # Find the apex block containing this module
    pattern = rf'(apex\s*\{{[^}}]*?name:\s*"{re.escape(module_name)}"[^}}]*?)(min_sdk_version:\s*")29(")'

    new_content, count = re.subn(pattern, r'\g<1>\g<2>30\g<3>', content, flags=re.DOTALL)

    if count > 0:
        with open(bp_path, 'w') as f:
            f.write(new_content)
        return True
    return False

def main():
    print("=== Finding all apex modules with min_sdk_version: 29 ===")
    apex_modules = find_all_apex_with_min_sdk_29()

    print(f"Found {len(apex_modules)} apex modules with min_sdk_version 29:")
    for bp_path, module_name, _, _ in apex_modules:
        rel_path = os.path.relpath(bp_path, AOSP_ROOT)
        print(f"  - {module_name} in {rel_path}")

    print(f"\n=== Fixing all to min_sdk_version: 30 ===")
    fixed = 0
    for bp_path, module_name, _, content in apex_modules:
        if fix_apex_min_sdk(bp_path, module_name, content):
            rel_path = os.path.relpath(bp_path, AOSP_ROOT)
            print(f"  Fixed: {module_name} in {rel_path}")
            fixed += 1
        else:
            print(f"  FAILED: {module_name} in {bp_path}")

    print(f"\n=== Fixed {fixed}/{len(apex_modules)} apex modules ===")

if __name__ == '__main__':
    main()
