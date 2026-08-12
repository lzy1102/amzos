#!/bin/bash
cd /root/aosp
echo "=== Find com.android.uwb ==="
grep -rln 'name: "com.android.uwb' --include='*.bp' . 2>/dev/null | head -5
echo ""
echo "=== Find all apex with min_sdk_version 30 ==="
grep -rln 'min_sdk_version: "30"' --include='*.bp' packages modules frameworks external system 2>/dev/null | head -20
echo ""
echo "=== List all apex module min_sdk_version ==="
for f in $(grep -rln 'min_sdk_version: "30"' --include='*.bp' packages modules frameworks/av external 2>/dev/null | head -20); do
    echo "FILE: $f"
    grep -B3 'min_sdk_version: "30"' "$f" 2>/dev/null | grep 'name:' | head -2
done
