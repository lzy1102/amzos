#!/bin/bash
# fetch_rust_v3.sh — resumable prebuilts/rust fetch
# Phase 1: partial fetch (blob:none, depth 1) — commits+trees only, few MB.
#          Auto-falls back to android.googlesource.com if mirror rejects filters.
# Phase 2: materialize blobs chunk-by-chunk (depth-3 dirs) via sparse-checkout add.
#          Every finished chunk persists; disconnects lose only current chunk.
# On success: checkout, restart auto_build_loop.sh.
set -u
LOG=/root/fetch_rust_v3.log
RUST=/root/aosp/prebuilts/rust
TAG=android-14.0.0_r73
REMOTE=https://aosp.tuna.tsinghua.edu.cn/platform/prebuilts/rust
REMOTE_FB=https://android.googlesource.com/platform/prebuilts/rust

log() { echo "$(date '+%F %T') $*" >> "$LOG"; }

cd "$RUST" || { log "FATAL: cd failed"; exit 1; }

git config http.postBuffer 524288000
git config http.lowSpeedLimit 1
git config http.lowSpeedTime 300
git config http.version HTTP/1.1
git config core.compression 0
git config pack.threads 2
git config fetch.fsckobjects false

log '=== v3 started ==='
log "remote: $REMOTE"

# ---------- Phase 1 ----------
OK=0
for i in $(seq 1 50); do
    log "phase1 (metadata) attempt $i"
    rm -f .git/shallow.lock .git/index.lock
    ERR=$(git fetch --depth 1 --filter=blob:none "$REMOTE" "refs/tags/$TAG:refs/tags/$TAG" 2>&1 >>"$LOG")
    RC=$?
    echo "$ERR" >> "$LOG"
    if [ $RC -eq 0 ]; then OK=1; log 'phase1 OK'; break; fi
    if echo "$ERR" | grep -qiE 'filter|unexpected capability|protocol error'; then
        log 'filter rejected by mirror -> switching to googlesource'
        REMOTE=$REMOTE_FB
        continue
    fi
    sleep 20
done
[ "$OK" = 1 ] || { log 'FATAL: phase1 failed'; exit 1; }

# ---------- Phase 2 ----------
git sparse-checkout init --no-cone >>"$LOG" 2>&1 || { log 'FATAL: sparse init failed'; exit 1; }
MAP=$(git ls-tree -r --name-only "$TAG" | awk -F/ '{if (NF>=3) print "/"$1"/"$2"/"$3"/"; else if (NF==2) print "/"$1"/"$2"/"; else print "/"$1"/"}' | sort -u)
TOTAL=$(echo "$MAP" | wc -l)
log "chunks: $TOTAL"
N=0
FAILED=0
for d in $MAP; do
    N=$((N+1))
    SAFE=$(echo "$d" | tr '/' '_')
    [ -f ".v3done$SAFE" ] && { log "[$N/$TOTAL] $d done before"; continue; }
    log "[$N/$TOTAL] chunk $d"
    A=0
    for i in $(seq 1 30); do
        rm -f .git/index.lock
        git sparse-checkout add "$d" >>"$LOG" 2>&1
        if timeout 7200 git checkout -f "$TAG" -- . >>"$LOG" 2>&1; then A=1; break; fi
        log "  attempt $i failed, retry"
        sleep 15
    done
    if [ "$A" = 1 ]; then
        touch ".v3done$SAFE"
        log "[$N/$TOTAL] chunk done"
    else
        log "FATAL: chunk $d exhausted retries"; FAILED=1; break
    fi
done
[ "$FAILED" = 0 ] || { log 'FATAL: phase2 incomplete'; exit 1; }

# ---------- Phase 3 ----------
git sparse-checkout disable >>"$LOG" 2>&1
git checkout -f "$TAG" >>"$LOG" 2>&1
rm -f .v3done*
FILES=$(find . -type f -not -path './.git/*' | wc -l)
SIZE=$(du -sh . | cut -f1)
log "rust ready: files=$FILES size=$SIZE"

log 'restarting auto build loop'
pgrep -f "[a]uto_build_loop" | xargs -r kill -9 2>/dev/null
sleep 3
rm -f /root/aosp/out/.lock
setsid nohup bash /root/auto_build_loop.sh > /dev/null 2>&1 &
log "auto_build_loop.sh restarted (pid $!)"
log '=== v3 complete ==='
