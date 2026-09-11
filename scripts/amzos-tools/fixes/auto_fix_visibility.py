#!/usr/bin/env python3
"""
Auto-fix loop: repeatedly run soong bootstrap, fix visibility errors, until success or max retries.
This automates the iterative process of fixing visibility errors.
"""
import subprocess
import sys
import os
import re
import time

AOSP_ROOT = "/root/aosp"
MAX_RETRIES = 15
NEEDED_VIS = "//frameworks/base/api"

def run_soong_bootstrap():
    """Run only the soong bootstrap phase and return (success, output)."""
    cmd = """
    cd {root} &&
    source build/envsetup.sh &&
    lunch aosp_x86_64-ap2a-userdebug &&
    export ALLOW_MISSING_DEPENDENCIES=true &&
    soong_ui --make-mode --skip-soong-tests out/soong/build.aosp_x86_64.ninja 2>&1
    """.format(root=AOSP_ROOT)

    result = subprocess.run(
        ["bash", "-c", cmd],
        capture_output=True,
        text=True,
        timeout=120
    )
    output = result.stdout + result.stderr
    success = result.returncode == 0
    return success, output

def parse_visibility_errors(output):
    """Extract (filepath, module_name) from soong output."""
    results = []
    for line in output.split('\n'):
        m = re.search(r'depends on //(\S+):(\S+) which is not visible', line)
        if m:
            path = m.group(1)
            module = m.group(2)
            filepath = os.path.join(AOSP_ROOT, path, "Android.bp")
            results.append((filepath, module))
    return list(set(results))

def fix_visibility(filepath, module_name):
    """Add //frameworks/base/api to module's visibility."""
    try:
        with open(filepath, 'r') as f:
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

    if NEEDED_VIS in block:
        return False

    vis_match = re.search(r'visibility:\s*\[([^\]]*)\]', block)
    if vis_match:
        vis_content = vis_match.group(1)
        vis_items = re.findall(r'"([^"]+)"', vis_content)

        if len(vis_items) == 1 and vis_items[0] == '//visibility:private':
            new_block = block.replace(
                vis_match.group(0),
                'visibility: ["//visibility:public"]'
            )
        elif '//visibility:public' in vis_content:
            return False
        else:
            new_vis = vis_content.rstrip()
            if new_vis.strip() and not new_vis.rstrip().endswith(','):
                new_vis += ','
            new_vis += '\n        "' + NEEDED_VIS + '",\n    '
            new_block = block[:vis_match.start()] + 'visibility: [' + new_vis + ']' + block[vis_match.end():]
    else:
        name_pattern = r'(name:\s*"' + re.escape(module_name) + r'",)'
        new_block = re.sub(
            name_pattern,
            '\\1\n    visibility: ["//visibility:public"],',
            block,
            count=1
        )
        if new_block == block:
            return False

    content = content[:block_start] + new_block + content[block_end:]
    with open(filepath, 'w') as f:
        f.write(content)
    return True

def check_other_errors(output):
    """Check for non-visibility errors that need manual intervention."""
    lines = output.split('\n')
    for line in lines:
        if 'error:' in line and 'is not visible' not in line and 'visibility' not in line.lower():
            return line.strip()
    return None

if __name__ == "__main__":
    print("=== Auto-fix visibility errors loop ===")

    for attempt in range(1, MAX_RETRIES + 1):
        print(f"\n--- Attempt {attempt}/{MAX_RETRIES} ---")
        print("Running soong bootstrap...")
        success, output = run_soong_bootstrap()

        if success:
            print("\n=== SUCCESS: soong bootstrap passed! ===")
            # Save output for reference
            with open("/root/soong_bootstrap_success.log", 'w') as f:
                f.write(output)
            print("Output saved to /root/soong_bootstrap_success.log")
            sys.exit(0)

        # Check for visibility errors
        vis_errors = parse_visibility_errors(output)
        if vis_errors:
            print(f"Found {len(vis_errors)} visibility error(s):")
            for fp, mn in vis_errors:
                print(f"  {mn} -> {fp}")

            fixed = 0
            for fp, mn in vis_errors:
                if fix_visibility(fp, mn):
                    print(f"  OK: fixed '{mn}'")
                    fixed += 1
                else:
                    print(f"  SKIP: '{mn}' (already fixed or not found)")

            if fixed == 0:
                print("WARNING: no modules were fixed, checking for other errors...")
                other = check_other_errors(output)
                if other:
                    print(f"OTHER ERROR: {other}")
                    with open("/root/soong_bootstrap_fail.log", 'w') as f:
                        f.write(output)
                    sys.exit(1)
            continue

        # No visibility errors, check for other errors
        other = check_other_errors(output)
        if other:
            print(f"\nNON-VISIBILITY ERROR: {other}")
            # Save last 50 lines of output
            with open("/root/soong_bootstrap_fail.log", 'w') as f:
                f.write(output)
            print(f"\nLast 30 lines of output:")
            for line in output.split('\n')[-30:]:
                print(line)
            sys.exit(1)

        # Unknown failure
        print("\nUNKNOWN FAILURE")
        with open("/root/soong_bootstrap_fail.log", 'w') as f:
            f.write(output)
        print(f"\nLast 30 lines of output:")
        for line in output.split('\n')[-30:]:
            print(line)
        sys.exit(1)

    print(f"\n=== MAX RETRIES ({MAX_RETRIES}) reached ===")
    sys.exit(1)
