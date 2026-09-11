#!/bin/bash
# 排队：等 emuBuild 完成 -> 提取 Pixel6 驱动 -> 构建 aosp_oriole
true
LOOP=/root/amzos-tools/logs/build_pixel_loop.log
log() { echo "$(date '+%F %T') $*" >> $LOOP; }
log '=== pixel pipeline waiting for emuBuild ==='
while systemctl is-active --quiet emuBuild; do sleep 120; done
log 'emuBuild finished; waiting driver download'
while systemctl is-active --quiet pxDrv; do sleep 60; done

cd /root/aosp || exit 1
tar xzf /mnt/ssd/drv_oriole.tgz && tar xzf /mnt/ssd/drv_raven.tgz || { log 'driver extract(tar) fail'; exit 1; }
printf 'I ACCEPT\n' | bash extract-google_devices-oriole.sh > /dev/null 2>&1
printf 'I ACCEPT\n' | bash extract-google_devices-raven.sh > /dev/null 2>&1
if [ ! -d vendor/google_devices ]; then log 'NO vendor/google_devices after extract'; exit 1; fi
log 'drivers extracted OK'

export OUT_DIR=/root/out-pixel
MAX_ROUNDS=15
ROUND=0
cleanup() {
    pgrep -f '[s]oong_ui' | xargs -r kill -9 2>/dev/null
    pgrep -f '[n]inja' | xargs -r kill -9 2>/dev/null
    rm -f "$OUT_DIR/.lock"
}
while [ $ROUND -lt $MAX_ROUNDS ]; do
    ROUND=$((ROUND+1))
    log "===== PIXEL ROUND $ROUND start ====="
    cleanup
    LOGFILE=/root/amzos-tools/logs/build_pixel_$ROUND.log
    bash -c 'source build/envsetup.sh && lunch aosp_oriole-ap2a-userdebug &&         export ALLOW_MISSING_DEPENDENCIES=true DISABLE_DEXPREOPT_CHECK=true WITH_DEXPREOPT=false &&         m -j8' > "$LOGFILE" 2>&1
    EXIT=$?
    log "round $ROUND exit=$EXIT"
    if [ "$EXIT" -eq 0 ] || grep -q 'build completed successfully' "$LOGFILE"; then
        log '===== PIXEL BUILD SUCCESS ====='
        exit 0
    fi
    python3 /root/auto_fix_sdk.py "$LOGFILE" >> $LOOP 2>&1 && { log 'fixed conflicts, retry'; continue; }
    log 'no fixable conflicts - stopping'; tail -30 "$LOGFILE" >> $LOOP
    exit 1
done
log 'MAX ROUNDS reached'
exit 1
