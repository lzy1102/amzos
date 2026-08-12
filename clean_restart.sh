#!/bin/bash
# Clean temp dir and restart build
cd /root/aosp

echo "=== Cleaning out/soong/.temp ==="
rm -rf out/soong/.temp 2>&1
echo "=== Cleaning out directory completely ==="
rm -rf out 2>&1
echo "=== Out dir status ==="
ls -la out 2>&1 | head -3

echo ""
echo "=== Restarting build ==="
rm -f /root/build_auto.log
nohup python3 /root/auto_fix_build.py > /root/auto_fix_build_stdout.log 2>&1 &
BUILD_PID=$!
echo "$BUILD_PID" > /root/build.pid
echo "BUILD PID: $BUILD_PID"
sleep 30
echo "=== STDOUT TAIL ==="
tail -15 /root/auto_fix_build_stdout.log 2>/dev/null
echo "=== PROCESS ==="
ps -p $BUILD_PID -o pid,etime,cmd 2>/dev/null
