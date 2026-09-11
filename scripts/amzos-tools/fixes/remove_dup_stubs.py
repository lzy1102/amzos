#!/usr/bin/env python3
"""Remove duplicate hardware module stubs from stub_defaults/Android.bp.

These modules are already defined in hardware/interfaces/audio/aidl/Android.bp,
so the stub definitions in stub_defaults/Android.bp cause "module already
defined" errors during soong bootstrap.
"""
import re
import sys

BP_PATH = "/root/aosp/build/soong/stub_defaults/Android.bp"

# Module names that are already defined in hardware/interfaces and must be
# removed from stub_defaults to avoid duplicate definition errors.
DUP_MODULES = {
    "latest_android_hardware_audio_core_import_interface",
    "latest_android_hardware_audio_core_sounddose_ndk_static",
    "latest_android_hardware_audio_sounddose_ndk_static",
    "latest_android_hardware_audio_common_ndk_shared",
    "latest_android_hardware_audio_core_ndk_shared",
    "latest_android_hardware_audio_core_sounddose_ndk_shared",
    "latest_android_hardware_audio_effect_ndk_shared",
}


def remove_duplicate_blocks(content: str) -> str:
    """Remove cc_defaults blocks whose name matches a duplicate module."""
    pattern = re.compile(
        r'// === Stub: (?P<name>[^\s=]+) ===\s*'
        r'cc_defaults \{\s*'
        r'name: "(?P=name)",\s*'
        r'\}\s*',
        re.MULTILINE,
    )

    def _filter(match):
        name = match.group("name")
        if name in DUP_MODULES:
            print(f"  removed duplicate stub: {name}")
            return ""
        return match.group(0)

    new_content, count = pattern.subn(_filter, content)
    print(f"removed {count} duplicate block(s)")
    return new_content


def main():
    with open(BP_PATH, "r", encoding="utf-8") as f:
        content = f.read()

    lines_before = len(content.splitlines())
    print(f"before: {lines_before} lines")

    new_content = remove_duplicate_blocks(content)

    lines_after = len(new_content.splitlines())
    print(f"after: {lines_after} lines")

    with open(BP_PATH, "w", encoding="utf-8") as f:
        f.write(new_content)

    print("done")


if __name__ == "__main__":
    sys.exit(main())
