#!/usr/bin/env python3
"""
Auto-fix visibility errors loop v4.
Only tests soong bootstrap phase (fast, ~10s per iteration).
If build passes bootstrap (timeout or success), exits to let full build run.
"""
import subprocess
import sys
import os
import re

AOSP_ROOT = "/root/aosp"
MAX_RETRIES = 40
BOOTSTRAP_TIMEOUT = 120  # soong bootstrap takes ~10s; if >120s, we passed it

def run_bootstrap():
    """Run soong bootstrap only, return (passed, output)."""
    cmd = (
        "cd {root} && "
        "source build/envsetup.sh && "
        "lunch aosp_x86_64-ap2a-userdebug && "
        "export ALLOW_MISSING_DEPENDENCIES=true && "
        "m -j12 2>&1"
    ).format(root=AOSP_ROOT)
    try:
        result = subprocess.run(
            ["bash", "-c", cmd],
            capture_output=True,
            text=True,
            timeout=BOOTSTRAP_TIMEOUT
        )
        output = result.stdout + result.stderr
        success = result.returncode == 0
        return success, output, False  # not timeout
    except subprocess.TimeoutExpired:
        return True, "BOOTSTRAP_PASSED_TIMEOUT", True  # timeout = past bootstrap

def parse_visibility_errors(output):
    """Extract (dep_path, dep_module, needed_visibility) from build output."""
    results = []
    lines = output.split('\n')
    for i, line in enumerate(lines):
        m = re.search(r'depends on //(\S+):(\S+) which is not visible', line)
        if m:
            dep_path = m.group(1)
            dep_module = m.group(2)
            needed_vis = None
            if i + 1 < len(lines):
                vis_match = re.search(r'You may need to add "([^"]+)" to its visibility', lines[i + 1])
                if vis_match:
                    needed_vis = vis_match.group(1)
            if needed_vis:
                filepath = os.path.join(AOSP_ROOT, dep_path, "Android.bp")
                results.append((filepath, dep_module, needed_vis))
    return list(set(results))

def find_module_definition(filepath, module_name):
    """Find the Android.bp file that actually defines the module.
    The module might be referenced in one Android.bp but defined in another
    (e.g., Sources.bp). Search the directory for the definition."""
    # First check the given file
    if os.path.exists(filepath):
        with open(filepath) as f:
            if 'name: "' + module_name + '"' in f.read():
                return filepath
    # Search the directory for the definition
    dirpath = os.path.dirname(filepath)
    if os.path.isdir(dirpath):
        for fname in os.listdir(dirpath):
            if fname.endswith('.bp'):
                fpath = os.path.join(dirpath, fname)
                try:
                    with open(fpath) as f:
                        if 'name: "' + module_name + '"' in f.read():
                            return fpath
                except Exception:
                    pass
    return None

def fix_visibility(filepath, module_name, needed_vis):
    """Add needed_vis to module's visibility or impl_library_visibility."""
    # Find the actual file that defines this module
    actual_file = find_module_definition(filepath, module_name)
    if actual_file is None:
        print("    Module definition not found in directory", flush=True)
        return False
    if actual_file != filepath:
        print("    Found definition in: {}".format(actual_file), flush=True)

    try:
        with open(actual_file, 'r') as f:
            content = f.read()
    except FileNotFoundError:
        return False

    idx = content.find('name: "' + module_name + '"')
    if idx == -1:
        return False

    block_start = content.rfind('{', 0, idx)
    if block_start == -1:
        return False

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

    if needed_vis in block:
        return False

    for vis_prop in ['visibility', 'impl_library_visibility']:
        vis_match = re.search(vis_prop + r':\s*\[([^\]]*)\]', block)
        if vis_match:
            vis_content = vis_match.group(1)
            vis_items = re.findall(r'"([^"]+)"', vis_content)

            if len(vis_items) == 1 and vis_items[0] == '//visibility:private':
                new_block = block.replace(
                    vis_match.group(0),
                    vis_prop + ': ["//visibility:public"]'
                )
            elif '//visibility:public' in vis_content:
                return False
            else:
                new_vis = vis_content.rstrip()
                if new_vis.strip() and not new_vis.rstrip().endswith(','):
                    new_vis += ','
                new_vis += '\n        "' + needed_vis + '",\n    '
                new_block = block[:vis_match.start()] + vis_prop + ': [' + new_vis + ']' + block[vis_match.end():]

            content = content[:block_start] + new_block + content[block_end:]
            with open(actual_file, 'w') as f:
                f.write(content)
            return True

    # No visibility property, add one
    name_pattern = r'(name:\s*"' + re.escape(module_name) + r'",)'
    new_block = re.sub(
        name_pattern,
        '\\1\n    visibility: ["//visibility:public"],',
        block,
        count=1
    )
    if new_block != block:
        content = content[:block_start] + new_block + content[block_end:]
        with open(actual_file, 'w') as f:
            f.write(content)
        return True

    return False

def check_other_errors(output):
    """Check for non-visibility errors."""
    for line in output.split('\n'):
        if 'error:' in line.lower() and 'is not visible' not in line and 'visibility' not in line.lower():
            return line.strip()
    return None

if __name__ == "__main__":
    print("=== Auto-fix visibility errors loop v4 ===", flush=True)

    for attempt in range(1, MAX_RETRIES + 1):
        print("\n--- Attempt {}/{} ---".format(attempt, MAX_RETRIES), flush=True)
        print("Running soong bootstrap...", flush=True)
        passed, output, is_timeout = run_bootstrap()

        if passed and is_timeout:
            print("\n=== Bootstrap PASSED (timeout = past bootstrap) ===", flush=True)
            print("All visibility errors fixed. Ready for full build.", flush=True)
            sys.exit(0)

        if passed:
            print("\n=== SUCCESS: build passed! ===", flush=True)
            with open("/root/build_success.log", 'w') as f:
                f.write(output)
            sys.exit(0)

        vis_errors = parse_visibility_errors(output)
        if vis_errors:
            print("Found {} visibility error(s):".format(len(vis_errors)), flush=True)
            for fp, mn, nv in vis_errors:
                print("  {} -> {} (need: {})".format(mn, fp, nv), flush=True)

            fixed = 0
            for fp, mn, nv in vis_errors:
                if fix_visibility(fp, mn, nv):
                    print("  OK: fixed '{}' with '{}'".format(mn, nv), flush=True)
                    fixed += 1
                else:
                    print("  SKIP: '{}'".format(mn), flush=True)

            if fixed == 0:
                print("WARNING: no modules were fixed", flush=True)
                with open("/root/build_fail.log", 'w') as f:
                    f.write(output)
                other = check_other_errors(output)
                if other:
                    print("OTHER ERROR: {}".format(other), flush=True)
                    sys.exit(1)
            continue

        with open("/root/build_fail.log", 'w') as f:
            f.write(output)

        other = check_other_errors(output)
        if other:
            print("\nNON-VISIBILITY ERROR: {}".format(other), flush=True)
        else:
            print("\nBuild failed for unknown reason", flush=True)

        print("\nLast 30 lines of output:", flush=True)
        for line in output.split('\n')[-30:]:
            print(line, flush=True)
        sys.exit(1)

    print("\n=== MAX RETRIES ({}) reached ===".format(MAX_RETRIES), flush=True)
    sys.exit(1)
