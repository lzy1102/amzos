#!/usr/bin/env python3
"""Fix compatibility.mk v2: filter out ALL root-level paths (not just /lib/).
Root-level paths like /lib/, /lib64/, /usr/ etc. are caused by undefined
COMPATIBILITY_TESTCASES_OUT_* variables."""

FILE = '/root/aosp/build/make/core/tasks/tools/compatibility.mk'

with open(FILE, 'r') as f:
    content = f.read()

# Replace the old filter with a more comprehensive one
old = '# Filter out entries with invalid destination paths (e.g., /lib/xxx caused by undefined COMPATIBILITY_TESTCASES_OUT)\n_host_shared_libs_filtered := $(foreach p,$(COMPATIBILITY.$(test_suite_name).HOST_SHARED_LIBRARY.FILES),$(if $(filter-out /lib/%,$(call word-colon,2,$(p))),$(p)))'

new = '# Filter out entries with invalid destination paths (e.g., /lib/xxx, /lib64/xxx caused by undefined COMPATIBILITY_TESTCASES_OUT)\n_host_shared_libs_filtered := $(foreach p,$(COMPATIBILITY.$(test_suite_name).HOST_SHARED_LIBRARY.FILES),$(if $(filter /%,$(call word-colon,2,$(p))),,$(p)))'

if old in content:
    content = content.replace(old, new)
    with open(FILE, 'w') as f:
        f.write(content)
    print("Updated filter to catch all root-level paths")
else:
    print("Old filter pattern not found")
