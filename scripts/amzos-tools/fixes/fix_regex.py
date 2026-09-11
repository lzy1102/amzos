#!/usr/bin/env python3
"""Fix the regex pattern in auto_fix_build.py directly."""

FILE = '/root/auto_fix_build.py'

with open(FILE, 'r') as f:
    lines = f.readlines()

for i, line in enumerate(lines):
    if "MODULE\\.TARGET\\.ETC\\.(\\w+)-dexpreopt" in line:
        # Replace the regex pattern
        old = r"r'error: ([^:]+): MODULE\.TARGET\.ETC\.(\w+)-dexpreopt-\S+@com\.android\.art@\S+ already defined by \1',"
        new = r"r'error: ([^:]+): MODULE\.TARGET\.ETC\.([\w-]+)-dexpreopt-\S+@com\.android\.\w+@\S+ already defined by \1',"
        if old in line:
            lines[i] = line.replace(old, new)
            print(f"Line {i+1}: Updated regex pattern")
        else:
            print(f"Line {i+1}: Pattern found but doesn't match expected format")
            print(f"  Content: {line.rstrip()}")
        break

with open(FILE, 'w') as f:
    f.writelines(lines)

print("Done")
