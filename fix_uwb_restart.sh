#!/bin/bash
cd /root/aosp
# Change com.android.uwb min_sdk_version from 30 to 33
sed -i 's/min_sdk_version: "30"/min_sdk_version: "33"/' packages/modules/Uwb/apex/Android.bp
echo "=== After fix ==="
grep 'min_sdk_version' packages/modules/Uwb/apex/Android.bp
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
