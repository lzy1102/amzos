#!/bin/bash
# Stop auto_fix and find/fix com.android.uwb
pkill -9 -f auto_fix_build.py 2>/dev/null
sleep 3

cd /root/aosp

echo "=== Find com.android.uwb apex ==="
# Use locate or find with limited depth
find . -maxdepth 5 -name '*.bp' -exec grep -l 'com.android.uwb' {} \; 2>/dev/null | head -10

echo ""
echo "=== Find uwb apex file ==="
find . -path '*uwb*' -name 'Android.bp' 2>/dev/null | head -10
