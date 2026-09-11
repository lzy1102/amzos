#!/bin/bash
set -e
echo "=== Fix 1: PlayIntegritySpoofHook 移入 core 侧（同包名）==="
SRC=/root/aosp/frameworks/base/services/core/java/com/android/server/spoof/PlayIntegritySpoofHook.java
DSTD=/root/aosp/frameworks/base/core/java/android/server/spoof
mkdir -p "$DSTD"
mv "$SRC" "$DSTD/PlayIntegritySpoofHook.java"
echo "moved to $DSTD/"
echo "--- 残留 services 依赖检查 ---"
grep -n "com\.android\.server\." "$DSTD/PlayIntegritySpoofHook.java" | grep -v "package\|spoof" | head -3 || echo "(干净)"
echo "=== Fix 2: SystemSensorManager 补 IBinder import ==="
SM=/root/aosp/frameworks/base/core/java/android/hardware/SystemSensorManager.java
grep -q "^import android\.os\.IBinder;" "$SM" || sed -i "s|^import android\.os\.Handler;|import android.os.Handler;\nimport android.os.IBinder;|" "$SM"
grep -n "import android.os.IBinder" "$SM"
echo "=== 重启构建 aospr27 ==="
cd /root/aosp
systemctl stop aospr26 2>/dev/null || true
systemctl reset-failed aospr26 2>/dev/null || true
pkill -9 -f "[s]oong_ui" 2>/dev/null || true
sleep 1
rm -f out/.lock
systemd-run --collect --unit=aospr27 --setenv=PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin bash /root/auto_build_loop.sh
sleep 5
echo "svc=$(systemctl is-active aospr27 2>/dev/null)"
date "+%T"
