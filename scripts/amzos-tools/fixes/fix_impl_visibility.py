#!/usr/bin/env python3
"""
Fix impl_library_visibility for java_sdk_library modules.
The previous fix only added //frameworks/base/api to 'visibility', but
java_sdk_library uses 'impl_library_visibility' for the implementation library.
"""
import re
import sys
import os
import glob

AOSP_ROOT = "/root/aosp"
NEEDED_VIS = "//frameworks/base/api"

# Files containing java_sdk_library modules that need impl_library_visibility fix
FILES_TO_FIX = [
    "/root/aosp/packages/modules/Permission/framework/Android.bp",
    "/root/aosp/packages/modules/Media/apex/framework/Android.bp",
    "/root/aosp/packages/modules/Uwb/framework/Android.bp",
    "/root/aosp/packages/modules/Permission/framework-s/Android.bp",
    "/root/aosp/packages/modules/Permission/service/Android.bp",
    "/root/aosp/packages/modules/Connectivity/framework/Android.bp",
    "/root/aosp/packages/modules/Connectivity/framework-t/Android.bp",
    "/root/aosp/packages/modules/Connectivity/Tethering/common/TetheringLib/Android.bp",
    "/root/aosp/packages/modules/AppSearch/framework/Android.bp",
    "/root/aosp/packages/modules/Virtualization/java/framework/Android.bp",
    "/root/aosp/packages/modules/RemoteKeyProvisioning/system-server/Android.bp",
    "/root/aosp/art/libartservice/service/Android.bp",
    "/root/aosp/packages/modules/Media/apex/service/Android.bp",
    "/root/aosp/frameworks/base/location/Android.bp",
    "/root/aosp/frameworks/base/location/lib/Android.bp",
    "/root/aosp/frameworks/base/obex/Android.bp",
    "/root/aosp/frameworks/base/libs/usb/Android.bp",
    "/root/aosp/frameworks/base/test-base/Android.bp",
    "/root/aosp/frameworks/base/test-runner/Android.bp",
    "/root/aosp/frameworks/base/media/lib/remotedisplay/Android.bp",
    "/root/aosp/frameworks/base/media/lib/tvremote/Android.bp",
    "/root/aosp/frameworks/base/media/lib/signer/Android.bp",
    "/root/aosp/frameworks/base/nfc-extras/Android.bp",
    "/root/aosp/frameworks/base/nfc/Android.bp",
    "/root/aosp/frameworks/base/test-mock/Android.bp",
    "/root/aosp/frameworks/base/libs/hwui/Android.bp",
]

def fix_impl_visibility(filepath):
    """Add //frameworks/base/api to all impl_library_visibility blocks in the file."""
    try:
        with open(filepath, 'r') as f:
            content = f.read()
    except FileNotFoundError:
        return 0

    if NEEDED_VIS in content and 'impl_library_visibility' in content:
        # Check if NEEDED_VIS is in an impl_library_visibility block
        # If it's only in visibility, we still need to add to impl_library_visibility
        pass

    changes = 0

    # Find all impl_library_visibility blocks
    def fix_block(match):
        nonlocal changes
        block = match.group(0)
        inner = match.group(1)

        if NEEDED_VIS in inner:
            return block  # Already has it

        # Check if it's //visibility:private or //visibility:public
        vis_items = re.findall(r'"([^"]+)"', inner)
        if len(vis_items) == 1 and vis_items[0] == '//visibility:private':
            changes += 1
            return 'impl_library_visibility: ["//visibility:public"]'
        elif '//visibility:public' in inner:
            return block  # Already public

        # Add to existing list
        new_inner = inner.rstrip()
        if new_inner.strip() and not new_inner.rstrip().endswith(','):
            new_inner += ','
        new_inner += '\n        "' + NEEDED_VIS + '",\n    '
        changes += 1
        return 'impl_library_visibility: [' + new_inner + ']'

    pattern = r'impl_library_visibility:\s*\[([^\]]*)\]'
    content = re.sub(pattern, fix_block, content)

    if changes > 0:
        with open(filepath, 'w') as f:
            f.write(content)
        print(f"  OK: fixed {changes} impl_library_visibility block(s) in {filepath}")
    return changes

if __name__ == "__main__":
    print("=== Fix impl_library_visibility ===")
    total = 0
    for filepath in FILES_TO_FIX:
        if os.path.exists(filepath):
            total += fix_impl_visibility(filepath)
        else:
            print(f"  SKIP: {filepath} not found")

    print(f"\n=== DONE: fixed {total} block(s) ===")
