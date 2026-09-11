#!/usr/bin/env python3
"""Fetch missing AIDL files for android.media.audio.common.types and
android.media.soundtrigger.types from the remote gitiles interface.

These AIDL files exist in the android14-d2-release branch but are missing
from the android-14.0.0_r73 tag due to a sparse-checkout exclusion.
"""
import base64
import os
import re
import sys
import urllib.request

BASE_URL = (
    "https://aosp.tuna.tsinghua.edu.cn/platform/frameworks/base/+/"
    "refs/heads/android14-d2-release"
)
DEST_ROOT = "/root/aosp/frameworks/base"

# Directories to fetch
DIRS = [
    "media/aidl/android/media/audio/common",
    "media/aidl/android/media/soundtrigger",
]

# File extensions to download
EXTS = (".aidl", "Android.bp", "OWNERS")


def fetch_url(url: str) -> bytes:
    """Fetch URL content with retries."""
    req = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0"})
    return urllib.request.urlopen(req, timeout=30).read()


def list_dir(path: str) -> list:
    """List files/dirs in a gitiles directory."""
    url = f"{BASE_URL}/{path}"
    print(f"  listing: {path}")
    content = fetch_url(url).decode("utf-8", errors="replace")

    items = []
    # Gitiles renders links like href="/platform/frameworks/base/+/ref/path"
    pattern = re.compile(
        r'href="/platform/frameworks/base/\+/[^/]+/([^"]+)"'
    )
    for match in pattern.finditer(content):
        item = match.group(1)
        if item not in ("..", ".", "+"):
            items.append(item)
    return list(set(items))


def download_file(remote_path: str, local_path: str) -> bool:
    """Download a single file via gitiles TEXT format (base64)."""
    url = f"{BASE_URL}/{remote_path}?format=TEXT"
    print(f"  downloading: {remote_path}")
    try:
        raw = fetch_url(url)
        content = base64.b64decode(raw)
        os.makedirs(os.path.dirname(local_path), exist_ok=True)
        with open(local_path, "wb") as f:
            f.write(content)
        print(f"    saved: {local_path} ({len(content)} bytes)")
        return True
    except Exception as e:
        print(f"    FAILED: {e}")
        return False


def main():
    total = 0
    for dir_path in DIRS:
        print(f"\n=== Fetching directory: {dir_path} ===")
        items = list_dir(dir_path)
        if not items:
            print(f"  no items found in {dir_path}")
            continue

        for item in items:
            remote = f"{dir_path}/{item}"
            local = os.path.join(DEST_ROOT, remote)

            # Check if it's a file we want
            if item.endswith(".aidl") or item in ("Android.bp", "OWNERS"):
                if download_file(remote, local):
                    total += 1
            elif "." not in item:
                # It's a subdirectory, recurse
                print(f"  entering subdir: {item}")
                sub_items = list_dir(remote)
                for sub in sub_items:
                    sub_remote = f"{remote}/{sub}"
                    sub_local = os.path.join(DEST_ROOT, sub_remote)
                    if sub.endswith(".aidl") or sub in ("Android.bp", "OWNERS"):
                        if download_file(sub_remote, sub_local):
                            total += 1

    print(f"\n=== Done: {total} files downloaded ===")
    return 0 if total > 0 else 1


if __name__ == "__main__":
    sys.exit(main())
