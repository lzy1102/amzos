#!/usr/bin/env python3
"""Disable com.android.appsearch-bootclasspath-fragment."""

fp = '/root/aosp/packages/modules/AppSearch/Android.bp'
with open(fp) as f:
    content = f.read()

old = '''bootclasspath_fragment {
    name: "com.android.appsearch-bootclasspath-fragment",
    contents: ["framework-appsearch"],'''

new = '''bootclasspath_fragment {
    name: "com.android.appsearch-bootclasspath-fragment",
    contents: ["framework-appsearch"],
    enabled: false,'''

if old in content:
    content = content.replace(old, new, 1)
    with open(fp, 'w') as f:
        f.write(content)
    print("OK: disabled com.android.appsearch-bootclasspath-fragment")
else:
    print("Pattern not found")
