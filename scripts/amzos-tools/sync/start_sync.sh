#!/bin/bash
# Start both sync scripts
pkill -f sync_final.py 2>/dev/null
sleep 1

# Start webview download from GitHub
cd /root
python3 /root/webview_github.py > /root/webview_github_stdout.log 2>&1 &
WPID=$!
echo "webview_github.py PID: $WPID"

# Start other repos sync
python3 /root/sync_final2.py > /root/sync_final2_stdout.log 2>&1 &
SPID=$!
echo "sync_final2.py PID: $SPID"

# Save PIDs
echo "$WPID" > /root/webview_github.pid
echo "$SPID" > /root/sync_final2.pid

sleep 5
echo "=== webview log ==="
cat /root/webview_github.log 2>/dev/null
echo "=== sync_final2 log ==="
cat /root/sync_final2.log 2>/dev/null
echo "=== processes ==="
ps -p $WPID $SPID 2>/dev/null
