#!/usr/bin/env python3
"""Fix: revert -V1 suffix from name fields (only imports should have -V1)."""

fp = '/root/aosp/frameworks/base/media/Android.bp'
with open(fp) as f:
    content = f.read()

# Fix name fields: remove -V1 suffix
# name: "android.media.audio.common.types-V1" -> name: "android.media.audio.common.types"
content = content.replace(
    'name: "android.media.audio.common.types-V1"',
    'name: "android.media.audio.common.types"'
)
# Also check soundtrigger (just in case)
content = content.replace(
    'name: "android.media.soundtrigger.types-V1"',
    'name: "android.media.soundtrigger.types"'
)

with open(fp, 'w') as f:
    f.write(content)

# Verify
import re
for m in re.finditer(r'name:\s*"android\.media\.[^"]*"', content):
    print("  name:", m.group(0))
for m in re.finditer(r'imports:\s*\[([^\]]*)\]', content, re.DOTALL):
    print("  imports:", m.group(1).strip())

print("OK: fixed name fields")
