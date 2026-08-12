#!/usr/bin/env python3
"""Fix service-media-s: disable dex_preopt to avoid duplicate module definition.
Also update auto_fix_build.py regex to match any APEX and hyphenated module names."""
import re

# Fix 1: Disable dex_preopt on service-media-s
BP_FILE = '/root/aosp/packages/modules/Media/apex/service/Android.bp'

with open(BP_FILE, 'r') as f:
    content = f.read()

# Find the service-media-s java_sdk_library block
block_start = content.find('java_sdk_library {')
if block_start != -1:
    name_pos = content.find('name: "service-media-s"', block_start)
    if name_pos != -1:
        brace_pos = content.rfind('{', block_start, name_pos)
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

        if block_end != -1:
            block = content[block_start:block_end]

            # Check if dex_preopt is already in the block
            if 'dex_preopt:' not in block:
                # Add dex_preopt: { enabled: false } after the name line
                name_pattern = r'(name: "service-media-s",)'
                new_block = re.sub(name_pattern, r'\1\n    dex_preopt: {\n        enabled: false,\n    },', block, count=1)
                content = content[:block_start] + new_block + content[block_end:]
                print("Added dex_preopt: { enabled: false } to service-media-s")
            elif 'enabled: false' in block:
                print("service-media-s already has dex_preopt disabled")
            else:
                print("service-media-s has dex_preopt but not disabled")

with open(BP_FILE, 'w') as f:
    f.write(content)

# Fix 2: Update auto_fix_build.py regex pattern
AUTO_FIX_FILE = '/root/auto_fix_build.py'

with open(AUTO_FIX_FILE, 'r') as f:
    auto_content = f.read()

# Update the regex pattern to match any APEX name and hyphenated module names
old_regex = r'''r'error: ([^:]+): MODULE\\.TARGET\\.ETC\\.(\\w+)-dexpreopt-\\S+@com\\.android\\.art@\\S+ already defined by \\1','''

new_regex = r'''r'error: ([^:]+): MODULE\\.TARGET\\.ETC\\.([\\w-]+)-dexpreopt-\\S+@com\\.android\\.\\w+@\\S+ already defined by \\1','''

if old_regex in auto_content:
    auto_content = auto_content.replace(old_regex, new_regex)
    print("Updated auto_fix_build.py regex to match any APEX and hyphens")
else:
    print("Regex pattern not found in auto_fix_build.py (may already be updated)")

with open(AUTO_FIX_FILE, 'w') as f:
    f.write(auto_content)

print("All fixes complete")
