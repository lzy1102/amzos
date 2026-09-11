#!/usr/bin/env python3
"""
Set frozen: false for interfaces that depend on android.media.audio.common.types
or android.media.soundtrigger.types, since we modified these interfaces.
Also handle any interface that reports 'frozen: true but imports have changed'.
"""
import os
import re

# Files to fix (interfaces that depend on our modified AIDL interfaces)
FILES_TO_FIX = [
    "/root/aosp/hardware/interfaces/soundtrigger/aidl/Android.bp",
    "/root/aosp/hardware/interfaces/audio/aidl/Android.bp",
]

for fp in FILES_TO_FIX:
    if not os.path.exists(fp):
        print("SKIP: {} not found".format(fp))
        continue

    with open(fp) as f:
        content = f.read()

    original = content
    # Change frozen: true to frozen: false
    content = content.replace('frozen: true,', 'frozen: false,')

    if content != original:
        with open(fp, 'w') as f:
            f.write(content)
        count = original.count('frozen: true,') - content.count('frozen: true,')
        print("OK: {} - changed {} frozen:true -> false".format(fp, count))
    else:
        print("SKIP: {} - no frozen:true found".format(fp))

print("\n=== DONE ===")
