#!/usr/bin/env python3
"""Add ALLOW_MISSING_DEPENDENCIES=true to start_build.sh before envsetup."""
import sys

SCRIPT = "/root/start_build.sh"

with open(SCRIPT, 'r') as f:
    content = f.read()

if 'ALLOW_MISSING_DEPENDENCIES' in content:
    print("INFO: ALLOW_MISSING_DEPENDENCIES already set")
    sys.exit(0)

# Insert before 'source build/envsetup.sh'
needle = 'source build/envsetup.sh'
replacement = '# Allow missing dependencies (sparse checkout may miss some modules)\nexport ALLOW_MISSING_DEPENDENCIES=true\n\n' + needle

if needle not in content:
    print("ERROR: could not find 'source build/envsetup.sh' in start_build.sh")
    sys.exit(1)

content = content.replace(needle, replacement)
with open(SCRIPT, 'w') as f:
    f.write(content)

print("OK: added ALLOW_MISSING_DEPENDENCIES=true to start_build.sh")
