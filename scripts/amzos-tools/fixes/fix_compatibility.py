#!/usr/bin/env python3
"""Fix compatibility.mk: skip host_shared_libs entries with invalid destination paths.
When COMPATIBILITY_TESTCASES_OUT_* is undefined (e.g., for vts/tvts suites),
the destination path becomes /lib/libbase.so (root-level), causing 'writing to
readonly directory' errors."""

FILE = '/root/aosp/build/make/core/tasks/tools/compatibility.mk'

with open(FILE, 'r') as f:
    content = f.read()

# Fix 1: Filter out entries with invalid destination paths in host_shared_libs
old = 'host_shared_libs := $(call copy-many-files, $(COMPATIBILITY.$(test_suite_name).HOST_SHARED_LIBRARY.FILES))'

new = '''# Filter out entries with invalid destination paths (e.g., /lib/xxx caused by undefined COMPATIBILITY_TESTCASES_OUT)
_host_shared_libs_filtered := $(foreach p,$(COMPATIBILITY.$(test_suite_name).HOST_SHARED_LIBRARY.FILES),$(if $(filter-out /lib/%,$(call word-colon,2,$(p))),$(p)))
host_shared_libs := $(call copy-many-files, $(_host_shared_libs_filtered))'''

if old in content:
    content = content.replace(old, new)
    print("Patched compatibility.mk: filter invalid host_shared_libs paths")
else:
    print("Pattern not found in compatibility.mk (may already be patched)")

# Also fix the foreach loop that references the unfiltered variable
old2 = '''  $(foreach p,$(COMPATIBILITY.$(test_suite_name).HOST_SHARED_LIBRARY.FILES),\\'''
new2 = '''  $(foreach p,$(_host_shared_libs_filtered),\\'''

if old2 in content:
    content = content.replace(old2, new2)
    print("Patched compatibility.mk: use filtered variable in foreach loop")
else:
    print("Foreach pattern not found (may already be patched)")

with open(FILE, 'w') as f:
    f.write(content)

print("Fix complete")
