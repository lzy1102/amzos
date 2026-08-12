#!/bin/bash
# Auto-fix corrupted repos and re-run repo sync until all done
# v2: Use TUNA mirror, -j1 --fail-fast, 30min cooldown between iterations
export PATH=/root/bin:/usr/bin:/bin:/usr/local/bin:$PATH
cd /root/aosp

LOG=/root/auto_sync_v2.log
echo "=== Auto sync v2 started: $(date) ===" >> $LOG

# Switch all remotes from USTC to TUNA to avoid 429 rate limiting
echo "Switching remotes from USTC to TUNA..." >> $LOG
# Update manifest remote
cd /root/aosp/.repo/manifests
git remote set-url origin https://aosp.tuna.tsinghua.edu.cn/platform/manifest 2>/dev/null
git remote set-url aosp https://aosp.tuna.tsinghua.edu.cn/platform/manifest 2>/dev/null
cd /root/aosp

# Update repo manifest URL
sed -i 's|mirrors.ustc.edu.cn/aosp|aosp.tuna.tsinghua.edu.cn|g' /root/aosp/.repo/manifests.git/config 2>/dev/null
# Also update any per-project remotes via repo
echo "Remote URLs updated." >> $LOG

MAX_ITERATIONS=20
iteration=0

while [ $iteration -lt $MAX_ITERATIONS ]; do
    iteration=$((iteration + 1))
    echo "--- Iteration $iteration: $(date) ---" >> $LOG

    # Wait for any running repo sync to finish
    while pgrep -f 'main.py.*sync' > /dev/null 2>&1; do
        sleep 60
    done

    # Find and fix corrupted repos (unsupported checkout state)
    CORRUPT=$(grep 'unsupported checkout state' $LOG 2>/dev/null | sed 's/.*Cannot checkout platform\///' | sed 's/:.*//' | sort -u)
    if [ -n "$CORRUPT" ]; then
        echo "  Fixing corrupted repos:" >> $LOG
        for repo in $CORRUPT; do
            echo "    Removing $repo..." >> $LOG
            rm -rf "/root/aosp/$repo"
        done
    fi

    # Check remaining
    REMAINING=$(python3 /root/scan_empty.py 2>/dev/null | grep 'Total remaining' | awk '{print $3}')
    echo "  Remaining repos: $REMAINING" >> $LOG

    if [ "$REMAINING" = "0" ]; then
        echo "=== All repos synced! Done: $(date) ===" >> $LOG
        break
    fi

    # Run repo sync with -j1 --fail-fast (exit at first error, avoid wasting rate limit)
    echo "  Starting repo sync -j1 --fail-fast: $(date)" >> $LOG
    repo sync -c --no-tags --no-clone-bundle -j1 --fail-fast >> $LOG 2>&1
    SYNC_RC=$?
    echo "  repo sync finished (rc=$SYNC_RC): $(date)" >> $LOG

    # Re-check after sync
    REMAINING=$(python3 /root/scan_empty.py 2>/dev/null | grep 'Total remaining' | awk '{print $3}')
    echo "  Remaining after iteration $iteration: $REMAINING" >> $LOG

    if [ "$REMAINING" = "0" ]; then
        echo "=== All repos synced! Done: $(date) ===" >> $LOG
        break
    fi

    # If still 429 errors, wait 30 minutes for rate limit to cool down
    if grep -q '429' $LOG 2>/dev/null; then
        echo "  429 rate limit detected, waiting 30 minutes before retry..." >> $LOG
        # Clear the 429 marker by truncating log detection (keep log but reset marker)
        sed -i '/429/d' $LOG 2>/dev/null
        sleep 1800
    else
        # Short wait between iterations if no 429
        sleep 60
    fi
done

# Final check
REMAINING=$(python3 /root/scan_empty.py 2>/dev/null | grep 'Total remaining' | awk '{print $3}')
echo "=== Final remaining: $REMAINING ===" >> $LOG
echo "=== Auto sync v2 ended: $(date) ===" >> $LOG
