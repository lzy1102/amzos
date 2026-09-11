#!/bin/bash
# FALLBACK: continue fetching prebuilts/rust preserving existing objects.
# - Never deletes the repo (keeps accumulated blobs)
# - Much higher attempt cap, minimal slow-speed aborts
# Built as a fallback to run only AFTER fetch_rust_resume.sh exits (to avoid git lock conflict).
set -u
LOG=/root/fetch_rust_fallback.log
RUST=/root/aosp/prebuilts/rust
REMOTE=https://aosp.tuna.tsinghua.edu.cn/platform/prebuilts/rust
TAG=refs/tags/android-14.0.0_r73

log() { echo "$(date '+%F %T') $*" | tee -a "$LOG"; }

log '=== fallback resume fetch task started ==='
cd "$RUST" || { log "FATAL: cannot cd $RUST"; exit 1; }

# Very lenient: only abort on effectively-dead connection. Pack-level EOFs are retried anyway.
git config http.postBuffer 524288000
git config http.lowSpeedLimit 1
git config http.lowSpeedTime 900
git config http.version HTTP/1.1
git config core.compression 0
git config pack.threads 2
git config fetch.fsckobjects false
git config fetch.shallow 1

MAX_ATTEMPTS=100
ATTEMPT=0
DONE=0
while [ "$ATTEMPT" -lt "$MAX_ATTEMPTS" ]; do
    ATTEMPT=$((ATTEMPT + 1))
    log "attempt $ATTEMPT/$MAX_ATTEMPTS: shallow fetch (fallback resume)"
    if timeout 14400 git fetch --depth 1 "$REMOTE" "$TAG:$TAG" 2>>"$LOG"; then
        if git show-ref --tags | grep -q android-14.0.0_r73; then
            log "fetch OK after attempt $ATTEMPT"
            DONE=1
            break
        fi
        log 'fetch exited 0 but tag missing'
    fi
    log "attempt $ATTEMPT failed (still have $((MAX_ATTEMPTS - ATTEMPT)) left), retrying in 15s"
    sleep 15
done

if [ "$DONE" -ne 1 ]; then
    log "FATAL: fetch failed after $MAX_ATTEMPTS attempts"
    exit 1
fi

log 'checkout android-14.0.0_r73'
git checkout -f android-14.0.0_r73 2>>"$LOG"
log "checkout exit: $?"

SIZE=$(du -sh "$RUST" | cut -f1)
TOPLVL=$(ls "$RUST" 2>/dev/null | head -3 | tr '\n' ' ')
log "rust ready, size: $SIZE, top-level: $TOPLVL"

log 'restarting auto build loop'
pgrep -f "[a]uto_build_loop" | xargs -r kill -9 2>/dev/null
sleep 3
rm -f /root/aosp/out/.lock
setsid nohup bash /root/auto_build_loop.sh > /dev/null 2>&1 &
log "auto_build_loop.sh restarted (pid $!)"
log '=== fallback fetch task complete ==='