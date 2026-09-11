#!/usr/bin/env python3
"""Check which directories exist in the remote gitiles."""
import urllib.request

BASE = "https://aosp.tuna.tsinghua.edu.cn/platform/frameworks/base/+/refs/heads/android14-d2-release"

PATHS = [
    "media/aidl/android/media/",
    "media/aidl/android/media/audio/",
    "media/aidl/android/media/audio/common/",
    "media/aidl/android/media/soundtrigger/",
]

for path in PATHS:
    url = f"{BASE}/{path}"
    try:
        req = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0"})
        resp = urllib.request.urlopen(req, timeout=30)
        content = resp.read().decode("utf-8", errors="replace")
        # Extract file/dir names from the HTML
        import re
        links = re.findall(r'/media/aidl/android/media/[^"]+', content)
        unique = sorted(set(l.split('/')[-1] for l in links if l.split('/')[-1]))
        print(f"OK ({resp.status}): {path}")
        for item in unique:
            if item and item not in ('..', '.'):
                print(f"  - {item}")
    except Exception as e:
        print(f"FAIL: {path} -> {e}")
