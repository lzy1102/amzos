#!/usr/bin/env python3
"""Change min_sdk_version from 30 to 29 in ADB library files."""

files = [
    "/root/aosp/packages/modules/adb/pairing_connection/Android.bp",
    "/root/aosp/packages/modules/adb/libs/adbconnection/Android.bp",
]

for fp in files:
    with open(fp) as f:
        content = f.read()
    content = content.replace('min_sdk_version: "30",', 'min_sdk_version: "29",')
    with open(fp, 'w') as f:
        f.write(content)
    print("OK: fixed {}".format(fp))
