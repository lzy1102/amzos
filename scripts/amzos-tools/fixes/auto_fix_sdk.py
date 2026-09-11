#!/usr/bin/env python3
"""Extract SDK-conflict modules from a build log and fix their min_sdk_version to 30.

Usage: auto_fix_sdk.py <build_log>
Loops through all "should support min_sdk_version(30)" errors, locates each
module's .bp file, and sets min_sdk_version: "30" (replace or add).

Handles:
- plain modules:  module "libfoo" variant ... should support ...
- derived modules: module "libX" (created by module "X_sysprop_library") ->
  fixes the creator (sysprop_library block, stripping the _sysprop_library suffix)
- module types without min_sdk_version support are skipped
  (ndk_library, filegroup, genrule, license, ...)
"""
import re
import subprocess
import sys

SEARCH_ROOTS = [
    "/root/aosp/system",
    "/root/aosp/external",
    "/root/aosp/frameworks",
    "/root/aosp/libnativehelper",
    "/root/aosp/art",
    "/root/aosp/libcore",
    "/root/aosp/bionic",
    "/root/aosp/hardware",
    "/root/aosp/bootable",
    "/root/aosp/packages",
    "/root/aosp/device",
    "/root/aosp/build",
]


def extract_modules(logfile):
    """Return list of (module_name, derived_creator_name_or_None)."""
    found = {}
    with open(logfile, errors="replace") as f:
        for line in f:
            if "should support min_sdk_version" not in line:
                continue
            # derived: fix the creator module (strip _sysprop_library suffix)
            m = re.search(r'created by module "([^"]+)"', line)
            if m:
                creator = m.group(1)
                mod = re.sub(r"_sysprop_library$", "", creator)
                found.setdefault(mod, creator)
                continue
            m = re.search(r'module "([^"]+)"', line)
            if m:
                found.setdefault(m.group(1), None)
    return sorted(found.items())


def find_bp(module):
    for root in SEARCH_ROOTS:
        try:
            r = subprocess.run(
                ["grep", "-rl", 'name: "%s"' % module, "--include=*.bp", root],
                capture_output=True, text=True, timeout=60)
            files = [x for x in r.stdout.strip().split("\n") if x]
            if files:
                return files[0]
        except Exception:
            continue
    return None


def block_type(lines, name_idx):
    """Return the module type token (e.g. cc_library_static) owning name_idx.

    Scan backward: a '{' encountered while walking up means we reached the
    opener of a block that contains `name`; the type token precedes it.
    """
    depth = 0
    for i in range(name_idx, -1, -1):
        depth += lines[i].count("{") - lines[i].count("}")
        if depth > 0:
            m = re.search(r"^\s*([a-zA-Z0-9_]+)\s*\{", lines[i])
            if m:
                return m.group(1)
            return None
    return None


def supports_min_sdk(t):
    if not t:
        return False
    if t.startswith(("cc_", "java_", "android_", "rust_", "apex_")):
        return True
    return t in ("header_library", "sysprop_library")


def fix_bp(bp_file, module):
    with open(bp_file) as f:
        lines = f.readlines()

    name_idx = None
    for i, l in enumerate(lines):
        if re.search(r'name:\s*"' + re.escape(module) + r'"', l):
            name_idx = i
            break
    if name_idx is None:
        return "module-not-in-file"

    t = block_type(lines, name_idx)
    if not supports_min_sdk(t):
        return "SKIP(type=%s does not support min_sdk_version)" % (t or "?")

    # scan forward to block end (depth-aware for nested braces)
    # name line is INSIDE the module block, so start at depth=1
    depth = 1
    end_idx = None
    for i in range(name_idx, len(lines)):
        depth += lines[i].count("{") - lines[i].count("}")
        if depth == 0 and i > name_idx:
            end_idx = i
            break
    if end_idx is None:
        return "block-end-not-found"

    block = lines[name_idx:end_idx + 1]
    changed = False
    for bi, bl in enumerate(block):
        m = re.search(r'min_sdk_version:\s*"([^"]*)"', bl)
        if m:
            if m.group(1) == "30":
                continue  # already ok, keep scanning (other sub-blocks)
            block[bi] = re.sub(r'min_sdk_version:\s*"[^"]*"',
                               'min_sdk_version: "30"', bl)
            changed = True
    if changed:
        lines[name_idx:end_idx + 1] = block
        with open(bp_file, "w") as f:
            f.writelines(lines)
        return "changed->30"

    # nothing found: insert after name line (plain modules)
    lines.insert(name_idx + 1, '    min_sdk_version: "30",\n')
    with open(bp_file, "w") as f:
        f.writelines(lines)
    return "added"


def main():
    if len(sys.argv) < 2:
        print("usage: auto_fix_sdk.py <build_log>")
        return 1
    mods = extract_modules(sys.argv[1])
    print("conflict modules: %s" % [m for m, _ in mods])
    if not mods:
        print("no min_sdk_version conflicts found in log")
        return 1

    ok = True
    for mod, creator in mods:
        bp = find_bp(mod)
        if not bp:
            print("  !! no .bp found for %s (created by %s)" % (mod, creator or "?"))
            ok = False
            continue
        print("  %s -> %s: %s" % (mod, bp, fix_bp(bp, mod)))
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
