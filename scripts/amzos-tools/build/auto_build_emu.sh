#!/bin/bash
# sdk_phone64_x86_64 模拟器镜像构建循环（独立 OUT_DIR）
true
MAX_ROUNDS=15
ROUND=0
AOSP=/root/aosp
LOOP_LOG=/root/amzos-tools/logs/build_emu_loop.log
export OUT_DIR=/root/out-emu

log() { echo "$(date '+%F %T') $*" | tee -a "$LOOP_LOG"; }
cleanup() {
    pgrep -f '[s]oong_ui' | xargs -r kill -9 2>/dev/null
    pgrep -f '[n]inja' | xargs -r kill -9 2>/dev/null
    sleep 2
    rm -f "$OUT_DIR/.lock"
}

while [ "$ROUND" -lt "$MAX_ROUNDS" ]; do
    ROUND=$((ROUND + 1))
    log "===== ROUND $ROUND start ====="
    cleanup
    LOGFILE=/root/amzos-tools/logs/build_emu_$ROUND.log
    cd "$AOSP" || exit 1
    bash -c 'source build/envsetup.sh && lunch sdk_phone64_x86_64-ap2a-userdebug &&         export ALLOW_MISSING_DEPENDENCIES=true DISABLE_DEXPREOPT_CHECK=true WITH_DEXPREOPT=false &&         m -j8' > "$LOGFILE" 2>&1
    EXIT=$?
    log "round $ROUND build exit=$EXIT"
    if [ "$EXIT" -eq 0 ] || grep -q 'build completed successfully' "$LOGFILE"; then
        log "===== BUILD SUCCESS in round $ROUND ====="
        exit 0
    fi
    if python3 /root/auto_fix_sdk.py "$LOGFILE" >> "$LOOP_LOG" 2>&1; then
        log "round $ROUND: fixed conflicts, retrying"
        continue
    fi
    log "round $ROUND: no fixable conflicts - stopping"
    tail -30 "$LOGFILE" >> "$LOOP_LOG"
    exit 1
done
log "===== MAX ROUNDS reached ====="
exit 1
