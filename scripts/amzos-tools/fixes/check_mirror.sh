#!/bin/bash
echo "=== Testing mirror speeds ==="

echo "1. USTC mirror speed test:"
time curl -s -o /dev/null -w "Speed: %{speed_download} bytes/s, Size: %{size_download} bytes\n" --max-time 10 "https://mirrors.ustc.edu.cn/aosp/platform/manifest/+/refs/heads/android-14.0.0_r73/default.xml?format=TEXT" 2>/dev/null || echo "  USTC test failed"

echo ""
echo "2. TUNA mirror speed test:"
time curl -s -o /dev/null -w "Speed: %{speed_download} bytes/s, Size: %{size_download} bytes\n" --max-time 10 "https://aosp.tuna.tsinghua.edu.cn/platform/manifest/+/refs/heads/android-14.0.0_r73/default.xml?format=TEXT" 2>/dev/null || echo "  TUNA test failed"

echo ""
echo "3. Google source speed test:"
time curl -s -o /dev/null -w "Speed: %{speed_download} bytes/s, Size: %{size_download} bytes\n" --max-time 10 "https://android.googlesource.com/platform/manifest/+/refs/heads/android-14.0.0_r73/default.xml?format=TEXT" 2>/dev/null || echo "  Google test failed"

echo ""
echo "=== Current .repo size ==="
du -sh /root/aosp/.repo
echo "=== 5 second network monitor ==="
rx1=$(cat /proc/net/dev | grep eno1 | awk '{print $2}')
sleep 5
rx2=$(cat /proc/net/dev | grep eno1 | awk '{print $2}')
echo "  Speed: $(( (rx2 - rx1) / 1024 / 5 )) KB/s"
