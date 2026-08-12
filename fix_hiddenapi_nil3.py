#!/usr/bin/env python3
"""Fix nil pointer dereference properly - compute value before struct literal."""

fp = '/root/aosp/build/soong/java/hiddenapi_modular.go'
with open(fp) as f:
    content = f.read()

# The current broken state has:
#                 bootDexJarsByModule[module.Name()] = bootDexInfo{
#                         path:          bootDexJar,
#                         uncompressDexVal := false
#                         if hiddenAPIModule.uncompressDex() != nil {
#                             uncompressDexVal = *hiddenAPIModule.uncompressDex()
#                         }
#                         uncompressDex: uncompressDexVal,
#                         minSdkVersion: hiddenAPIModule.MinSdkVersion(ctx),
#                 }
#
# Fix to:
#                 uncompressDexVal := false
#                 if hiddenAPIModule.uncompressDex() != nil {
#                     uncompressDexVal = *hiddenAPIModule.uncompressDex()
#                 }
#                 bootDexJarsByModule[module.Name()] = bootDexInfo{
#                         path:          bootDexJar,
#                         uncompressDex: uncompressDexVal,
#                         minSdkVersion: hiddenAPIModule.MinSdkVersion(ctx),
#                 }

old = '''                bootDexJarsByModule[module.Name()] = bootDexInfo{
                        path:          bootDexJar,
                        uncompressDexVal := false
                        if hiddenAPIModule.uncompressDex() != nil {
                            uncompressDexVal = *hiddenAPIModule.uncompressDex()
                        }
                        uncompressDex: uncompressDexVal,
                        minSdkVersion: hiddenAPIModule.MinSdkVersion(ctx),
                }'''

new = '''                uncompressDexVal := false
                if hiddenAPIModule.uncompressDex() != nil {
                    uncompressDexVal = *hiddenAPIModule.uncompressDex()
                }
                bootDexJarsByModule[module.Name()] = bootDexInfo{
                        path:          bootDexJar,
                        uncompressDex: uncompressDexVal,
                        minSdkVersion: hiddenAPIModule.MinSdkVersion(ctx),
                }'''

if old in content:
    content = content.replace(old, new)
    with open(fp, 'w') as f:
        f.write(content)
    print("OK: fixed nil check with proper structure")
else:
    print("Pattern not found - trying simpler approach...")
    # Alternative: just revert to original and use a simpler fix
    # Try to find and replace just the broken part
    broken = '''                        uncompressDexVal := false
                        if hiddenAPIModule.uncompressDex() != nil {
                            uncompressDexVal = *hiddenAPIModule.uncompressDex()
                        }
                        uncompressDex: uncompressDexVal,'''

    fixed = '''                        uncompressDex: func() bool {
                            if hiddenAPIModule.uncompressDex() != nil {
                                return *hiddenAPIModule.uncompressDex()
                            }
                            return false
                        }(),'''

    if broken in content:
        content = content.replace(broken, fixed)
        with open(fp, 'w') as f:
            f.write(content)
        print("OK: fixed with inline func approach")
    else:
        print("Could not find pattern to fix")
        # Show context
        idx = content.find('uncompressDexVal')
        if idx != -1:
            print("Context around uncompressDexVal:")
            print(content[max(0, idx-200):idx+300])
