#!/usr/bin/env python3
"""Fix hiddenapi_modular.go by replacing the entire function block."""

fp = '/root/aosp/build/soong/java/hiddenapi_modular.go'
with open(fp) as f:
    content = f.read()

# Find and replace the entire block from "bootDexJarsByModule[module.Name()] = bootDexInfo{"
# to the closing "}"
import re

# Pattern to match the struct literal block
pattern = r'bootDexJarsByModule\[module\.Name\(\)\] = bootDexInfo\{\s*path:\s*bootDexJar,\s*uncompressDexVal := false\s*if hiddenAPIModule\.uncompressDex\(\) != nil \{\s*uncompressDexVal = \*hiddenAPIModule\.uncompressDex\(\)\s*\}\s*uncompressDex: uncompressDexVal,\s*minSdkVersion: hiddenAPIModule\.MinSdkVersion\(ctx\),\s*\}'

replacement = '''uncompressDexVal := false
		if hiddenAPIModule.uncompressDex() != nil {
			uncompressDexVal = *hiddenAPIModule.uncompressDex()
		}
		bootDexJarsByModule[module.Name()] = bootDexInfo{
			path:          bootDexJar,
			uncompressDex: uncompressDexVal,
			minSdkVersion: hiddenAPIModule.MinSdkVersion(ctx),
		}'''

new_content = re.sub(pattern, replacement, content, flags=re.DOTALL)

if new_content != content:
    with open(fp, 'w') as f:
        f.write(new_content)
    print("OK: fixed with regex replacement")
else:
    print("Regex did not match, trying line-by-line replacement...")

    # Split into lines and find the block
    lines = content.split('\n')
    new_lines = []
    skip_until_close = False
    in_block = False

    i = 0
    while i < len(lines):
        line = lines[i]

        if 'bootDexJarsByModule[module.Name()] = bootDexInfo{' in line:
            # Found the start - output the fix instead
            indent = '\t\t\t'  # Use tabs for Go
            new_lines.append(indent + 'uncompressDexVal := false')
            new_lines.append(indent + 'if hiddenAPIModule.uncompressDex() != nil {')
            new_lines.append(indent + '    uncompressDexVal = *hiddenAPIModule.uncompressDex()')
            new_lines.append(indent + '}')
            new_lines.append(line)  # bootDexJarsByModule[module.Name()] = bootDexInfo{
            # Next line should be path:
            i += 1
            new_lines.append(lines[i])  # path: bootDexJar,
            # Replace the broken uncompressDexVal lines with simple field
            i += 1
            # Skip until we find "uncompressDex: uncompressDexVal,"
            while i < len(lines) and 'uncompressDex: uncompressDexVal,' not in lines[i]:
                i += 1
            if i < len(lines):
                new_lines.append(lines[i])  # uncompressDex: uncompressDexVal,
            i += 1
            # Add remaining lines (minSdkVersion and closing })
            while i < len(lines) and '}' not in lines[i]:
                new_lines.append(lines[i])
                i += 1
            if i < len(lines):
                new_lines.append(lines[i])  # }
            i += 1
            continue

        new_lines.append(line)
        i += 1

    new_content = '\n'.join(new_lines)
    with open(fp, 'w') as f:
        f.write(new_content)
    print("OK: fixed with line-by-line replacement")
