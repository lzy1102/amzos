#!/usr/bin/env python3
"""Fix nil pointer in ravenwood.go - add nil check for libModule."""

fp = '/root/aosp/build/soong/java/ravenwood.go'
with open(fp) as f:
    content = f.read()

old = '''        for _, lib := range r.ravenwoodLibgroupProperties.Libs {
                libModule := ctx.GetDirectDepWithTag(lib, ravenwoodLibContentTag)
                libJar := android.OutputFileForModule(ctx, libModule, "")
                ctx.InstallFile(installPath, lib+".jar", libJar)
        }'''

new = '''        for _, lib := range r.ravenwoodLibgroupProperties.Libs {
                libModule := ctx.GetDirectDepWithTag(lib, ravenwoodLibContentTag)
                if libModule == nil {
                        continue
                }
                libJar := android.OutputFileForModule(ctx, libModule, "")
                ctx.InstallFile(installPath, lib+".jar", libJar)
        }'''

if old in content:
    content = content.replace(old, new)
    with open(fp, 'w') as f:
        f.write(content)
    print("OK: added nil check for libModule in ravenwood.go")
else:
    print("Pattern not found")
