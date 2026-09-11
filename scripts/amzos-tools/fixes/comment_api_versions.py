#!/usr/bin/env python3
"""Comment out api_versions_* modules entirely (enabled:false doesn't work for droidstubs)."""
import re

BP_FILE = '/root/aosp/frameworks/base/api/StubLibraries.bp'

MODULES_TO_COMMENT = [
    'api_versions_public',
    'api_versions_system',
    'api_versions_module_lib',
    'api_versions_system_server',
]

with open(BP_FILE, 'r') as f:
    content = f.read()

def find_module_block(content, module_name):
    name_pattern = rf'name: "{re.escape(module_name)}",'
    name_match = re.search(name_pattern, content)
    if not name_match:
        return None, None
    before_name = content[:name_match.start()]
    brace_pos = before_name.rfind('{')
    if brace_pos == -1:
        return None, None
    module_type_match = re.search(r'(\w+)\s*\{$', content[:brace_pos+1])
    if not module_type_match:
        return None, None
    block_start = module_type_match.start()
    brace_count = 0
    block_end = -1
    for i in range(brace_pos, len(content)):
        if content[i] == '{':
            brace_count += 1
        elif content[i] == '}':
            brace_count -= 1
            if brace_count == 0:
                block_end = i + 1
                break
    if block_end == -1:
        return None, None
    if block_end < len(content) and content[block_end] == '\n':
        block_end += 1
    return block_start, block_end

changed = False
for module_name in MODULES_TO_COMMENT:
    start, end = find_module_block(content, module_name)
    if start is None:
        print(f'  {module_name}: not found')
        continue
    block = content[start:end]
    if f'DISABLED: {module_name}' in content:
        print(f'  {module_name}: already commented out')
        continue
    commented = f'/* DISABLED: {module_name} (droidstubs enabled:false not effective) */\n'
    content = content[:start] + commented + content[end:]
    changed = True
    print(f'  {module_name}: commented out')

if changed:
    with open(BP_FILE, 'w') as f:
        f.write(content)
    print(f'Updated {BP_FILE}')
