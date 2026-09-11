#!/bin/bash
cd /root/aosp
rm -f /root/build_auto.log
nohup python3 /root/auto_fix_build.py > /root/auto_fix_build_stdout.log 2>&1 &
BUILD_PID=$!
echo "$BUILD_PID" > /root/build.pid
echo "BUILD PID: $BUILD_PID"
sleep 30
echo "=== STDOUT TAIL ==="
tail -25 /root/auto_fix_build_stdout.log 2>/dev/null
echo "=== PROCESS CHECK ==="
ps -p $BUILD_PID -o pid,etime,cmd 2>/dev/null
