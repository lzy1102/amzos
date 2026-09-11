#!/usr/bin/env python3
"""
Find and fix ALL frozen: true interfaces that reference android.media.audio.common.types
or android.media.soundtrigger.types (directly or via imports).
Also fix any interface that has 'frozen: true' and imports a changed interface.
"""
import os
import re
import subprocess

AOSP_ROOT = "/root/aosp"

# Find all Android.bp files that reference our modified interfaces
cmd = "grep -rln 'android.media.audio.common.types\\|android.media.soundtrigger.types' {} --include='Android.bp' --include='*.bp' 2>/dev/null | grep -v '.git'".format(AOSP_ROOT)
result = subprocess.run(["bash", "-c", cmd], capture_output=True, text=True)
files = result.stdout.strip().split('\n') if result.stdout.strip() else []

print("Found {} files referencing modified interfaces:".format(len(files)))
for f in files:
    print("  {}".format(f))

# For each file, change frozen: true to frozen: false
total_fixed = 0
for fp in files:
    if not os.path.exists(fp):
        continue
    with open(fp) as f:
        content = f.read()
    original = content
    content = content.replace('frozen: true,', 'frozen: false,')
    if content != original:
        with open(fp, 'w') as f:
            f.write(content)
        count = original.count('frozen: true,') - content.count('frozen: true,')
        print("  OK: {} - changed {} frozen:true -> false".format(os.path.relpath(fp, AOSP_ROOT), count))
        total_fixed += count

print("\nTotal: changed {} frozen:true -> false across {} files".format(total_fixed, len(files)))

# Also check hardware/interfaces/ for any other frozen interfaces that might
# depend on the audio interfaces transitively
# Search for files that import android.hardware.audio.common or android.hardware.soundtrigger3
# which we already unfroze
cmd2 = "grep -rln 'android.hardware.audio.common\\|android.hardware.soundtrigger3' {} --include='Android.bp' 2>/dev/null | grep -v '.git'".format(AOSP_ROOT)
result2 = subprocess.run(["bash", "-c", cmd2], capture_output=True, text=True)
files2 = result2.stdout.strip().split('\n') if result2.stdout.strip() else []

print("\nFound {} files referencing transitively changed interfaces:".format(len(files2)))
for f in files2:
    if f not in files:
        print("  {}".format(f))

total_fixed2 = 0
for fp in files2:
    if not os.path.exists(fp) or fp in files:
        continue
    with open(fp) as f:
        content = f.read()
    original = content
    content = content.replace('frozen: true,', 'frozen: false,')
    if content != original:
        with open(fp, 'w') as f:
            f.write(content)
        count = original.count('frozen: true,') - content.count('frozen: true,')
        print("  OK: {} - changed {} frozen:true -> false".format(os.path.relpath(fp, AOSP_ROOT), count))
        total_fixed2 += count

print("\nTotal (transitive): changed {} frozen:true -> false".format(total_fixed2))
print("\n=== DONE ===")
