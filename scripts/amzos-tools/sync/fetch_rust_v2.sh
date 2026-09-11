#!/bin/bash
# Fetch prebuilts/rust via shallow clone with a LONG timeout.
# ROOT CAUSE of prior failures: download speed ~232 KB/s x ~2.5GB = ~3h,
# which exactly hit the old 10800s (3h) timeout. Each attempt died at the
# finish line. Fix: 12h timeout per attempt, fresh repo each attempt (no junk
# accumulation), auto-restart build loop on success.
set -u
LOG=/root/fetch_rust_v2.log
RUST=/root/aosp/prebuilts/rust
REMOTE=https://aosp.tuna.tsinghua.edu.cn/platform/prebuilts/rust
TAG=refs/tags/android-14.0.0_r73

log() { echo "$(date '+%F %T') $*" | tee -a "$LOG"; }

log "=== rust v2 fetch task started ==="

git_init_repo() {
    rm -rf "$RUST"
    mkdir -p "$RUST"
    cd "$RUST" || { log "FATAL: cannot cd $RUST"; exit 1; }
    git init -q
    git config http.postBuffer 524288000
    git config http.lowSpeedLimit 1
    git config http.lowSpeedTime 600
    git config http.version HTTP/1.1
    git config core.compression 0
    git config pack.threads 1
    git config fetch.fsckobjects false
}

MAX_ATTEMPTS=10
ATTEMPT=0
DONE=0
while [ "$ATTEMPT" -lt "$MAX_ATTEMPTS" ]; do
    ATTEMPT=$((ATTEMPT + 1))
    log "attempt $ATTEMPT/$MAX_ATTEMPTS: fresh shallow fetch (timeout 12h)"
    git_init_repo
    if timeout 43200 git fetch --depth 1 "$REMOTE" "$TAG:$TAG" 2>>"$LOG"; then
        if git show-ref --tags | grep -q android-14.0.0_r73; then
            log "fetch OK after attempt $ATTEMPT"
            DONE=1
            break
        fi
        log "fetch exited 0 but tag missing - retrying"
    else
        log "attempt $ATTEMPT failed (timeout or network), retrying in 60s"
    fi
    sleep 60
done

if [ "$DONE" -ne 1 ]; then
    log "FATAL: fetch failed after $MAX_ATTEMPTS attempts"
    exit 1
fi

log "checkout android-14.0.0_r73"
git checkout -f android-14.0.0_r73 2>>"$LOG"
log "checkout exit: $?"

SIZE=$(du -sh "$RUST" | cut -f1)
TOPLVL=$(ls "$RUST" 2>/dev/null | head -3 | tr '\n' ' ')
log "rust ready, size: $SIZE, top-level: $TOPLVL"

log "restarting auto build loop"
pgrep -f "[a]uto_build_loop" | xargs -r kill -9 2>/dev/null
sleep 3
rm -f /root/aosp/out/.lock
setsid nohup bash /root/auto_build_loop.sh > /dev/null 2>&1 &
log "auto_build_loop.sh restarted (pid $!)"
log "=== rust v2 fetch task complete ==="
