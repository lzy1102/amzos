#!/usr/bin/env python3
"""Test regex patterns against actual build errors."""
import re
import sys

# Read the build log
with open('/root/build_auto.log', 'r') as f:
    output = f.read()

# Test the SDK conflict pattern
pattern = r'error: ([^:]+):\d+:\d+: module "([^"]+)" variant "[^"]*"(?:\s*\(created by module "([^"]+)"(?:\s*\(created by module "([^"]+)"\))?\))?: should support min_sdk_version\((\d+)\) for "[^"]+": newer SDK\(\d+\)'

matches = re.findall(pattern, output)
print(f"SDK conflict matches: {len(matches)}")
for m in matches:
    print(f"  file={m[0]}, module={m[1]}, created_by={m[2]}, created_by_root={m[3]}, min_sdk={m[4]}")

# Also test with a simpler pattern to see if the issue is in the regex
simple_pattern = r'should support min_sdk_version\((\d+)\)'
simple_matches = re.findall(simple_pattern, output)
print(f"\nSimple pattern matches: {len(simple_matches)}")
for m in simple_matches:
    print(f"  min_sdk={m}")

# Print the actual error lines for debugging
print("\n--- Actual error lines ---")
for line in output.split('\n'):
    if 'should support min_sdk_version' in line:
        print(f"  {line[:200]}")
