#!/bin/bash
# Fetch prebuilts/rust with SHALLOW fetch (depth 1) - transfers only one commit's tree.
# Retries with backoff; fails fast on stalled connections (lowSpeedLimit).
# Log: /root/fetch_rust_shallow.log
set -u
LOG=/root/fetch_rust_shallow.log
RUST=/root/aosp/prebuilts/rust
REMOTE=https://aosp.tuna.tsinghua.edu.cn/platform/prebuilts/rust
TAG=refs/tags/android-14.0.0_r73

log() { echo "$(date '+%F %T') $*" | tee -a "$LOG"; }

log "=== rust shallow fetch task started ==="

SIZE_BEFORE=$(du -sh "$RUST" 2>/dev/null | cut -f1)
log "removing broken rust repo (size before: $SIZE_BEFORE)"
rm -rf "$RUST"
mkdir -p "$RUST"
cd "$RUST" || { log "FATAL: cannot cd $RUST"; exit 1; }

# git config for flaky network: fail fast on stalls, HTTP/1.1, no compression surprises
git init -q
git config http.postBuffer 524288000
git config http.lowSpeedLimit 1000
git config http.lowSpeedTime 300
git config http.version HTTP/1.1
git config core.compression 0
git config pack.threads 1
git config fetch.fsckobjects false

MAX_ATTEMPTS=8
ATTEMPT=0
DONE=0
while [ "$ATTEMPT" -lt "$MAX_ATTEMPTS" ]; do
    ATTEMPT=$((ATTEMPT + 1))
    log "attempt $ATTEMPT/$MAX_ATTEMPTS: shallow fetch"
    if timeout 7200 git fetch --depth 1 "$REMOTE" "$TAG:$TAG" 2>>"$LOG"; then
        if git show-ref --tags | grep -q android-14.0.0_r73; then
            log "fetch OK after attempt $ATTEMPT"
            DONE=1
            break
        fi
        log "fetch exited 0 but tag missing"
    fi
    log "attempt $ATTEMPT failed, retrying in 60s"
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
log "=== shallow fetch task complete ==="
