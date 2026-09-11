#!/usr/bin/env python3
"""
Auto-fix loop v3: handles arbitrary visibility paths from error messages.
Parses 'You may need to add "//path" to its visibility' to determine the needed path.
"""
import subprocess
import sys
import os
import re

AOSP_ROOT = "/root/aosp"
MAX_RETRIES = 20

def run_build():
    """Run m -j12 and return (success, output)."""
    cmd = """
    cd {root} &&
    source build/envsetup.sh &&
    lunch aosp_x86_64-ap2a-userdebug &&
    export ALLOW_MISSING_DEPENDENCIES=true &&
    m -j12 2>&1
    """.format(root=AOSP_ROOT)

    try:
        result = subprocess.run(
            ["bash", "-c", cmd],
            capture_output=True,
            text=True,
            timeout=300
        )
        output = result.stdout + result.stderr
        success = result.returncode == 0
        return success, output
    except subprocess.TimeoutExpired:
        return False, "TIMEOUT after 300 seconds"

def parse_visibility_errors(output):
    """Extract (dep_path, dep_module, needed_visibility) from build output."""
    results = []
    lines = output.split('\n')
    for i, line in enumerate(lines):
        # Pattern: depends on //path:module which is not visible to this module
        m = re.search(r'depends on //(\S+):(\S+) which is not visible', line)
        if m:
            dep_path = m.group(1)
            dep_module = m.group(2)
            # Look at the next line for "You may need to add"
            needed_vis = None
            if i + 1 < len(lines):
                vis_match = re.search(r'You may need to add "([^"]+)" to its visibility', lines[i + 1])
                if vis_match:
                    needed_vis = vis_match.group(1)
            if needed_vis:
                filepath = os.path.join(AOSP_ROOT, dep_path, "Android.bp")
                results.append((filepath, dep_module, needed_vis))
    return list(set(results))

def fix_visibility(filepath, module_name, needed_vis):
    """Add needed_vis to module's visibility or impl_library_visibility."""
    try:
        with open(filepath, 'r') as f:
            content = f.read()
    except FileNotFoundError:
        return False

    # Find the module block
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
        return False  # Already has it

    # Try visibility first, then impl_library_visibility
    for vis_prop in ['visibility', 'impl_library_visibility']:
        vis_match = re.search(vis_prop + r':\s*\[([^\]]*)\]', block)
        if vis_match:
            vis_content = vis_match.group(1)
            vis_items = re.findall(r'"([^"]+)"', vis_content)

            if len(vis_items) == 1 and vis_items[0] == '//visibility:private':
                # Change to public
                new_block = block.replace(
                    vis_match.group(0),
                    vis_prop + ': ["//visibility:public"]'
                )
            elif '//visibility:public' in vis_content:
                return False  # Already public
            else:
                # Add to existing list
                new_vis = vis_content.rstrip()
                if new_vis.strip() and not new_vis.rstrip().endswith(','):
                    new_vis += ','
                new_vis += '\n        "' + needed_vis + '",\n    '
                new_block = block[:vis_match.start()] + vis_prop + ': [' + new_vis + ']' + block[vis_match.end():]

            content = content[:block_start] + new_block + content[block_end:]
            with open(filepath, 'w') as f:
                f.write(content)
            return True

    # No visibility property at all, add one
    name_pattern = r'(name:\s*"' + re.escape(module_name) + r'",)'
    new_block = re.sub(
        name_pattern,
        '\\1\n    visibility: ["//visibility:public"],',
        block,
        count=1
    )
    if new_block != block:
        content = content[:block_start] + new_block + content[block_end:]
        with open(filepath, 'w') as f:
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
    print("=== Auto-fix visibility errors loop v3 ===", flush=True)

    for attempt in range(1, MAX_RETRIES + 1):
        print(f"\n--- Attempt {attempt}/{MAX_RETRIES} ---", flush=True)
        print("Running build...", flush=True)
        success, output = run_build()

        if success:
            print("\n=== SUCCESS: build passed! ===", flush=True)
            with open("/root/build_success.log", 'w') as f:
                f.write(output)
            sys.exit(0)

        vis_errors = parse_visibility_errors(output)
        if vis_errors:
            print(f"Found {len(vis_errors)} visibility error(s):", flush=True)
            for fp, mn, nv in vis_errors:
                print(f"  {mn} -> {fp} (need: {nv})", flush=True)

            fixed = 0
            for fp, mn, nv in vis_errors:
                if fix_visibility(fp, mn, nv):
                    print(f"  OK: fixed '{mn}' with '{nv}'", flush=True)
                    fixed += 1
                else:
                    print(f"  SKIP: '{mn}'", flush=True)

            if fixed == 0:
                print("WARNING: no modules were fixed", flush=True)
                with open("/root/build_fail.log", 'w') as f:
                    f.write(output)
                other = check_other_errors(output)
                if other:
                    print(f"OTHER ERROR: {other}", flush=True)
                    sys.exit(1)
            continue

        with open("/root/build_fail.log", 'w') as f:
            f.write(output)

        other = check_other_errors(output)
        if other:
            print(f"\nNON-VISIBILITY ERROR: {other}", flush=True)
        else:
            print("\nBuild failed for unknown reason", flush=True)

        print(f"\nLast 30 lines of output:", flush=True)
        for line in output.split('\n')[-30:]:
            print(line, flush=True)
        sys.exit(1)

    print(f"\n=== MAX RETRIES ({MAX_RETRIES}) reached ===", flush=True)
    sys.exit(1)
