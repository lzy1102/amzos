#!/bin/bash
# Fix corrupted repos and restart repo sync with low concurrency
export PATH=/root/bin:/usr/bin:/bin:/usr/local/bin:$PATH
cd /root/aosp

echo "=== Killing remaining processes ==="
pkill -9 -f 'git fetch' 2>/dev/null
sleep 2

echo "=== Fixing corrupted repos (unsupported checkout state) ==="
# These repos have corrupted .git state, need to re-clone
CORRUPT_REPOS="external/boringssl external/expat external/libcxxabi external/libcxx"
for repo in $CORRUPT_REPOS; do
    if [ -d "/root/aosp/$repo" ]; then
        echo "  Resetting $repo..."
        rm -rf "/root/aosp/$repo"
    fi
done

echo "=== Starting repo sync with -j2 (low bandwidth, background) ==="
echo "Start time: $(date)"
nohup repo sync -c --no-tags --no-clone-bundle -j2 > /root/repo_sync_j2.log 2>&1 &
SYNC_PID=$!
echo "repo sync PID: $SYNC_PID"
echo "Sync running in background. Check progress with: python3 /root/scan_empty.py"

# Save PID for later
echo $SYNC_PID > /root/repo_sync.pid
echo "=== Done. repo sync running in background. ==="
