#!/usr/bin/env python3
"""Fix duplicate sdk_version in Permission service Android.bp and update auto-fix logic."""
import re

# Fix the Permission service file
path = '/root/aosp/packages/modules/Permission/service/Android.bp'
with open(path, 'r') as f:
    lines = f.readlines()

# Find and remove the duplicate sdk_version: "core_platform" that was incorrectly added
# after the name: "service-permission", line
new_lines = []
skip_next_core_platform = False
found_service_permission = False

for i, line in enumerate(lines):
    # Track when we're in the service-permission module
    if 'name: "service-permission"' in line:
        found_service_permission = True

    # Remove the incorrectly added sdk_version: "core_platform" right after name
    if found_service_permission and line.strip() == 'sdk_version: "core_platform",' and skip_next_core_platform:
        skip_next_core_platform = False
        print(f"Removed duplicate sdk_version at line {i+1}")
        continue

    # If we see sdk_version: "core_platform", right after the name line, mark to skip
    if found_service_permission and line.strip() == 'sdk_version: "core_platform",':
        # Check if this is the one right after name (within 3 lines)
        if i > 0 and 'name: "service-permission"' in lines[i-1]:
            skip_next_core_platform = True
            print(f"Marked duplicate for removal at line {i+1}")
            continue

    # Change the existing sdk_version: "system_server_current" to core_platform
    # in the service-permission module block
    if found_service_permission and 'sdk_version: "system_server_current"' in line:
        # Check we're still in the service-permission block (before the closing brace)
        new_line = line.replace('sdk_version: "system_server_current"', 'sdk_version: "core_platform"')
        new_lines.append(new_line)
        print(f"Changed sdk_version to core_platform at line {i+1}")
        continue

    new_lines.append(line)

with open(path, 'w') as f:
    f.writelines(new_lines)

print("Permission service file fixed")

# Verify
with open(path, 'r') as f:
    content = f.read()
    count = content.count('sdk_version')
    print(f"Total sdk_version occurrences: {count}")
