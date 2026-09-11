#!/usr/bin/env python3
"""Disable framework-doc-stubs modules that reference disabled api_versions_*."""
import re

BP_FILE = '/root/aosp/frameworks/base/api/ApiDocs.bp'

MODULES_TO_DISABLE = [
    'framework-doc-stubs',
    'framework-doc-system-stubs',
    'framework-doc-module-stubs',
    'framework-doc-system-server-stubs',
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
    name_pattern = rf'(name: "{re.escape(module_name)}",)'
    name_match = re.search(name_pattern, content[start:end])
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
