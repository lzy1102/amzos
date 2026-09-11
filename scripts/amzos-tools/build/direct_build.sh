#!/bin/bash
# Direct build without Python timeout - run m directly in background
cd /root/aosp

# Clean any stale processes
pkill -9 -f auto_fix_build.py 2>/dev/null
pkill -9 -f soong_ui 2>/dev/null
pkill -9 -f ninja 2>/dev/null
sleep 3

# Remove stale lock
rm -f out/.lock 2>/dev/null

# Run build directly with nohup (no timeout) - source and lunch inside
echo "=== Starting direct build ==="
nohup bash -c 'cd /root/aosp && source build/envsetup.sh && lunch aosp_x86_64-ap2a-userdebug && ALLOW_MISSING_DEPENDENCIES=true DISABLE_DEXPREOPT_CHECK=true m -j12' > /root/build_direct.log 2>&1 &
BUILD_PID=$!
echo "$BUILD_PID" > /root/build.pid
echo "BUILD PID: $BUILD_PID"

sleep 30
echo "=== BUILD LOG TAIL ==="
tail -20 /root/build_direct.log 2>/dev/null
echo "=== PROCESS CHECK ==="
ps -p $BUILD_PID -o pid,etime,cmd 2>/dev/null
