#!/bin/bash
set -e
echo "=== 创建缺失的 jarjar-rules.txt（空规则=不重命名，spoof 场景适用）==="
F=/root/aosp/packages/modules/Connectivity/framework/jarjar-rules.txt
[ -f "$F" ] || { touch "$F"; echo "created empty $F"; }
ls -la "$F"
echo "=== 重启构建 aospr23 ==="
cd /root/aosp
systemctl stop aospr22 2>/dev/null || true
systemctl reset-failed aospr22 2>/dev/null || true
pkill -9 -f "[s]oong_ui" 2>/dev/null || true
sleep 1
rm -f out/.lock
systemd-run --collect --unit=aospr23 --setenv=PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin bash /root/auto_build_loop.sh
sleep 5
echo "svc=$(systemctl is-active aospr23 2>/dev/null)"
date "+%T"
