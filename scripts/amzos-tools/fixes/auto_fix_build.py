#!/usr/bin/env python3
"""
Auto-fix script v2 for AOSP build errors:
- "does not provide a dex jar" → disable the bootclasspath_fragment/systemserverclasspath_fragment
- "is not a member of the sdk" → disable the sdk module
- "compiles against X API, but dependency ... is compiling against private API" → set sdk_version: "core_platform" on source module
"""
import subprocess
import re
import sys
import os
import time

AOSP_ROOT = '/root/aosp'
BUILD_LOG = '/root/build_auto.log'
MAX_ITERATIONS = 50

# Track modules we've already attempted to fix for panic errors to avoid
# infinite loops when a disabled module still panics (e.g. referenced by others)
_handled_panic_modules = set()

def find_bp_file_for_module(module_name):
    """Find the .bp file containing a module definition. Uses git grep for speed,
    falls back to ripgrep/grep. Returns the file path or None."""
    # Try git grep first (fastest on AOSP repo)
    try:
        result = subprocess.run(
            ['git', '-C', AOSP_ROOT, 'grep', '-l', f'name: "{module_name}"', '--', '*.bp'],
            capture_output=True,
            text=True,
            timeout=30
        )
        files = [f for f in result.stdout.strip().split('\n') if f]
        if files:
            # git grep returns paths relative to repo root
            for f in files:
                full_path = os.path.join(AOSP_ROOT, f) if not os.path.isabs(f) else f
                if os.path.exists(full_path):
                    return full_path
    except (subprocess.TimeoutExpired, Exception):
        pass

    # Fallback to grep with longer timeout
    try:
        result = subprocess.run(
            ['grep', '-rl', f'name: "{module_name}"', '--include=*.bp', AOSP_ROOT],
            capture_output=True,
            text=True,
            timeout=120
        )
        files = [f for f in result.stdout.strip().split('\n') if f]
        if files:
            return files[0]
    except (subprocess.TimeoutExpired, Exception):
        pass

    return None

def run_build():
    """Run the AOSP build and return (success, output)."""
    print(f"\n{'='*60}", flush=True)
    print(f"Starting build attempt...", flush=True)
    print(f"{'='*60}", flush=True)

    cmd = f'cd {AOSP_ROOT} && source build/envsetup.sh && lunch aosp_x86_64-ap2a-userdebug && ALLOW_MISSING_DEPENDENCIES=true DISABLE_DEXPREOPT_CHECK=true m -j12 2>&1'
    result = subprocess.run(
        ['bash', '-c', cmd],
        capture_output=True,
        text=True,
        timeout=14400
    )

    output = result.stdout + result.stderr
    with open(BUILD_LOG, 'w') as f:
        f.write(output)

    return result.returncode == 0, output

def find_module_block(content, module_name):
    """Find a module block in Android.bp content. Returns (start, end, block_text).
    Handles comments and other content between the opening brace and name: property."""
    # Search for the name property first
    name_pattern = rf'name: "{re.escape(module_name)}",'
    name_match = re.search(name_pattern, content)
    if not name_match:
        return None, None, None

    # Search backwards from the name property to find the opening brace and module type
    before_name = content[:name_match.start()]
    # Find the last opening brace before the name property
    brace_pos = before_name.rfind('{')
    if brace_pos == -1:
        return None, None, None

    # Find the module type keyword before the opening brace
    module_type_match = re.search(r'(\w+)\s*\{$', content[:brace_pos+1])
    if not module_type_match:
        return None, None, None

    block_start = module_type_match.start()
    brace_count = 0
    block_end = -1
    for i in range(brace_pos, len(content)):
        if content[i] == '{':
            brace_count += 1
        elif content[i] == '}':
            brace_count -= 1
            if brace_count == 0:
                block_end = i + 1
                break

    if block_end == -1:
        return None, None, None

    return block_start, block_end, content[block_start:block_end]

def disable_module(bp_file, module_name):
    """Add enabled: false to a module definition in an Android.bp file."""
    with open(bp_file, 'r') as f:
        content = f.read()

    original = content
    start, end, block = find_module_block(content, module_name)
    if block is None:
        print(f"  Could not find module {module_name} in {bp_file}", flush=True)
        return False

    if 'enabled: false' in block:
        print(f"  {module_name} already disabled", flush=True)
        return False

    # Find the name line within the block and insert enabled: false after it
    name_pattern = rf'(name: "{re.escape(module_name)}",)'
    name_match = re.search(name_pattern, content[start:end])
    if name_match:
        # Calculate absolute position in full content
        abs_pos = start + name_match.end()
        # Skip optional comma and whitespace to end of line
        rest = content[abs_pos:]
        line_end_match = re.match(r',?\s*\n', rest)
        if line_end_match:
            insert_pos = abs_pos + line_end_match.end()
            content = content[:insert_pos] + '    enabled: false,\n' + content[insert_pos:]

    if content != original:
        with open(bp_file, 'w') as f:
            f.write(content)
        print(f"  Disabled {module_name} in {bp_file}", flush=True)
        return True
    return False

def set_sdk_version_core_platform(bp_file, module_name):
    """Fix API mismatch by adjusting the module's API level.
    For java_sdk_library: use platform_apis: true (keeps stub generation working)
    For java_library: use sdk_version: "core_platform" (replaces existing if present)"""
    with open(bp_file, 'r') as f:
        content = f.read()

    original = content
    start, end, block = find_module_block(content, module_name)
    if block is None:
        print(f"  Could not find module {module_name} in {bp_file}", flush=True)
        return False

    # Check the module type
    module_type_match = re.match(r'(\w+)\s*\{', block)
    module_type = module_type_match.group(1) if module_type_match else ''

    if module_type == 'java_sdk_library':
        # For java_sdk_library, use platform_apis: true to avoid breaking stub generation
        if 'platform_apis: true' in block:
            print(f"  {module_name} already has platform_apis: true", flush=True)
            return False

        # Add platform_apis: true after the name line
        name_pattern = rf'(name: "{re.escape(module_name)}",)'
        new_block = re.sub(name_pattern, r'\1\n    platform_apis: true,', block, count=1)
        content = content[:start] + new_block + content[end:]
        print(f"  Added platform_apis: true to {module_name} in {bp_file}", flush=True)
    else:
        # For java_library and others, set sdk_version: "core_platform"
        if 'sdk_version: "core_platform"' in block:
            print(f"  {module_name} already has sdk_version: core_platform", flush=True)
            return False

        # Check if sdk_version is already defined in the block (with a different value)
        sdk_version_pattern = r'(\s*)sdk_version:\s*"[^"]*",'
        sdk_match = re.search(sdk_version_pattern, block)
        if sdk_match:
            old_sdk = sdk_match.group(0)
            indent = sdk_match.group(1)
            new_sdk = f'{indent}sdk_version: "core_platform",'
            new_block = block.replace(old_sdk, new_sdk)
            content = content[:start] + new_block + content[end:]
            print(f"  Replaced existing sdk_version with core_platform on {module_name} in {bp_file}", flush=True)
        else:
            # No existing sdk_version, add one after the name line within the block
            name_pattern = rf'(name: "{re.escape(module_name)}",)'
            name_match = re.search(name_pattern, content[start:end])
            if name_match:
                abs_pos = start + name_match.end()
                rest = content[abs_pos:]
                line_end_match = re.match(r',?\s*\n', rest)
                if line_end_match:
                    insert_pos = abs_pos + line_end_match.end()
                    content = content[:insert_pos] + '    sdk_version: "core_platform",\n' + content[insert_pos:]
            print(f"  Added sdk_version: core_platform on {module_name} in {bp_file}", flush=True)

    if content != original:
        with open(bp_file, 'w') as f:
            f.write(content)
        return True
    return False

def add_min_sdk_version(bp_file, module_name):
    """Add min_sdk_version: "29" to an APEX module."""
    with open(bp_file, 'r') as f:
        content = f.read()

    original = content
    start, end, block = find_module_block(content, module_name)
    if block is None:
        print(f"  Could not find module {module_name} in {bp_file}", flush=True)
        return False

    if 'min_sdk_version' in block:
        print(f"  {module_name} already has min_sdk_version", flush=True)
        return False

    # Add min_sdk_version after the name line
    name_pattern = rf'(name: "{re.escape(module_name)}",)'
    match = re.search(name_pattern, block)
    if match:
        new_block = re.sub(name_pattern, r'\1\n    min_sdk_version: "29",', block, count=1)
        content = content[:start] + new_block + content[end:]
        print(f"  Added min_sdk_version: 29 to {module_name} in {bp_file}", flush=True)

    if content != original:
        with open(bp_file, 'w') as f:
            f.write(content)
        return True
    return False

def set_min_sdk_version(bp_file, module_name, min_sdk_value):
    """Set or replace min_sdk_version on a module."""
    with open(bp_file, 'r') as f:
        content = f.read()

    original = content
    start, end, block = find_module_block(content, module_name)
    if block is None:
        print(f"  Could not find module {module_name} in {bp_file}", flush=True)
        return False

    # Check if min_sdk_version is already set to the target value
    if f'min_sdk_version: "{min_sdk_value}"' in block:
        print(f"  {module_name} already has min_sdk_version: {min_sdk_value}", flush=True)
        return False

    # Check if min_sdk_version exists with a different value (handles numeric and codename values)
    sdk_pattern = r'(\s*)min_sdk_version:\s*"[^"]*",'
    sdk_match = re.search(sdk_pattern, block)
    if sdk_match:
        old_val = sdk_match.group(0)
        indent = sdk_match.group(1)
        new_val = f'{indent}min_sdk_version: "{min_sdk_value}",'
        new_block = block.replace(old_val, new_val)
        content = content[:start] + new_block + content[end:]
        print(f"  Changed min_sdk_version to {min_sdk_value} on {module_name} in {bp_file}", flush=True)
    else:
        # Add min_sdk_version after the name line
        name_pattern = rf'(name: "{re.escape(module_name)}",)'
        new_block = re.sub(name_pattern, rf'\1\n    min_sdk_version: "{min_sdk_value}",', block, count=1)
        content = content[:start] + new_block + content[end:]
        print(f"  Added min_sdk_version: {min_sdk_value} to {module_name} in {bp_file}", flush=True)

    if content != original:
        with open(bp_file, 'w') as f:
            f.write(content)
        return True
    return False

def add_apex_available(bp_file, module_name, apex_name):
    """Add an APEX name to a module's apex_available list."""
    with open(bp_file, 'r') as f:
        content = f.read()

    original = content
    start, end, block = find_module_block(content, module_name)
    if block is None:
        print(f"  Could not find module {module_name} in {bp_file}", flush=True)
        return False

    # Check if apex_available already contains this APEX
    if f'"{apex_name}"' in block and 'apex_available' in block:
        print(f"  {module_name} already has {apex_name} in apex_available", flush=True)
        return False

    # Check if apex_available exists in the block
    apex_pattern = r'apex_available:\s*\['
    apex_match = re.search(apex_pattern, block)
    if apex_match:
        # Add to existing apex_available list
        # Find the closing bracket
        list_start = apex_match.end()
        bracket_count = 1
        list_end = -1
        for i in range(list_start, len(block)):
            if block[i] == '[':
                bracket_count += 1
            elif block[i] == ']':
                bracket_count -= 1
                if bracket_count == 0:
                    list_end = i
                    break
        if list_end != -1:
            # Insert before the closing bracket
            before = block[:list_end]
            after = block[list_end:]
            # Check if list is empty or has items
            list_content = block[list_start:list_end].strip()
            if list_content:
                # Add comma before new entry
                new_block = before + f'        "{apex_name}",\n    ' + after
            else:
                new_block = before + f'        "{apex_name}",\n    ' + after
            content = content[:start] + new_block + content[end:]
            print(f"  Added {apex_name} to apex_available on {module_name} in {bp_file}", flush=True)
    else:
        # Add apex_available after the name line
        name_pattern = rf'(name: "{re.escape(module_name)}",)'
        new_block = re.sub(name_pattern, rf'\1\n    apex_available: [\n        "//apex_available:platform",\n        "{apex_name}",\n    ],', block, count=1)
        content = content[:start] + new_block + content[end:]
        print(f"  Added apex_available with {apex_name} to {module_name} in {bp_file}", flush=True)

    if content != original:
        with open(bp_file, 'w') as f:
            f.write(content)
        return True
    return False

def set_installable_false(bp_file, module_name):
    """Set installable: false on a module (or add it if missing)."""
    with open(bp_file, 'r') as f:
        content = f.read()

    original = content
    start, end, block = find_module_block(content, module_name)
    if block is None:
        print(f"  Could not find module {module_name} in {bp_file}", flush=True)
        return False

    # Check if installable: false is already set
    if 'installable: false' in block:
        print(f"  {module_name} already has installable: false", flush=True)
        return False

    # Check if installable is set with a different value
    installable_pattern = r'(\s*)installable:\s*(true|false),'
    installable_match = re.search(installable_pattern, block)
    if installable_match:
        old_val = installable_match.group(0)
        indent = installable_match.group(1)
        new_val = f'{indent}installable: false,'
        new_block = block.replace(old_val, new_val)
        content = content[:start] + new_block + content[end:]
        print(f"  Changed installable to false on {module_name} in {bp_file}", flush=True)
    else:
        # Add installable: false after the name line
        name_pattern = rf'(name: "{re.escape(module_name)}",)'
        new_block = re.sub(name_pattern, r'\1\n    installable: false,', block, count=1)
        content = content[:start] + new_block + content[end:]
        print(f"  Added installable: false to {module_name} in {bp_file}", flush=True)

    if content != original:
        with open(bp_file, 'w') as f:
            f.write(content)
        return True
    return False

def parse_and_fix_errors(output):
    """Parse build errors and apply fixes. Returns (num_fixes_applied, fixes)."""
    fixes = []

    # Pattern 1: "does not provide a dex jar"
    dex_jar_errors = re.findall(
        r'error: ([^:]+):\d+:\d+: module "([^"]+)" variant "[^"]*": dependency [^\s]+ does not provide a dex jar',
        output
    )

    for bp_file, module_name in dex_jar_errors:
        bp_file = bp_file.strip()
        if not bp_file.startswith('/'):
            bp_file = os.path.join(AOSP_ROOT, bp_file)

        print(f"Fixing dex jar error: disable {module_name} in {bp_file}", flush=True)
        if disable_module(bp_file, module_name):
            fixes.append(f"Disabled {module_name} (dex jar error)")

    # Pattern 2: "Required member reference ... is not a member of the sdk"
    sdk_errors = re.findall(
        r'error: ([^:]+):\d+:\d+: module "([^"]+)" variant "[^"]*": Required member reference [^\s]+ is not a member of the sdk',
        output
    )

    # Pattern 2b: "cmd: label ... has no files"
    no_files_errors = re.findall(
        r'error: ([^:]+):\d+:\d+: module "([^"]+)" variant "[^"]*": cmd: label [^\s]+ has no files',
        output
    )

    for bp_file, module_name in sdk_errors:
        bp_file = bp_file.strip()
        if not bp_file.startswith('/'):
            bp_file = os.path.join(AOSP_ROOT, bp_file)

        print(f"Fixing sdk member error: disable {module_name} in {bp_file}", flush=True)
        if disable_module(bp_file, module_name):
            fixes.append(f"Disabled {module_name} (sdk member error)")

    for bp_file, module_name in no_files_errors:
        bp_file = bp_file.strip()
        if not bp_file.startswith('/'):
            bp_file = os.path.join(AOSP_ROOT, bp_file)

        print(f"Fixing no files error: disable {module_name} in {bp_file}", flush=True)
        if disable_module(bp_file, module_name):
            fixes.append(f"Disabled {module_name} (no files error)")

    # Pattern 2c: Go panic for a specific module
    panic_errors = re.findall(
        r'internal error: panic in \w+ for module "([^"]+)" variant',
        output
    )

    for module_name in panic_errors:
        # Skip modules we've already attempted to fix for panic errors
        # to avoid infinite loops when a disabled module still panics
        # (typically because another module references it)
        if module_name in _handled_panic_modules:
            print(f"  Skipping {module_name}: already attempted panic fix (likely still referenced by another module)", flush=True)
            continue

        # Find the .bp file containing this module
        bp_file = find_bp_file_for_module(module_name)
        handled = False
        if bp_file:
            print(f"Fixing panic error: disable {module_name} in {bp_file}", flush=True)
            if disable_module(bp_file, module_name):
                fixes.append(f"Disabled {module_name} (panic error)")
                handled = True
        # Mark this module as handled regardless of success, so we don't
        # retry it in future iterations (avoids infinite loop)
        _handled_panic_modules.add(module_name)
        if not handled:
            print(f"  WARNING: Could not disable {module_name} (already disabled or not found). Will not retry.", flush=True)

    # Pattern 2d: "internal error: failed to get output file from module"
    # These are non-panic internal errors that also require disabling the module
    internal_errors = re.findall(
        r'internal error: failed to get output file from module "([^"]+)"',
        output
    )

    for module_name in internal_errors:
        if module_name in _handled_panic_modules:
            print(f"  Skipping {module_name}: already attempted fix", flush=True)
            continue

        bp_file = find_bp_file_for_module(module_name)
        handled = False
        if bp_file:
            print(f"Fixing internal error: disable {module_name} in {bp_file}", flush=True)
            if disable_module(bp_file, module_name):
                fixes.append(f"Disabled {module_name} (internal error)")
                handled = True
        _handled_panic_modules.add(module_name)
        if not handled:
            print(f"  WARNING: Could not disable {module_name} (internal error). Will not retry.", flush=True)

    # Pattern 3: "compiles against X API, but dependency ... is compiling against private API"
    # X can be "module", "system server", "system", etc.
    # Also handles "(created by module ...)" variant format
    api_errors = re.findall(
        r'error: ([^:]+):\d+:\d+: module "([^"]+)" variant "[^"]*"(?:\s*\(created by module "[^"]+" variant "[^"]*"\))?: compiles against \w[\w ]* API, but dependency "([^"]+)" is compiling against private API',
        output
    )

    for bp_file, source_module, dep_module in api_errors:
        bp_file = bp_file.strip()
        if not bp_file.startswith('/'):
            bp_file = os.path.join(AOSP_ROOT, bp_file)

        # If module name has .impl suffix, search for the parent module name
        search_module = source_module
        if '.impl' in source_module:
            search_module = source_module.replace('.impl', '')

        print(f"Fixing API mismatch: set sdk_version: core_platform on {search_module} in {bp_file}", flush=True)
        if set_sdk_version_core_platform(bp_file, search_module):
            fixes.append(f"Set sdk_version: core_platform on {search_module}")

    # Pattern 4: "updatable APEXes should set min_sdk_version"
    apex_min_sdk_errors = re.findall(
        r'error: ([^:]+):\d+:\d+: module "([^"]+)" variant "[^"]*": updatable: updatable APEXes should set min_sdk_version as well',
        output
    )

    for bp_file, module_name in apex_min_sdk_errors:
        bp_file = bp_file.strip()
        if not bp_file.startswith('/'):
            bp_file = os.path.join(AOSP_ROOT, bp_file)

        print(f"Fixing APEX min_sdk_version: add to {module_name} in {bp_file}", flush=True)
        if add_min_sdk_version(bp_file, module_name):
            fixes.append(f"Added min_sdk_version to {module_name}")

    # Pattern 4b: "should support min_sdk_version(N) for ... newer SDK(M)" or
    #             "should support min_sdk_version(N) for ... neither min_sdk_version nor sdk_version specificed"
    # Handles optional "(created by module ...)" in the error message
    sdk_conflict_errors = re.findall(
        r'error: ([^:]+):\d+:\d+: module "([^"]+)" variant "[^"]*"(?:\s*\(created by module "([^"]+)"(?:\s*\(created by module "([^"]+)"\))?\))?: should support min_sdk_version\((\d+)\) for "[^"]+": (?:newer SDK\(\d+\)|neither min_sdk_version nor sdk_version specificed)',
        output
    )

    for bp_file, module_name, created_by, created_by_root, min_sdk in sdk_conflict_errors:
        bp_file = bp_file.strip()
        if not bp_file.startswith('/'):
            bp_file = os.path.join(AOSP_ROOT, bp_file)

        # Try the module name first; if not found, try the "created by" parent modules
        # (generated modules like "foo-V1-rust" don't exist in .bp files; their parent
        # aidl_interface "foo_interface" or "foo" does)
        candidates = [module_name]
        if created_by:
            candidates.append(created_by)
            # Soong adds _interface suffix to aidl_interface modules internally
            # e.g. "foo_interface" in error -> "foo" in .bp file
            if created_by.endswith('_interface'):
                candidates.append(created_by[:-len('_interface')])
        if created_by_root:
            candidates.append(created_by_root)
            if created_by_root.endswith('_interface'):
                candidates.append(created_by_root[:-len('_interface')])
        # Also try stripping version suffixes: "foo-V1-rust" -> "foo"
        base_name = re.sub(r'-V\d+.*$', '', module_name)
        if base_name != module_name:
            candidates.append(base_name)

        fixed = False
        for candidate in candidates:
            print(f"Fixing SDK conflict: try set min_sdk_version to {min_sdk} on {candidate} in {bp_file}", flush=True)
            if set_min_sdk_version(bp_file, candidate, min_sdk):
                fixes.append(f"Set min_sdk_version to {min_sdk} on {candidate}")
                fixed = True
                break

        if not fixed:
            # Last resort: replace any min_sdk_version: "Tiramisu" (or other codename) with numeric
            if os.path.exists(bp_file):
                with open(bp_file, 'r') as f:
                    content = f.read()
                # Replace codename min_sdk_version values with numeric
                new_content = re.sub(
                    r'min_sdk_version:\s*"(Tiramisu|S|SCv2|R|Q|P|O|Omr1|N|Nmr1|M|L|Lmr1|K|J|I|H|G|F|E)"',
                    f'min_sdk_version: "{min_sdk}"',
                    content
                )
                if new_content != content:
                    with open(bp_file, 'w') as f:
                        f.write(new_content)
                    print(f"  Replaced codename min_sdk_version with {min_sdk} in {bp_file}", flush=True)
                    fixes.append(f"Replaced codename min_sdk_version to {min_sdk} in {bp_file}")
                    fixed = True

            if not fixed:
                print(f"  WARNING: Could not fix SDK conflict for {module_name}", flush=True)

    # Pattern 5: "requires X that doesn't list the APEX under 'apex_available'"
    apex_avail_errors = re.findall(
        r'error: ([^:]+):\d+:\d+: module "([^"]+)" variant "[^"]*": "[^"]+" requires "([^"]+)" that doesn\'t list the APEX under \'apex_available\'',
        output
    )

    for bp_file, apex_module, dep_module in apex_avail_errors:
        bp_file = bp_file.strip()
        if not bp_file.startswith('/'):
            bp_file = os.path.join(AOSP_ROOT, bp_file)

        # The dependency module might be in a different file - search for it
        dep_file = find_bp_file_for_module(dep_module)
        fixed = False
        if dep_file:
            if add_apex_available(dep_file, dep_module, apex_module):
                fixes.append(f"Added {apex_module} to apex_available on {dep_module}")
                fixed = True
        if not fixed:
            print(f"  WARNING: Could not add apex_available for {dep_module}", flush=True)

    # Pattern 6: "Installable device module must have LOCAL_SOONG_DEX_JAR set"
    # Fix: set installable: false on the module
    # Format 1: "error: <file>: <module>: Installable device module..."
    # Format 2: "error: <module>: Installable device module..."
    dex_jar_mk_errors = re.findall(
        r'error: (?:[^:]+:\s*)?(\w[\w-]*):\s+Installable device module must have LOCAL_SOONG_DEX_JAR',
        output
    )
    # Convert to list of (file, module) tuples (file empty, will be searched)
    dex_jar_mk_errors = [('', m) for m in dex_jar_mk_errors]

    seen_modules = set()
    for bp_file, module_name in dex_jar_mk_errors:
        if module_name in seen_modules:
            continue
        seen_modules.add(module_name)

        # If no file path, search for the module
        if not bp_file:
            bp_file = find_bp_file_for_module(module_name)
        else:
            bp_file = bp_file.strip()
            if not bp_file.startswith('/'):
                bp_file = os.path.join(AOSP_ROOT, bp_file)

        if bp_file and os.path.exists(bp_file):
            print(f"Fixing LOCAL_SOONG_DEX_JAR error: set installable: false on {module_name} in {bp_file}", flush=True)
            if set_installable_false(bp_file, module_name):
                fixes.append(f"Set installable: false on {module_name}")

    # Deduplicate fixes
    fixes = list(dict.fromkeys(fixes))
    return len(fixes), fixes

def main():
    iteration = 0

    while iteration < MAX_ITERATIONS:
        iteration += 1
        print(f"\n{'#'*60}", flush=True)
        print(f"# Iteration {iteration}/{MAX_ITERATIONS}", flush=True)
        print(f"{'#'*60}", flush=True)

        success, output = run_build()

        if success:
            print("\n*** BUILD SUCCEEDED! ***", flush=True)
            print(f"Total iterations: {iteration}", flush=True)
            return 0

        # Check if the error is in soong bootstrap (analysis phase) or ckati (make phase)
        if 'soong bootstrap failed' in output or 'fatal errors encountered' in output or 'ckati failed' in output:
            num_fixes, fixes = parse_and_fix_errors(output)

            if num_fixes == 0:
                print("\nNo automatic fixes could be applied. Last 50 lines of error:", flush=True)
                lines = output.split('\n')
                for line in lines[-50:]:
                    print(line, flush=True)
                print("\nBuild failed with unfixable error.", flush=True)
                return 1

            print(f"\nApplied {num_fixes} fix(es):", flush=True)
            for fix in fixes:
                print(f"  - {fix}", flush=True)
            print("Retrying build...", flush=True)
            time.sleep(2)
        else:
            # Build failed during compilation (not analysis)
            print("\nBuild failed during compilation (not analysis phase).", flush=True)
            print("Last 80 lines:", flush=True)
            lines = output.split('\n')
            for line in lines[-80:]:
                print(line, flush=True)
            return 1

    print(f"\nReached maximum iterations ({MAX_ITERATIONS}). Build still failing.", flush=True)
    return 1

if __name__ == '__main__':
    sys.exit(main())
