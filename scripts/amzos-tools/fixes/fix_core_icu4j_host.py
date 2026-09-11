#!/usr/bin/env python3
"""Fix core-icu4j-host: set installable: false to avoid target path conflict."""

BP_FILE = '/root/aosp/art/build/Android.bp'

with open(BP_FILE, 'r') as f:
    content = f.read()

old = '''java_library {
    // We need our own name to not clash with the core-icu4j library.
    name: "core-icu4j-host",
    installable: true,
    hostdex: true,'''

new = '''java_library {
    // We need our own name to not clash with the core-icu4j library.
    name: "core-icu4j-host",
    installable: false,
    hostdex: true,'''

if old in content:
    content = content.replace(old, new)
    with open(BP_FILE, 'w') as f:
        f.write(content)
    print(f'Fixed core-icu4j-host installable in {BP_FILE}')
elif 'installable: false' in content and 'core-icu4j-host' in content:
    print('core-icu4j-host already has installable: false')
else:
    print('WARNING: Could not find core-icu4j-host to fix')
