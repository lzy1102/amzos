#!/usr/bin/env python3
"""Add min_sdk_version: "30" to modules failing the com.android.art.debug APEX SDK check."""
import re

TARGETS = {
    "bouncycastle": "/root/aosp/external/bouncycastle/Android.bp",
    "jni_platform_headers": "/root/aosp/libnativehelper/Android.bp",
    "libfstab": "/root/aosp/system/core/fs_mgr/libfstab/Android.bp",
    "libmeminfo": "/root/aosp/system/memory/libmeminfo/Android.bp",
    "libnativehelper": "/root/aosp/system/extras/module_ndk_libs/libnativehelper/Android.bp",
    "librustc_demangle": "/root/aosp/external/rust/crates/rustc-demangle/Android.bp",
    "libtinyxml2": "/root/aosp/external/tinyxml2/Android.bp",
    "perfetto_trace_protos": "/root/aosp/external/perfetto/Android.bp",
}


def module_span(content, name):
    """Return (start, end) of the brace block for a module named <name>."""
    pattern = re.compile(r'(\w+)\s*\{\s*name:\s*"' + re.escape(name) + r'"')
    for m in pattern.finditer(content):
        i = content.find("{", m.start())
        depth = 0
        j = i
        while j < len(content):
            if content[j] == "{":
                depth += 1
            elif content[j] == "}":
                depth -= 1
                if depth == 0:
                    return (i, j + 1)
            j += 1
    return None


def fix_file(fpath, name):
    with open(fpath) as f:
        content = f.read()
    span = module_span(content, name)
    if not span:
        print("  !! module %s not found in %s" % (name, fpath))
        return False
    start, end = span
    block = content[start:end]
    m = re.search(r'min_sdk_version:\s*"([^"]*)"', block)
    if m:
        if m.group(1) == "30":
            print("  OK  %s: already min_sdk_version=30" % name)
            return True
        new_block = re.sub(r'min_sdk_version:\s*"[^"]*"', 'min_sdk_version: "30"', block)
        content = content[:start] + new_block + content[end:]
        with open(fpath, "w") as f:
            f.write(content)
        print("  FIX %s: min_sdk_version %s -> 30 in %s" % (name, m.group(1), fpath))
        return True
    nm = re.search(r'(name:\s*"' + re.escape(name) + r'",)', block)
    if nm:
        new_block = block[:nm.end()] + '\n    min_sdk_version: "30",' + block[nm.end():]
        content = content[:start] + new_block + content[end:]
        with open(fpath, "w") as f:
            f.write(content)
        print("  ADD %s: min_sdk_version=30 in %s" % (name, fpath))
        return True
    print("  !! could not locate name line for %s" % name)
    return False


def main():
    ok = True
    for name, fpath in TARGETS.items():
        ok &= fix_file(fpath, name)
    print("\nDONE" if ok else "\nPARTIAL/FAILED")


if __name__ == "__main__":
    main()
