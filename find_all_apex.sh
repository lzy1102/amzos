#!/bin/bash
# Stop auto_fix and fix all apex modules min_sdk_version to 33
pkill -9 -f auto_fix_build.py 2>/dev/null
sleep 3

cd /root/aosp

echo "=== Find com.android.uwb apex ==="
grep -rn 'name: "com.android.uwb"' --include='*.bp' . 2>/dev/null | head -5

echo ""
echo "=== Find ALL apex modules with min_sdk_version (any value) ==="
# Find all .bp files with apex blocks containing min_sdk_version
find . -name '*.bp' -exec grep -l 'apex {' {} \; 2>/dev/null | while read f; do
    # Check if file has min_sdk_version
    if grep -q 'min_sdk_version:' "$f"; then
        # Get module names with their min_sdk_version
        grep -B5 'min_sdk_version:' "$f" 2>/dev/null | grep 'name:' | head -3
        echo "  FILE: $f"
        grep 'min_sdk_version:' "$f" 2>/dev/null
        echo "---"
    fi
done | head -80
