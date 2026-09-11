import re

fp = '/root/aosp/packages/modules/Connectivity/framework-t/Sources.bp'
with open(fp) as f:
    content = f.read()

old = 'visibility: ["//packages/modules/Connectivity:__subpackages__"],'
new = 'visibility: [\n        "//packages/modules/Connectivity:__subpackages__",\n        "//frameworks/base/api",\n    ],'

if old in content:
    content = content.replace(old, new)
    with open(fp, 'w') as f:
        f.write(content)
    print('OK: visibility updated to include //frameworks/base/api')
else:
    if '//frameworks/base/api' in content:
        print('Already fixed: //frameworks/base/api present')
    else:
        m = re.search(r'visibility:\s*\[[^\]]*\]', content)
        print('Pattern not found. Current visibility:', m.group(0) if m else 'NONE')
