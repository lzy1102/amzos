#!/usr/bin/env python3
"""Fix nil pointer dereference in hiddenapi_modular.go - line-based approach."""

fp = '/root/aosp/build/soong/java/hiddenapi_modular.go'
with open(fp) as f:
    lines = f.readlines()

# Find the line with "*hiddenAPIModule.uncompressDex()"
fixed = False
for i, line in enumerate(lines):
    if '*hiddenAPIModule.uncompressDex()' in line:
        # Get the indentation
        indent = line[:len(line) - len(line.lstrip())]
        # Replace with nil-safe version - add a guard line before
        guard_line = indent + 'uncompressDexVal := false\n'
        guard_line2 = indent + 'if hiddenAPIModule.uncompressDex() != nil {\n'
        guard_line3 = indent + '    uncompressDexVal = *hiddenAPIModule.uncompressDex()\n'
        guard_line4 = indent + '}\n'
        replace_line = indent + 'uncompressDex: uncompressDexVal,\n'
        lines[i] = guard_line + guard_line2 + guard_line3 + guard_line4 + replace_line
        fixed = True
        print("Fixed line {}".format(i + 1))
        break

if fixed:
    with open(fp, 'w') as f:
        f.writelines(lines)
    print("OK: nil check added")
else:
    print("ERROR: line not found")
