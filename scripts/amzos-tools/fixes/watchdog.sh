#!/bin/bash
# Watchdog: waits for current build (PID 25741) to finish, then either
# reports success or hands off to the auto build-fix loop.
# Log: /root/watchdog.log
set -u

WATCH_LOG=/root/watchdog.log
CURRENT_PID=25741
BUILD_LOG=/root/build_ssd.log

log() { echo "$(date '+%F %T') $*" | tee -a "$WATCH_LOG"; }

log "watchdog started, waiting for build PID $CURRENT_PID"

# wait for the wrapper to exit (it is setsid-detached)
while kill -0 "$CURRENT_PID" 2>/dev/null; do
    sleep 60
done
log "build PID $CURRENT_PID has exited"

# give children (soong_ui/ninja) a moment to fully wind down
sleep 20

if grep -q "build completed successfully" "$BUILD_LOG"; then
    log "BUILD SUCCESS - nothing more to do"
    exit 0
fi

log "build failed - starting auto build-fix loop"
setsid nohup bash /root/auto_build_loop.sh > /dev/null 2>&1 &
log "auto_build_loop.sh launched (pid $!)"
