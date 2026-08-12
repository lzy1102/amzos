#!/bin/bash
echo "=== network interfaces ==="
ip addr show | grep -E 'inet |state' | head -10

echo "=== DNS config ==="
cat /etc/resolv.conf 2>/dev/null

echo "=== routing ==="
ip route show | head -5

echo "=== ethtool speed ==="
ethtool eno1 2>/dev/null | grep -i speed || echo "  ethtool not available"

echo "=== checking DNS resolution speed ==="
time nslookup mirrors.ustc.edu.cn 2>/dev/null | head -5

echo "=== trying git clone speed test ==="
cd /tmp
rm -rf speed_test
time git clone --depth=1 https://mirrors.ustc.edu.cn/aosp/platform/build speed_test 2>&1 | tail -5
du -sh speed_test 2>/dev/null
rm -rf speed_test

echo "=== checking if there are bandwidth limits ==="
tc qdisc show 2>/dev/null | head -5 || echo "  no tc qdisc"
