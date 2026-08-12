#!/usr/bin/env python3
"""Fix framework-connectivity-pre-jarjar API mismatch error."""
import sys

path = '/root/aosp/packages/modules/Connectivity/framework/Android.bp'
with open(path, 'r') as f:
    content = f.read()

original = content

# Find the framework-connectivity-pre-jarjar module and add platform_apis: true
old_block = '''java_library {
    name: "framework-connectivity-pre-jarjar",
    defaults: [
        "framework-connectivity-defaults",
    ],
    static_libs: ['''

new_block = '''java_library {
    name: "framework-connectivity-pre-jarjar",
    defaults: [
        "framework-connectivity-defaults",
    ],
    platform_apis: true,
    static_libs: ['''

if old_block in content:
    content = content.replace(old_block, new_block)
    print('Added platform_apis: true to framework-connectivity-pre-jarjar')
elif 'platform_apis: true' in content and 'framework-connectivity-pre-jarjar' in content:
    print('framework-connectivity-pre-jarjar already has platform_apis: true')
else:
    print('ERROR: Could not find the target block')
    sys.exit(1)

if content != original:
    with open(path, 'w') as f:
        f.write(content)
    print('File saved successfully')
else:
    print('No changes made')
