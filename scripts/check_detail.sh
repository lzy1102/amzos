#!/bin/bash
echo "=== git processes detail ==="
ps aux | grep 'git-remote-https' | grep -v grep | while read line; do
    pid=$(echo "$line" | awk '{print $2}')
    cpu=$(echo "$line" | awk '{print $3}')
    time=$(echo "$line" | awk '{print $10}')
    url=$(echo "$line" | sed 's|.*https://||')
    echo "  PID=$pid CPU=${cpu}% TIME=$time URL=$url"
done

echo "=== CTS project ==="
if [ -d /root/aosp/.repo/projects/platform/cts.git ]; then
    du -sh /root/aosp/.repo/projects/platform/cts.git
    ls /root/aosp/.repo/projects/platform/cts.git/objects/pack/ 2>/dev/null | head -5
else
    echo "  CTS project not created yet"
fi

echo "=== repo sync process ==="
ps aux | grep 'repo sync' | grep -v grep | head -3

echo "=== screen status ==="
screen -ls 2>/dev/null

echo "=== network throughput check ==="
rx1=$(cat /proc/net/dev | grep eno1 | awk '{print $2}')
sleep 5
rx2=$(cat /proc/net/dev | grep eno1 | awk '{print $2}')
diff=$((rx2 - rx1))
echo "  RX in 5s: $((diff / 1024)) KB ($((diff / 1024 / 1024)) MB)"
echo "  Speed: $((diff / 1024 / 5)) KB/s"
