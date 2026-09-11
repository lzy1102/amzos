#!/usr/bin/env python3
"""Fix imports: add -V1 suffix to android.media.audio.common.types import."""

fp = '/root/aosp/frameworks/base/media/Android.bp'
with open(fp) as f:
    content = f.read()

# Fix the import in soundtrigger.types: change unversioned to -V1
old = '"android.media.audio.common.types",'
new = '"android.media.audio.common.types-V1",'

# Only replace in the imports section (not in other places)
# The import is in the soundtrigger.types block
count = content.count(old)
if count > 0:
    content = content.replace(old, new)
    with open(fp, 'w') as f:
        f.write(content)
    print("OK: replaced {} occurrence(s) of import with -V1 suffix".format(count))
else:
    print("Pattern not found - may already be fixed")
    # Check current state
    import re
    for m in re.finditer(r'imports.*?\]', content, re.DOTALL):
        print("  Found imports:", m.group(0)[:100])
