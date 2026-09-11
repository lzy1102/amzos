#!/usr/bin/env python3
"""Fix all ADB-related libraries: change min_sdk_version from 30 to 29."""

import os
import subprocess

# Find all Android.bp files in packages/modules/adb
result = subprocess.run(
    ["bash", "-c", "find /root/aosp/packages/modules/adb -name 'Android.bp' 2>/dev/null"],
    capture_output=True, text=True
)
files = result.stdout.strip().split('\n') if result.stdout.strip() else []

print("Found {} Android.bp files in packages/modules/adb".format(len(files)))

total_fixed = 0
for fp in files:
    if not os.path.exists(fp):
        continue
    with open(fp) as f:
        content = f.read()
    if 'min_sdk_version: "30",' in content:
        content = content.replace('min_sdk_version: "30",', 'min_sdk_version: "29",')
        with open(fp, 'w') as f:
            f.write(content)
        count = content.count('min_sdk_version: "29",')
        print("  OK: {} - {} occurrences".format(fp.replace('/root/aosp/', ''), count))
        total_fixed += count

print("\nTotal: fixed {} occurrences".format(total_fixed))
