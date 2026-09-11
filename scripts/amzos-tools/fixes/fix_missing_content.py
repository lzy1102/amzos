#!/usr/bin/env python3
"""
Disable modules that have missing content due to sparse checkout.
1. framework-tethering-jarjar-rules: disable by commenting out
2. com.android.media-bootclasspath-fragment: disable
"""
import os
import re

# Fix 1: Disable framework-tethering-jarjar-rules
fp1 = '/root/aosp/packages/modules/Connectivity/Tethering/common/TetheringLib/Android.bp'
with open(fp1) as f:
    content1 = f.read()

# Find the genrule or java_genrule block and disable it
# Add enabled: false to the module
old1 = '    out: ["framework_tethering_jarjar_rules.txt"],'
new1 = '    out: ["framework_tethering_jarjar_rules.txt"],\n    enabled: false,'

if old1 in content1 and 'enabled: false' not in content1.split(old1)[1][:50]:
    content1 = content1.replace(old1, new1, 1)
    with open(fp1, 'w') as f:
        f.write(content1)
    print("OK: disabled framework-tethering-jarjar-rules")
else:
    print("SKIP: {} - pattern not found or already disabled".format(fp1))

# Fix 2: Disable com.android.media-bootclasspath-fragment
fp2 = '/root/aosp/frameworks/av/apex/Android.bp'
with open(fp2) as f:
    content2 = f.read()

# Find the bootclasspath_fragment block and add enabled: false
old2 = 'bootclasspath_fragment {\n    name: "com.android.media-bootclasspath-fragment",'
new2 = 'bootclasspath_fragment {\n    name: "com.android.media-bootclasspath-fragment",\n    enabled: false,'

if old2 in content2 and 'enabled: false' not in content2.split(old2)[1][:80]:
    content2 = content2.replace(old2, new2, 1)
    with open(fp2, 'w') as f:
        f.write(content2)
    print("OK: disabled com.android.media-bootclasspath-fragment")
else:
    print("SKIP: {} - pattern not found or already disabled".format(fp2))
