#!/bin/bash
cd /root/aosp
export PATH=/root/bin:/usr/bin:/bin:/usr/local/bin:$PATH

echo "[$(date '+%Y-%m-%d %H:%M:%S')] Waiting for sync_empty.sh to finish..." >> /root/sync_webview.log

# Wait for sync_empty.sh to finish
while pgrep -f "sync_empty.sh" > /dev/null 2>&1; do
    sleep 60
done

echo "[$(date '+%Y-%m-%d %H:%M:%S')] sync_empty.sh finished, starting chromium-webview sync" >> /root/sync_webview.log

# Sync chromium-webview alone (large repo, ~7.9GB)
repo sync -c --no-tags --no-clone-bundle -j1 external/chromium-webview >> /root/sync_webview.log 2>&1

echo "[$(date '+%Y-%m-%d %H:%M:%S')] chromium-webview sync done" >> /root/sync_webview.log

# Final check
REMAINING=$(python3 /root/scan_empty.py 2>&1 | grep "Total remaining" | grep -o '[0-9]*')
echo "[$(date '+%Y-%m-%d %H:%M:%S')] Final remaining: $REMAINING" >> /root/sync_webview.log
