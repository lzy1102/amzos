#!/usr/bin/env python3
"""Add vndk_use_version to both aidl_interface modules."""

fp = '/root/aosp/frameworks/base/media/Android.bp'
with open(fp) as f:
    content = f.read()

# Add vndk_use_version: "3" after frozen: false for audio.common.types
content = content.replace(
    '    frozen: false,\n    backend: {\n        cpp: {\n            min_sdk_version: "29",',
    '    frozen: false,\n    vndk_use_version: "3",\n    backend: {\n        cpp: {\n            min_sdk_version: "29",'
)

# Add vndk_use_version: "2" after frozen: false for soundtrigger.types
content = content.replace(
    '    frozen: false,\n    backend: {\n        cpp: {\n            enabled: true,\n        },\n        java: {\n            sdk_version: "module_current",\n        },\n        ndk: {\n            vndk: {\n                enabled: true,\n            },\n        },\n    },\n    imports: [',
    '    frozen: false,\n    vndk_use_version: "2",\n    backend: {\n        cpp: {\n            enabled: true,\n        },\n        java: {\n            sdk_version: "module_current",\n        },\n        ndk: {\n            vndk: {\n                enabled: true,\n            },\n        },\n    },\n    imports: ['
)

with open(fp, 'w') as f:
    f.write(content)

# Verify
import re
for m in re.finditer(r'(name:|frozen:|vndk_use_version:)\s*[^,\n]*', content):
    print(m.group(0).strip())

print("\nOK: vndk_use_version added")
