#!/bin/bash
cd /root/aosp

echo "=== Before fix ==="
for f in art/build/apex/Android.bp external/conscrypt/apex/Android.bp packages/apps/CellBroadcastReceiver/apex/Android.bp; do
    echo "FILE: $f"
    grep -n 'min_sdk_version' "$f" 2>/dev/null
done

echo ""
echo "=== Applying fix (29 -> 30) ==="
for f in art/build/apex/Android.bp external/conscrypt/apex/Android.bp packages/apps/CellBroadcastReceiver/apex/Android.bp; do
    sed -i 's/min_sdk_version: "29"/min_sdk_version: "30"/g' "$f"
    echo "Fixed: $f"
done

echo ""
echo "=== After fix ==="
for f in art/build/apex/Android.bp external/conscrypt/apex/Android.bp packages/apps/CellBroadcastReceiver/apex/Android.bp; do
    echo "FILE: $f"
    grep -n 'min_sdk_version' "$f" 2>/dev/null
done
