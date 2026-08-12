#!/usr/bin/env python3
"""Update auto_fix_build.py to add DISABLE_DEXPREOPT_CHECK=true to the build command."""

FILE = '/root/auto_fix_build.py'

with open(FILE, 'r') as f:
    content = f.read()

old_cmd = "ALLOW_MISSING_DEPENDENCIES=true m -j12 2>&1"
new_cmd = "ALLOW_MISSING_DEPENDENCIES=true DISABLE_DEXPREOPT_CHECK=true m -j12 2>&1"

if old_cmd in content:
    content = content.replace(old_cmd, new_cmd)
    with open(FILE, 'w') as f:
        f.write(content)
    print("Updated build command with DISABLE_DEXPREOPT_CHECK=true")
else:
    print("Build command pattern not found (may already be updated)")
