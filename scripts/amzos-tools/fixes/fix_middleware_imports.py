#!/usr/bin/env python3
"""Fix soundtrigger_middleware-aidl imports: V1 -> V2 to match other modules."""

fp = '/root/aosp/frameworks/base/media/Android.bp'
with open(fp) as f:
    content = f.read()

# In soundtrigger_middleware-aidl, change imports from V1 to V2
old_imports = '''    imports: [
        "android.media.audio.common.types-V1",
        "android.media.soundtrigger.types-V1",
        "media_permission-aidl",
    ],'''

new_imports = '''    imports: [
        "android.media.audio.common.types-V2",
        "android.media.soundtrigger.types-V2",
        "media_permission-aidl",
    ],'''

if old_imports in content:
    content = content.replace(old_imports, new_imports)
    with open(fp, 'w') as f:
        f.write(content)
    print("OK: changed soundtrigger_middleware-aidl imports V1 -> V2")
else:
    print("Pattern not found - checking current imports...")
    import re
    for m in re.finditer(r'imports:\s*\[([^\]]*)\]', content, re.DOTALL):
        print("  imports:", m.group(1).strip()[:100])
