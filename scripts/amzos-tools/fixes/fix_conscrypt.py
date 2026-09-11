#!/usr/bin/env python3
"""Fix conscrypt-host: set installable: false to avoid LOCAL_SOONG_DEX_JAR error."""

BP_FILE = '/root/aosp/art/build/Android.bp'

with open(BP_FILE, 'r') as f:
    content = f.read()

old = '''java_library {
    // We need our own name to not clash with the conscrypt library.
    name: "conscrypt-host",
    installable: true,
    hostdex: true,'''

new = '''java_library {
    // We need our own name to not clash with the conscrypt library.
    name: "conscrypt-host",
    installable: false,
    hostdex: true,'''

if old in content:
    content = content.replace(old, new)
    with open(BP_FILE, 'w') as f:
        f.write(content)
    print(f'Fixed conscrypt-host installable in {BP_FILE}')
elif 'installable: false' in content and 'conscrypt-host' in content:
    print(f'conscrypt-host already has installable: false')
else:
    print(f'WARNING: Could not find conscrypt-host to fix')
