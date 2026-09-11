#!/usr/bin/env python3
"""Fix device-tests.mk and automotive-tests.mk: filter out root-level paths."""

fixes = [
    (
        '/root/aosp/build/make/core/tasks/device-tests.mk',
        'my_host_shared_lib_for_device_tests := $(call copy-many-files,$(COMPATIBILITY.device-tests.HOST_SHARED_LIBRARY.FILES))',
        'my_host_shared_lib_for_device_tests := $(call copy-many-files,$(foreach p,$(COMPATIBILITY.device-tests.HOST_SHARED_LIBRARY.FILES),$(if $(filter /%,$(call word-colon,2,$(p))),,$(p))))'
    ),
    (
        '/root/aosp/build/make/core/tasks/automotive-tests.mk',
        'my_host_shared_lib_for_automotive_tests := $(call copy-many-files,$(COMPATIBILITY.automotive-tests.HOST_SHARED_LIBRARY.FILES))',
        'my_host_shared_lib_for_automotive_tests := $(call copy-many-files,$(foreach p,$(COMPATIBILITY.automotive-tests.HOST_SHARED_LIBRARY.FILES),$(if $(filter /%,$(call word-colon,2,$(p))),,$(p))))'
    ),
]

for FILE, old, new in fixes:
    with open(FILE, 'r') as f:
        content = f.read()

    if old in content:
        content = content.replace(old, new)
        with open(FILE, 'w') as f:
            f.write(content)
        print(f"Fixed {FILE}")
    else:
        print(f"Pattern not found in {FILE}")

print("Done")
