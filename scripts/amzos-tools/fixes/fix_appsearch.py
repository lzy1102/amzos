#!/usr/bin/env python3
"""Disable appsearch-sdk and com.android.appsearch apex modules to fix build errors."""
import re
import sys

path = '/root/aosp/packages/modules/AppSearch/Android.bp'
with open(path, 'r') as f:
    content = f.read()

original = content

# Disable appsearch-sdk module by adding enabled: false
old_sdk = '''sdk {
    name: "appsearch-sdk",
    bootclasspath_fragments: ["com.android.appsearch-bootclasspath-fragment"],
    systemserverclasspath_fragments: ["com.android.appsearch-systemserverclasspath-fragment"],
}'''
new_sdk = '''sdk {
    name: "appsearch-sdk",
    bootclasspath_fragments: ["com.android.appsearch-bootclasspath-fragment"],
    systemserverclasspath_fragments: ["com.android.appsearch-systemserverclasspath-fragment"],
    enabled: false,
}'''

if old_sdk in content:
    content = content.replace(old_sdk, new_sdk)
    print('Disabled appsearch-sdk module')
elif 'enabled: false' in content and 'appsearch-sdk' in content:
    print('appsearch-sdk already disabled')
else:
    print('WARNING: appsearch-sdk exact block not found, trying regex')
    pattern = r'(sdk \{\s*name: "appsearch-sdk",.*?\n\})'
    match = re.search(pattern, content, re.DOTALL)
    if match:
        block = match.group(1)
        if 'enabled: false' not in block:
            new_block = block.rstrip('}\n') + '    enabled: false,\n}'
            content = content.replace(block, new_block)
            print('Disabled appsearch-sdk via regex')
    else:
        print('ERROR: Could not find appsearch-sdk block')
        sys.exit(1)

# Disable the com.android.appsearch apex since it references disabled fragments
old_apex = '''apex {
    name: "com.android.appsearch",
    manifest: "apex_manifest.json",
    bootclasspath_fragments: ["com.android.appsearch-bootclasspath-fragment"],
    systemserverclasspath_fragments: ["com.android.appsearch-systemserverclasspath-fragment"],'''
new_apex = '''apex {
    name: "com.android.appsearch",
    manifest: "apex_manifest.json",
    bootclasspath_fragments: ["com.android.appsearch-bootclasspath-fragment"],
    systemserverclasspath_fragments: ["com.android.appsearch-systemserverclasspath-fragment"],
    enabled: false,'''

if old_apex in content:
    content = content.replace(old_apex, new_apex)
    print('Disabled com.android.appsearch apex')
elif 'com.android.appsearch' in content and 'enabled: false' in content:
    print('com.android.appsearch apex may already be disabled')

if content != original:
    with open(path, 'w') as f:
        f.write(content)
    print('File saved successfully')
else:
    print('No changes made')
