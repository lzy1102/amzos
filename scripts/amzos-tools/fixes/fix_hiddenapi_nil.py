#!/usr/bin/env python3
"""Fix nil pointer dereference in hiddenapi_modular.go."""

fp = '/root/aosp/build/soong/java/hiddenapi_modular.go'
with open(fp) as f:
    content = f.read()

old = '''                bootDexJarsByModule[module.Name()] = bootDexInfo{
                        path:          bootDexJar,
                        uncompressDex: *hiddenAPIModule.uncompressDex(),
                        minSdkVersion: hiddenAPIModule.MinSdkVersion(ctx),
                }'''

new = '''                uncompressDex := false
                if hiddenAPIModule.uncompressDex() != nil {
                        uncompressDex = *hiddenAPIModule.uncompressDex()
                }
                bootDexJarsByModule[module.Name()] = bootDexInfo{
                        path:          bootDexJar,
                        uncompressDex: uncompressDex,
                        minSdkVersion: hiddenAPIModule.MinSdkVersion(ctx),
                }'''

if old in content:
    content = content.replace(old, new)
    with open(fp, 'w') as f:
        f.write(content)
    print("OK: added nil check for uncompressDex()")
else:
    print("Pattern not found - checking current state...")
    if 'uncompressDex()' in content:
        import re
        for m in re.finditer(r'.*uncompressDex\(\).*', content):
            print("  ", m.group(0).strip())
