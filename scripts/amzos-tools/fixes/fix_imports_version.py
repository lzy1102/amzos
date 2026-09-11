#!/usr/bin/env python3
"""Fix imports in android.media.soundtrigger.types to specify version."""
import sys

BP = "/root/aosp/frameworks/base/media/Android.bp"

with open(BP, 'r') as f:
    content = f.read()

# In android.media.soundtrigger.types, the top-level imports has:
#     imports: [
#         "android.media.audio.common.types",
#     ],
# It needs to be:
#     imports: [
#         "android.media.audio.common.types-V1",
#     ],
#
# But we must only change the one inside soundtrigger.types, not the one
# in versions_with_info (which already has -V1).

# The pattern: the imports block right before versions_with_info in soundtrigger.types
# Actually, the simplest fix: replace the exact line '        "android.media.audio.common.types",'
# (8 spaces indent, with trailing comma) — this only appears in the top-level imports
# of soundtrigger.types because versions_with_info uses ["android.media.audio.common.types-V1"]

old = '        "android.media.audio.common.types",'
new = '        "android.media.audio.common.types-V1",'

count = content.count(old)
if count == 0:
    # Maybe it's already fixed
    if 'android.media.audio.common.types-V1' in content:
        print("INFO: imports already uses -V1, no change needed")
        sys.exit(0)
    print("ERROR: could not find the imports line to fix")
    sys.exit(1)

content = content.replace(old, new)
with open(BP, 'w') as f:
    f.write(content)

print(f"OK: fixed {count} import(s) to use -V1 version")
