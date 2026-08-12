#!/usr/bin/env python3
"""Fix service-art dexpreopt duplicate:
1. Restore com.android.art.debug in apex_available (needed by com.android.art.debug APEX)
2. Disable dex_preopt to avoid duplicate module definition between com.android.art and com.android.art.debug variants"""
import re

BP_FILE = '/root/aosp/art/libartservice/service/Android.bp'

with open(BP_FILE, 'r') as f:
    content = f.read()

# Step 1: Restore com.android.art.debug in apex_available if missing
# Find the service-art java_sdk_library block
block_start = content.find('java_sdk_library {')
if block_start != -1:
    name_pos = content.find('name: "service-art"', block_start)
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

            # Check if com.android.art.debug is missing from apex_available
            if '"com.android.art.debug"' not in block:
                # Add com.android.art.debug to apex_available
                old_apex = '''    apex_available: [
        "com.android.art",
    ],'''
                new_apex = '''    apex_available: [
        "com.android.art",
        "com.android.art.debug",
    ],'''
                if old_apex in content:
                    content = content.replace(old_apex, new_apex)
                    print("Restored com.android.art.debug in apex_available")
                else:
                    # Try with regex
                    new_content = re.sub(
                        r'(apex_available:\s*\[\s*\n\s*)"com\.android\.art",(\s*\n\s*\])',
                        r'\1"com.android.art",\n        "com.android.art.debug",\2',
                        content
                    )
                    if new_content != content:
                        content = new_content
                        print("Restored com.android.art.debug in apex_available (regex)")
                    else:
                        print("WARNING: Could not restore com.android.art.debug")

            # Step 2: Disable dex_preopt by setting enabled: false
            old_dex = '''    dex_preopt: {
        profile: "art-profile",
    },'''
            new_dex = '''    dex_preopt: {
        enabled: false,
    },'''

            if old_dex in content:
                content = content.replace(old_dex, new_dex)
                print("Disabled dex_preopt for service-art")
            elif 'dex_preopt: {\n        enabled: false,' in content:
                print("dex_preopt already disabled for service-art")
            else:
                print("WARNING: Could not find dex_preopt block to disable")

with open(BP_FILE, 'w') as f:
    f.write(content)

print("Fix complete")
