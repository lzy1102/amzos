#!/usr/bin/env python3
"""
Find all aconfig_declarations referenced by java_aconfig_library modules
that are NOT defined anywhere in the source. Create stub definitions for them.
"""
import os
import re
import subprocess

AOSP_ROOT = "/root/aosp"

# Step 1: Find all referenced aconfig_declarations names
cmd = "grep -rn 'aconfig_declarations:' {} --include='*.bp' 2>/dev/null | grep -v '.git'".format(AOSP_ROOT)
result = subprocess.run(["bash", "-c", cmd], capture_output=True, text=True)

referenced = set()
for line in result.stdout.strip().split('\n'):
    if not line:
        continue
    # Match: aconfig_declarations: "name"
    m = re.search(r'aconfig_declarations:\s*"([^"]+)"', line)
    if m:
        referenced.add(m.group(1))

print("Referenced aconfig_declarations: {} unique names".format(len(referenced)))

# Step 2: Find all defined aconfig_declarations module names
cmd2 = "grep -rn 'name:.*\"[^\"]*\"' {} --include='*.bp' 2>/dev/null | grep -v '.git'".format(AOSP_ROOT)
result2 = subprocess.run(["bash", "-c", cmd2], capture_output=True, text=True)

defined = set()
for line in result2.stdout.strip().split('\n'):
    if not line:
        continue
    m = re.search(r'name:\s*"([^"]+)"', line)
    if m:
        defined.add(m.group(1))

print("Defined modules: {} total".format(len(defined)))

# Step 3: Find missing aconfig_declarations
missing = referenced - defined
print("Missing aconfig_declarations: {}".format(len(missing)))
for name in sorted(missing):
    print("  - {}".format(name))

# Step 4: Create stub definitions for missing ones
if missing:
    stub_file = os.path.join(AOSP_ROOT, "build/soong/stub_defaults/aconfig_stubs.bp")
    stubs = ["// Auto-generated stub definitions for missing aconfig_declarations\n"]

    for name in sorted(missing):
        # Generate a package name from the module name
        pkg = "com.android.stub." + name.replace("-", ".").replace("_", ".")
        stubs.append("""
aconfig_declarations {{
    name: "{name}",
    package: "{pkg}",
    srcs: ["{name}.aconfig"],
}}
""".format(name=name, pkg=pkg))

    # Also create dummy .aconfig files
    stubs_dir = os.path.join(AOSP_ROOT, "build/soong/stub_defaults")
    for name in sorted(missing):
        aconfig_file = os.path.join(stubs_dir, name + ".aconfig")
        with open(aconfig_file, 'w') as f:
            f.write("package: \"{}\"\n\nflag {{\n    name: \"stub_flag\"\n    namespace: \"stub\"\n    description: \"stub flag for missing aconfig declaration\"\n    bug: \"\"\n}}\n".format(pkg))

    with open(stub_file, 'w') as f:
        f.write('\n'.join(stubs))

    print("\nCreated stub definitions in: {}".format(stub_file))
    print("Created {} .aconfig files".format(len(missing)))

print("\n=== DONE ===")
