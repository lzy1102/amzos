#!/usr/bin/env python3
"""Disable api_versions_* modules that fail with null xml file."""
import re

BP_FILE = '/root/aosp/frameworks/base/api/StubLibraries.bp'

MODULES_TO_DISABLE = [
    'api_versions_public',
    'api_versions_system',
    'api_versions_module_lib',
    'api_versions_system_server',
]

with open(BP_FILE, 'r') as f:
    content = f.read()

def find_module_block(content, module_name):
    pattern = rf'\w+ \{{\s*\n\s*name: "{re.escape(module_name)}",'
    match = re.search(pattern, content)
    if not match:
        return None, None
    block_start = match.start()
    brace_count = 0
    block_end = -1
    for i in range(match.end(), len(content)):
        if content[i] == '{':
            brace_count += 1
        elif content[i] == '}':
            if brace_count == 0:
                block_end = i + 1
                break
            brace_count -= 1
    if block_end == -1:
        return None, None
    return block_start, block_end

changed = False
for module_name in MODULES_TO_DISABLE:
    start, end = find_module_block(content, module_name)
    if start is None:
        print(f'  {module_name}: not found')
        continue
    block = content[start:end]
    if 'enabled: false' in block:
        print(f'  {module_name}: already disabled')
        continue
    # Add enabled: false after name line
    name_pattern = rf'(name: "{re.escape(module_name)}",)'
    name_match = re.search(name_pattern, block)
    if name_match:
        abs_pos = start + name_match.end()
        rest = content[abs_pos:]
        line_end_match = re.match(r',?\s*\n', rest)
        if line_end_match:
            insert_pos = abs_pos + line_end_match.end()
            content = content[:insert_pos] + '    enabled: false,\n' + content[insert_pos:]
            changed = True
            print(f'  {module_name}: disabled')

if changed:
    with open(BP_FILE, 'w') as f:
        f.write(content)
    print(f'Updated {BP_FILE}')
