#!/bin/bash
cd /root/aosp
source build/envsetup.sh > /tmp/envsetup.log 2>&1
echo "=== LUNCH aosp_x86_64-ap2a-userdebug ==="
lunch aosp_x86_64-ap2a-userdebug > /tmp/lunch.log 2>&1
echo "=== lunch exit: $? ==="
tail -15 /tmp/lunch.log
