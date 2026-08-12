#!/bin/bash
sleep 30
echo "=== git processes ==="
ps aux | grep 'git-remote-https' | grep -v grep | wc -l
echo "=== fetching ==="
ps aux | grep 'git-remote-https' | grep -v grep | sed 's|.*aosp/||' | sort | head -20
echo "=== network speed (10s) ==="
rx1=$(cat /proc/net/dev | grep eno1 | awk '{print $2}')
sleep 10
rx2=$(cat /proc/net/dev | grep eno1 | awk '{print $2}')
speed=$(( (rx2 - rx1) / 1024 / 10 ))
echo "Speed: ${speed} KB/s"
echo "=== sync log ==="
tail -10 /root/repo_sync7.log 2>/dev/null
echo "=== .repo size ==="
du -sh /root/aosp/.repo
