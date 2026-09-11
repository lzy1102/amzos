#!/bin/bash
# Guard: after fetch_rust_resume.sh exits, immediately roll to the fallback fetcher.
# Keeps fetching without losing the accumulated objects. Loop forever until rust ready.
set -u
LOG=/root/rust_fetch_guard.log
RUST=/root/aosp/prebuilts/rust

log() { echo "$(date '+%F %T') $*" | tee -a "$LOG"; }

# If rust already complete, no-op.
rust_ready() {
    [ -d "$RUST" ] && ls "$RUST" | grep -q . && [ "$(du -sh "$RUST" 2>/dev/null | cut -f1 | tr -d 'G')" -ge 20 ]
}

log '=== guard started ==='

while true; do
    # Stop if rust checkout already has working files (fetch succeeded at some point)
    if [ -d "$RUST" ] && [ -n "$(ls -A "$RUST" 2>/dev/null | grep -v '^\.git$')" ]; then
        log 'rust working files present - done, exiting guard'
        exit 0
    fi

    # If resume sciprt running, wait.
    if pgrep -f '[f]etch_rust_resume.sh' >/dev/null; then
        sleep 60
        continue
    fi

    log 'resume script not running - launching fallback fetcher'
    setsid nohup bash /root/fetch_rust_fallback.sh > /dev/null 2>&1 &
    log "fallback launched pid $!"

    # Wait until fallback exits (either done or exhausted), then loop re-evaluates.
    while pgrep -f '[f]etch_rust_fallback.sh' >/dev/null; do
        sleep 60
    done
    log 'fallback script exited; rechecking'
    sleep 10
done