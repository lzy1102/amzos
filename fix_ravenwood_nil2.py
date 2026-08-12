#!/usr/bin/env python3
"""Fix nil pointer in ravenwood.go - add nil check for libModule."""

fp = '/root/aosp/build/soong/java/ravenwood.go'
with open(fp) as f:
    content = f.read()

old = '\tfor _, lib := range r.ravenwoodLibgroupProperties.Libs {\n\t\tlibModule := ctx.GetDirectDepWithTag(lib, ravenwoodLibContentTag)\n\t\tlibJar := android.OutputFileForModule(ctx, libModule, "")\n\t\tctx.InstallFile(installPath, lib+".jar", libJar)\n\t}'

new = '\tfor _, lib := range r.ravenwoodLibgroupProperties.Libs {\n\t\tlibModule := ctx.GetDirectDepWithTag(lib, ravenwoodLibContentTag)\n\t\tif libModule == nil {\n\t\t\tcontinue\n\t\t}\n\t\tlibJar := android.OutputFileForModule(ctx, libModule, "")\n\t\tctx.InstallFile(installPath, lib+".jar", libJar)\n\t}'

if old in content:
    content = content.replace(old, new)
    with open(fp, 'w') as f:
        f.write(content)
    print("OK: added nil check for libModule in ravenwood.go")
else:
    print("Pattern not found")
    # Show what's around
    idx = content.find('GetDirectDepWithTag(lib, ravenwoodLibContentTag)')
    if idx != -1:
        print("Context:")
        print(repr(content[max(0,idx-100):idx+200]))
