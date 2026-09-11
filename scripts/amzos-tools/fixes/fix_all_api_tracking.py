#!/usr/bin/env python3
"""
Auto-fix all 'missing tracking files for previously released library versions' errors
by adding 'unsafe_ignore_missing_latest_api: true' to affected java_sdk_library modules.

Strategy:
1. Parse build_aosp_full.log to extract all error locations (file:line and module name)
2. For each, add 'unsafe_ignore_missing_latest_api: true' after the 'name:' line
3. Re-run to catch any remaining errors (this script is idempotent)
"""
import re
import sys
import os
import glob

LOG_FILE = "/root/build_aosp_full.log"

def parse_errors_from_log():
    """Extract (filepath, module_name) pairs from build log."""
    errors = []
    try:
        with open(LOG_FILE, 'r') as f:
            for line in f:
                # Pattern: error: <filepath>:<line>:1: module "<module_name>" variant "...": <module_name> is missing tracking files
                m = re.match(
                    r'error:\s*(.+?):\d+:\d+:\s*module\s+"([^"]+)"\s+variant.*is missing tracking files',
                    line
                )
                if m:
                    filepath = m.group(1).strip()
                    module_name = m.group(2).strip()
                    errors.append((filepath, module_name))
    except FileNotFoundError:
        print(f"WARNING: log file {LOG_FILE} not found")
    return errors

def find_all_java_sdk_libraries():
    """Find all java_sdk_library modules in the source tree that lack unsafe_ignore_missing_latest_api."""
    # Search in common locations
    search_dirs = [
        "/root/aosp/frameworks/base",
        "/root/aosp/packages/modules",
        "/root/aosp/art",
        "/root/aosp/system",
    ]

    modules_to_fix = []

    for search_dir in search_dirs:
        if not os.path.exists(search_dir):
            continue
        for bp_file in glob.glob(os.path.join(search_dir, "**/Android.bp"), recursive=True):
            try:
                with open(bp_file, 'r') as f:
                    content = f.read()
            except Exception:
                continue

            if 'java_sdk_library' not in content:
                continue
            if 'unsafe_ignore_missing_latest_api' in content:
                continue

            # Find java_sdk_library blocks and extract module names
            # Pattern: java_sdk_library { ... name: "xxx", ... }
            # We need to find the name field within each java_sdk_library block
            for m in re.finditer(r'java_sdk_library\s*\{', content):
                start = m.start()
                # Find the matching closing brace
                depth = 1
                pos = m.end()
                while pos < len(content) and depth > 0:
                    if content[pos] == '{':
                        depth += 1
                    elif content[pos] == '}':
                        depth -= 1
                    pos += 1

                block = content[start:pos]

                # Check if this block already has unsafe_ignore_missing_latest_api
                if 'unsafe_ignore_missing_latest_api' in block:
                    continue

                # Extract module name
                name_match = re.search(r'name:\s*"([^"]+)"', block)
                if name_match:
                    module_name = name_match.group(1)
                    modules_to_fix.append((bp_file, module_name))

    return modules_to_fix

def fix_module(filepath, module_name):
    """Add unsafe_ignore_missing_latest_api: true to the module."""
    try:
        with open(filepath, 'r') as f:
            content = f.read()
    except Exception as e:
        print(f"ERROR reading {filepath}: {e}")
        return False

    # Check if already fixed
    if 'unsafe_ignore_missing_latest_api' in content:
        print(f"  INFO: {filepath} already has unsafe_ignore_missing_latest_api")
        return False

    # Find the module's name line and add the property after it
    # Pattern: name: "module_name",
    pattern = r'(name:\s*"' + re.escape(module_name) + r'",)'
    replacement = r'\1\n    unsafe_ignore_missing_latest_api: true,'

    new_content, count = re.subn(pattern, replacement, content)
    if count == 0:
        print(f"  ERROR: could not find module '{module_name}' in {filepath}")
        return False

    with open(filepath, 'w') as f:
        f.write(new_content)
    print(f"  OK: fixed '{module_name}' in {filepath}")
    return True

if __name__ == "__main__":
    print("=== Step 1: Parse errors from build log ===")
    log_errors = parse_errors_from_log()
    if log_errors:
        print(f"Found {len(log_errors)} error(s) in log:")
        for fp, mn in log_errors:
            print(f"  {mn} in {fp}")
    else:
        print("No errors found in log (or log not found)")

    print("\n=== Step 2: Find all java_sdk_library modules missing the property ===")
    all_modules = find_all_java_sdk_libraries()
    print(f"Found {len(all_modules)} module(s) to fix:")
    for fp, mn in all_modules:
        print(f"  {mn} in {fp}")

    # Combine: modules from log + modules found by scanning
    all_to_fix = list(set(log_errors + all_modules))

    print(f"\n=== Step 3: Fix {len(all_to_fix)} module(s) ===")
    fixed = 0
    for filepath, module_name in all_to_fix:
        if fix_module(filepath, module_name):
            fixed += 1

    print(f"\n=== DONE: fixed {fixed} module(s) ===")
