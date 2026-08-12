#!/usr/bin/env python3
"""Fix device-tests.mk and automotive-tests.mk: filter out root-level paths."""

files = [
    '/root/aosp/build/make/core/tasks/device-tests.mk',
    '/root/aosp/build/make/core/tasks/automotive-tests.mk',
]

for FILE in files:
    with open(FILE, 'r') as f:
        content = f.read()

    # Add filter to copy-many-files calls
    # Pattern: my_host_shared_lib_for_X := $(call copy-many-files,$(COMPATIBILITY.X.HOST_SHARED_LIBRARY.FILES))
    import re

    pattern = r'(\w+) := \$\(call copy-many-files,\$\(COMPATIBILITY\.(\w+)\.HOST_SHARED_LIBRARY\.FILES\)\)'
    match = re.search(pattern, content)
    if match:
        old = match.group(0)
        var_name = match.group(1)
        suite_name = match.group(2)
        new = f'''{var_name} := $(call copy-many-files,$(foreach p,$(COMPATIBILITY.{suite_name}.HOST_SHARED_LIBRARY.FILES),$(if $(filter /%,$(call word-colon,2,$(p))),,$(p))))'''
        content = content.replace(old, new)
        with open(FILE, 'w') as f:
            f.write(content)
        print(f"Fixed {FILE}")
    else:
        print(f"Pattern not found in {FILE}")

print("Done")
