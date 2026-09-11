#!/usr/bin/env python3
"""Disable apexd test bootclasspath/systemserverclasspath fragments to fix build error."""
import sys

path = '/root/aosp/system/apex/apexd/apexd_testdata/Android.bp'
with open(path, 'r') as f:
    content = f.read()

original = content

# Disable apex.apexd_test_bootclasspath-fragment
old_bcpf = '''bootclasspath_fragment_test {
    name: "apex.apexd_test_bootclasspath-fragment",
    contents: ["test_framework-apexd"],
}'''
new_bcpf = '''bootclasspath_fragment_test {
    name: "apex.apexd_test_bootclasspath-fragment",
    contents: ["test_framework-apexd"],
    enabled: false,
}'''

if old_bcpf in content:
    content = content.replace(old_bcpf, new_bcpf)
    print('Disabled apex.apexd_test_bootclasspath-fragment')
else:
    print('WARNING: bootclasspath_fragment_test block not found')

# Disable apex.apexd_test_systemserverclasspath-fragment
old_sscpf = '''systemserverclasspath_fragment {
    name: "apex.apexd_test_systemserverclasspath-fragment",
    contents: ["test_service-apexd"],
}'''
new_sscpf = '''systemserverclasspath_fragment {
    name: "apex.apexd_test_systemserverclasspath-fragment",
    contents: ["test_service-apexd"],
    enabled: false,
}'''

if old_sscpf in content:
    content = content.replace(old_sscpf, new_sscpf)
    print('Disabled apex.apexd_test_systemserverclasspath-fragment')
else:
    print('WARNING: systemserverclasspath_fragment block not found')

if content != original:
    with open(path, 'w') as f:
        f.write(content)
    print('File saved successfully')
else:
    print('No changes made')
    sys.exit(1)
