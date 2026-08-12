#!/usr/bin/env python3
"""Disable com.android.virt-bootclasspath-fragment to fix dex jar error."""
import sys

path = '/root/aosp/packages/modules/Virtualization/apex/Android.bp'
with open(path, 'r') as f:
    content = f.read()

original = content

# Find and disable the bootclasspath_fragment
old_block = '''bootclasspath_fragment {
    name: "com.android.virt-bootclasspath-fragment",
    contents: ["framework-virtualization"],
    apex_available: ["com.android.virt"],'''

new_block = '''bootclasspath_fragment {
    name: "com.android.virt-bootclasspath-fragment",
    contents: ["framework-virtualization"],
    apex_available: ["com.android.virt"],
    enabled: false,'''

if old_block in content:
    content = content.replace(old_block, new_block)
    print('Disabled com.android.virt-bootclasspath-fragment')
else:
    print('ERROR: Could not find the target block')
    sys.exit(1)

if content != original:
    with open(path, 'w') as f:
        f.write(content)
    print('File saved successfully')
else:
    print('No changes made')
    sys.exit(1)
