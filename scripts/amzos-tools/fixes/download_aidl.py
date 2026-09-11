#!/usr/bin/env python3
"""Download missing AIDL files from Android 13 (android-13.0.0_r1) on GitHub.

These files existed in frameworks/base/media/aidl/ in Android 13 but are
missing from android-14.0.0_r73, causing soong bootstrap failures because
multiple modules reference android.media.audio.common.types and
android.media.soundtrigger.types aidl_interfaces.
"""
import json
import os
import urllib.request

GITHUB_API = "https://api.github.com/repos/aosp-mirror/platform_frameworks_base"
RAW_BASE = "https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android-13.0.0_r1"
REF = "android-13.0.0_r1"
DEST = "/root/aosp/frameworks/base"

DIRS = [
    "media/aidl/android/media/audio/common",
    "media/aidl/android/media/soundtrigger",
]


def api_get(path: str) -> list:
    """Get directory listing from GitHub API."""
    url = f"{GITHUB_API}/contents/{path}?ref={REF}"
    req = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0", "Accept": "application/vnd.github.v3+json"})
    with urllib.request.urlopen(req, timeout=30) as resp:
        return json.loads(resp.read().decode("utf-8"))


def download_file(remote_path: str, local_path: str) -> bool:
    """Download a single file from raw.githubusercontent.com."""
    url = f"{RAW_BASE}/{remote_path}"
    req = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0"})
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            content = resp.read()
        os.makedirs(os.path.dirname(local_path), exist_ok=True)
        with open(local_path, "wb") as f:
            f.write(content)
        print(f"  OK: {remote_path} ({len(content)} bytes)")
        return True
    except Exception as e:
        print(f"  FAIL: {remote_path} -> {e}")
        return False


def main():
    total = 0
    for dir_path in DIRS:
        print(f"\n=== {dir_path} ===")
        try:
            items = api_get(dir_path)
        except Exception as e:
            print(f"  API error: {e}")
            continue

        for item in items:
            if item["type"] != "file":
                continue
            name = item["name"]
            if not name.endswith(".aidl"):
                continue
            remote = f"{dir_path}/{name}"
            local = os.path.join(DEST, remote)
            if download_file(remote, local):
                total += 1

    # Also download the Android.bp from Android 13 to extract aidl_interface defs
    print("\n=== media/Android.bp (for aidl_interface defs) ===")
    bp_remote = "media/Android.bp"
    bp_local = "/root/media_Android_bp_android13.txt"
    if download_file(bp_remote, bp_local):
        print(f"  saved to {bp_local}")

    # Download aidl_api directory if it exists (frozen versions)
    for aidl_name in ["android.media.audio.common.types", "android.media.soundtrigger.types"]:
        aidl_api_dir = f"frameworks/base/aidl_api/{aidl_name}"
        # This path is relative to repo root, not frameworks/base
        print(f"\n=== aidl_api/{aidl_name} ===")
        try:
            items = api_get(aidl_api_dir)
            for item in items:
                if item["type"] == "file":
                    remote = f"{aidl_api_dir}/{item['name']}"
                    local = os.path.join("/root/aosp", remote)
                    if download_file(remote, local):
                        total += 1
                elif item["type"] == "dir":
                    # Recurse into version dirs
                    sub_dir = f"{aidl_api_dir}/{item['name']}"
                    try:
                        sub_items = api_get(sub_dir)
                        for sub in sub_items:
                            if sub["type"] == "file":
                                remote = f"{sub_dir}/{sub['name']}"
                                local = os.path.join("/root/aosp", remote)
                                if download_file(remote, local):
                                    total += 1
                    except Exception as e:
                        print(f"  sub-dir error: {e}")
        except Exception as e:
            print(f"  (skipped) {e}")

    print(f"\n=== Total: {total} files downloaded ===")
    return 0


if __name__ == "__main__":
    main()
