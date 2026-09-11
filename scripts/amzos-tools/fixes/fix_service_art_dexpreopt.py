#!/usr/bin/env python3
"""Fix service-art dexpreopt duplicate: remove com.android.art.debug from apex_available.
The com.android.art and com.android.art.debug variants both generate the same dexpreopt
module name (service-art-dexpreopt-x86_64-apex@com.android.art@...), causing a conflict.
Removing com.android.art.debug from apex_available avoids the duplicate."""

BP_FILE = '/root/aosp/art/libartservice/service/Android.bp'

with open(BP_FILE, 'r') as f:
    content = f.read()

# Find the service-art java_sdk_library block and remove com.android.art.debug from apex_available
old = '''java_sdk_library {
    // This target is named 'service-art' to conform to the naming conventions
    // for JAR files in the System Server.
    name: "service-art",
    unsafe_ignore_missing_latest_api: true,
    defaults: [
        "service-art-defaults",
        "framework-system-server-module-optimize-defaults",
    ],
    permitted_packages: ["com.android.server.art"],
    dex_preopt: {
        profile: "art-profile",
    },
    visibility: [
        "//art:__subpackages__",
        "//frameworks/base/services/core",
        "//frameworks/base/api",
    ],
    apex_available: [
        "com.android.art",
        "com.android.art.debug",
    ],
    jarjar_rules: "jarjar-rules.txt",
    optimize: {
        proguard_flags_files: ["proguard.flags"],
    },
}'''

new = '''java_sdk_library {
    // This target is named 'service-art' to conform to the naming conventions
    // for JAR files in the System Server.
    name: "service-art",
    unsafe_ignore_missing_latest_api: true,
    defaults: [
        "service-art-defaults",
        "framework-system-server-module-optimize-defaults",
    ],
    permitted_packages: ["com.android.server.art"],
    dex_preopt: {
        profile: "art-profile",
    },
    visibility: [
        "//art:__subpackages__",
        "//frameworks/base/services/core",
        "//frameworks/base/api",
    ],
    apex_available: [
        "com.android.art",
    ],
    jarjar_rules: "jarjar-rules.txt",
    optimize: {
        proguard_flags_files: ["proguard.flags"],
    },
}'''

if old in content:
    content = content.replace(old, new)
    with open(BP_FILE, 'w') as f:
        f.write(content)
    print(f'Fixed service-art apex_available in {BP_FILE}')
elif '"com.android.art.debug"' not in content.split('name: "service-art"')[1].split('}')[0] if 'name: "service-art"' in content else True:
    print(f'service-art already fixed (no com.android.art.debug in apex_available)')
else:
    print(f'WARNING: Could not find service-art block to fix')
