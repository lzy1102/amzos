#!/usr/bin/env python3
"""Disable com.android.appsearch-systemserverclasspath-fragment."""

fp = '/root/aosp/packages/modules/AppSearch/Android.bp'
with open(fp) as f:
    content = f.read()

old = '''systemserverclasspath_fragment {
    name: "com.android.appsearch-systemserverclasspath-fragment",
    contents: ["service-appsearch"],
    apex_available: ["com.android.appsearch"],
}'''

new = '''systemserverclasspath_fragment {
    name: "com.android.appsearch-systemserverclasspath-fragment",
    contents: ["service-appsearch"],
    apex_available: ["com.android.appsearch"],
    enabled: false,
}'''

if old in content:
    content = content.replace(old, new, 1)
    with open(fp, 'w') as f:
        f.write(content)
    print("OK: disabled com.android.appsearch-systemserverclasspath-fragment")
else:
    print("Pattern not found")
