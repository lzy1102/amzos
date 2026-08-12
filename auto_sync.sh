#!/bin/bash
# Auto-fix corrupted repos and re-run repo sync until all done
# Runs in background, loops until no more empty/missing repos
export PATH=/root/bin:/usr/bin:/bin:/usr/local/bin:$PATH
cd /root/aosp

LOG=/root/auto_sync_loop.log
echo "=== Auto sync loop started: $(date) ===" >> $LOG

MAX_ITERATIONS=10
iteration=0

while [ $iteration -lt $MAX_ITERATIONS ]; do
    iteration=$((iteration + 1))
    echo "--- Iteration $iteration: $(date) ---" >> $LOG

    # Wait for any running repo sync to finish
    while pgrep -f 'main.py.*sync' > /dev/null 2>&1; do
        sleep 60
    done
    echo "  Previous repo sync finished: $(date)" >> $LOG

    # Find and fix corrupted repos (unsupported checkout state)
    CORRUPT=$(grep 'unsupported checkout state' /root/repo_sync_j2.log 2>/dev/null | sed 's/.*Cannot checkout platform\///' | sed 's/:.*//' | sort -u)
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

    # Run repo sync again
    echo "  Starting repo sync iteration $iteration: $(date)" >> $LOG
    repo sync -c --no-tags --no-clone-bundle -j2 >> $LOG 2>&1
    echo "  repo sync iteration $iteration finished: $(date)" >> $LOG

    # Re-check after sync
    REMAINING=$(python3 /root/scan_empty.py 2>/dev/null | grep 'Total remaining' | awk '{print $3}')
    echo "  Remaining after iteration $iteration: $REMAINING" >> $LOG

    if [ "$REMAINING" = "0" ]; then
        echo "=== All repos synced! Done: $(date) ===" >> $LOG
        break
    fi
done

# Final check
REMAINING=$(python3 /root/scan_empty.py 2>/dev/null | grep 'Total remaining' | awk '{print $3}')
echo "=== Final remaining: $REMAINING ===" >> $LOG
echo "=== Auto sync loop ended: $(date) ===" >> $LOG
