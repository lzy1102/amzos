#!/bin/bash
# fetch_rust_v4.sh — explicit-path chunked checkout, no sparse tricks.
# Per chunk: git checkout -f TAG -- <dir>  (fetches exactly that subtree's blobs)
set -u
LOG=/root/fetch_rust_v4.log
RUST=/root/aosp/prebuilts/rust
TAG=android-14.0.0_r73
REMOTE=https://aosp.tuna.tsinghua.edu.cn/platform/prebuilts/rust

log() { echo "$(date '+%F %T') $*" >> "$LOG"; }
cd "$RUST" || { log "FATAL: cd"; exit 1; }

git config http.postBuffer 524288000
git config http.lowSpeedLimit 1
git config http.lowSpeedTime 120
git config http.version HTTP/1.1
git config core.compression 0
git config pack.threads 2
git config fetch.fsckobjects false

# real IP pinned in /etc/hosts to bypass mihomo fake-ip hijack
log '=== v4 started ==='

# root-level files first (pathspec without trailing slash)
ROOTFILES=$(git ls-tree --name-only "$TAG" | grep -v / | tr '\n' ' ')
if [ -n "$ROOTFILES" ]; then
    log "root files: $ROOTFILES"
    for i in $(seq 1 20); do
        rm -f .git/index.lock
        timeout 1800 git checkout -f "$TAG" -- $ROOTFILES >>"$LOG" 2>&1 && { log 'root files done'; break; }
        log "root attempt $i failed"; sleep 10
    done
fi

# chunks: depth-3 dirs, then depth-2 leftovers
MAP=$(git ls-tree -r --name-only "$TAG" | awk -F/ '{if (NF>=3) print $1"/"$2"/"$3; else print $1"/"$2}' | sort -u)
TOTAL=$(echo "$MAP" | wc -l)
log "chunks: $TOTAL"
N=0; FAILED=0
for d in $MAP; do
    N=$((N+1))
    SAFE=$(echo "$d" | tr '/' '_')
    [ -f ".v4done$SAFE" ] && continue
    A=0
    for i in $(seq 1 25); do
        rm -f .git/index.lock
        if timeout 3600 git checkout -f "$TAG" -- "$d" >>"$LOG" 2>&1; then A=1; break; fi
        log "[$N/$TOTAL] $d attempt $i failed"; sleep 10
    done
    if [ "$A" = 1 ]; then
        touch ".v4done$SAFE"
        log "[$N/$TOTAL] OK $d ($(du -sh "$d" 2>/dev/null | cut -f1))"
    else
        log "FATAL: $d exhausted"; FAILED=1; break
    fi
done
[ "$FAILED" = 0 ] || { log 'FATAL: incomplete'; exit 1; }

# final full checkout (everything should be local already -> instant)
git checkout -f "$TAG" >>"$LOG" 2>&1
rm -f .v4done*
FILES=$(find . -type f -not -path './.git/*' | wc -l)
SIZE=$(du -sh . | cut -f1)
log "rust ready: files=$FILES size=$SIZE"

log 'restarting auto build loop'
pgrep -f "[a]uto_build_loop" | xargs -r kill -9 2>/dev/null
sleep 3
rm -f /root/aosp/out/.lock
setsid nohup bash /root/auto_build_loop.sh > /dev/null 2>&1 &
log "auto_build_loop.sh restarted (pid $!)"
log '=== v4 complete ==='
