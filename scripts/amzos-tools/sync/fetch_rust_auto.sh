#!/bin/bash
# Fetch prebuilts/rust with retries, checkout, then restart build loop.
# Survives SSH disconnects via setsid. Log: /root/fetch_rust_auto.log
set -u
LOG=/root/fetch_rust_auto.log
RUST=/root/aosp/prebuilts/rust

log() { echo "$(date '+%F %T') $*" | tee -a "$LOG"; }

log "=== rust fetch task started ==="

cd "$RUST" || { log "FATAL: cannot cd $RUST"; exit 1; }

# clean stale locks/garbage
rm -f .git/*.lock .git/index.lock .git/shallow* .git/objects/pack/tmp_pack_* 2>/dev/null

MAX_ATTEMPTS=10
ATTEMPT=0
FETCHED=0
while [ "$ATTEMPT" -lt "$MAX_ATTEMPTS" ]; do
    ATTEMPT=$((ATTEMPT + 1))
    log "fetch attempt $ATTEMPT/$MAX_ATTEMPTS"
    if git fetch origin refs/tags/android-14.0.0_r73:refs/tags/android-14.0.0_r73 2>>"$LOG"; then
        log "fetch attempt $ATTEMPT succeeded"
        FETCHED=1
        break
    fi
    log "fetch attempt $ATTEMPT failed, retrying in 30s"
    sleep 30
done

if [ "$FETCHED" -ne 1 ]; then
    log "FATAL: fetch failed after $MAX_ATTEMPTS attempts"
    exit 1
fi

# verify objects actually arrived (not just exit 0 with empty objects)
if ! git show-ref --tags | grep -q android-14.0.0_r73; then
    log "WARNING: tag not present after fetch, checking objects"
    OBJ=$(git count-objects -v | grep in-pack | cut -d: -f2 | tr -d ' ')
    log "in-pack objects: $OBJ"
fi

log "checkout android-14.0.0_r73"
git checkout -f android-14.0.0_r73 2>>"$LOG"
CHECKOUT=$?
log "checkout exit: $CHECKOUT"

if [ "$CHECKOUT" -ne 0 ]; then
    log "FATAL: checkout failed"
    exit 1
fi

SIZE=$(du -sh "$RUST" | cut -f1)
log "rust checkout done, size: $SIZE"
log "libstd check: $(ls "$RUST" 2>/dev/null | head -3 | tr '\n' ' ')"

log "restarting auto build loop"
pgrep -f "[a]uto_build_loop" | xargs -r kill -9 2>/dev/null
sleep 3
rm -f /root/aosp/out/.lock
setsid nohup bash /root/auto_build_loop.sh > /dev/null 2>&1 &
log "auto_build_loop.sh restarted (pid $!)"
log "=== rust fetch task complete ==="
