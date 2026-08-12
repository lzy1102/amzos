#!/bin/bash
# Remove stale lock and restart build
pkill -9 -f auto_fix_build.py 2>/dev/null
pkill -9 -f soong_ui 2>/dev/null
pkill -9 -f ninja 2>/dev/null
sleep 5

cd /root/aosp
echo "=== Remove lock ==="
rm -f out/.lock 2>&1
ls -la out/.lock 2>&1

echo ""
echo "=== Restart build ==="
rm -f /root/build_auto.log
nohup python3 /root/auto_fix_build.py > /root/auto_fix_build_stdout.log 2>&1 &
BUILD_PID=$!
echo "$BUILD_PID" > /root/build.pid
echo "BUILD PID: $BUILD_PID"
sleep 30
tail -15 /root/auto_fix_build_stdout.log 2>/dev/null
ps -p $BUILD_PID -o pid,etime,cmd 2>/dev/null
