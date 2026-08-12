#!/usr/bin/env python3
"""Fix ZygiskSpoof Android.bp: replace deprecated include_dirs with header_libs."""
import re

fp = '/root/aosp/packages/modules/ZygiskSpoof/Android.bp'
with open(fp) as f:
    content = f.read()

# Remove the entire include_dirs block and replace with header_libs
# Also remove frameworks/base/core/jni/include (android/log.h comes from liblog)
old_include = '''    include_dirs: [
        "frameworks/base/core/jni/include",   // android/log.h, JNI helper
        "libnativehelper/include_jni",         // JNI headers
    ],'''

new_header = '''    header_libs: [
        "jni_headers",
    ],'''

if old_include in content:
    content = content.replace(old_include, new_header)
    with open(fp, 'w') as f:
        f.write(content)
    print('OK: replaced include_dirs with header_libs ["jni_headers"]')
else:
    print('Pattern not found, checking current state...')
    m = re.search(r'include_dirs:\s*\[[^\]]*\]', content)
    print('Current include_dirs:', m.group(0) if m else 'NONE')
    m2 = re.search(r'header_libs:\s*\[[^\]]*\]', content)
    print('Current header_libs:', m2.group(0) if m2 else 'NONE')
