#!/bin/bash
cd /root
rm -f /root/sync_aggressive.log
python3 /root/sync_aggressive.py > /root/sync_aggressive_stdout.log 2>&1 &
echo "PID: $!"
echo "$!" > /root/sync_aggressive.pid
sleep 5
cat /root/sync_aggressive.log 2>/dev/null
