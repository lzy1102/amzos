#!/bin/bash
echo "=== ISpoofManager.aidl 完整内容 ==="
cat /root/aosp/frameworks/base/core/java/android/spoof/ISpoofManager.aidl
echo "=== 创建 parcelable 声明文件 ==="
cat > /root/aosp/frameworks/base/core/java/android/spoof/SpoofConfig.aidl <<'AIDLEOF'
package android.spoof;
parcelable SpoofConfig;
AIDLEOF
cat > /root/aosp/frameworks/base/core/java/android/spoof/SensorFrame.aidl <<'AIDLEOF'
package android.spoof;
parcelable SensorFrame;
AIDLEOF
ls -la /root/aosp/frameworks/base/core/java/android/spoof/*.aidl
echo "=== 重启构建 aospr10 ==="
cd /root/aosp
systemctl stop aospr9 2>/dev/null || true
systemctl reset-failed aospr9 2>/dev/null || true
pkill -9 -f "[s]oong_ui" 2>/dev/null || true
sleep 1
rm -f out/.lock
systemd-run --collect --unit=aospr10 --setenv=PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin bash /root/auto_build_loop.sh
sleep 5
echo "svc=$(systemctl is-active aospr10 2>/dev/null)"
date "+%T"
