#!/bin/bash
# Stop auto_fix_build and fix CellBroadcastServiceModule min_sdk_version
pkill -9 -f auto_fix_build.py 2>/dev/null
sleep 3

cd /root/aosp
echo "=== Before fix ==="
grep -n 'min_sdk_version' packages/modules/CellBroadcastService/Android.bp

# Change CellBroadcastServiceModule min_sdk_version from 29 to 30
sed -i '/name: "CellBroadcastServiceModule"/,/}/{ s/min_sdk_version: "29"/min_sdk_version: "30"/; }' packages/modules/CellBroadcastService/Android.bp

echo ""
echo "=== After fix ==="
grep -n 'min_sdk_version' packages/modules/CellBroadcastService/Android.bp
