#!/bin/bash
# Start AOSP build with auto-fix
set -x

cd /root/aosp

# Clean previous build output
rm -rf /root/aosp/out
echo "=== Cleaned out directory ==="

# Kill any stale build processes
pkill -9 -f auto_fix_build.py 2>/dev/null
sleep 2

# Run auto_fix_build.py in background (it sources envsetup + lunch internally)
echo "=== Starting auto_fix_build.py ==="
nohup python3 /root/auto_fix_build.py > /root/auto_fix_build_stdout.log 2>&1 &
BUILD_PID=$!
echo "Build PID: $BUILD_PID"
echo "$BUILD_PID" > /root/build.pid

sleep 15
echo "=== build_auto.log tail ==="
tail -20 /root/build_auto.log 2>/dev/null
echo "=== process check ==="
ps -p $BUILD_PID -o pid,cmd 2>/dev/null
