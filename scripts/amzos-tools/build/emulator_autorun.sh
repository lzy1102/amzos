#!/bin/bash
AOSP=/root/aosp
TOOLS=/root/amzos-tools
LOG=$TOOLS/logs/emulator_run.log
REPORT=$TOOLS/logs/verification_report.txt
EMU=$AOSP/prebuilts/android-emulator/linux-x86_64/emulator
mkdir -p "$TOOLS/logs"
echo "[$(date '+%F %T')] === emulator_autorun start ===" | tee -a "$LOG"
cd "$AOSP"
export OUT_DIR=/root/out-emu
source build/envsetup.sh >/dev/null 2>&1
lunch sdk_phone64_x86_64-ap2a-userdebug >/dev/null 2>&1
pkill -f '[q]emu-system-x86_64' 2>/dev/null; sleep 2
adb start-server >/dev/null 2>&1
adb devices | grep -q emulator && adb emu kill 2>/dev/null; sleep 2
echo "[$(date '+%F %T')] launching headless emulator..." | tee -a "$LOG"
"$EMU" -no-window -gpu swiftshader -no-audio -no-boot-anim -no-snapshot -wipe-data -show-kernel >> "$LOG" 2>&1 &
EMU_PID=$!
cleanup() { kill $EMU_PID 2>/dev/null; }
trap cleanup EXIT
BOOTED=0
for i in $(seq 1 360); do
    B=$(adb shell getprop sys.boot_completed 2>&1 | tr -d '\r')
    if [ "$B" = "1" ]; then BOOTED=1; break; fi
    kill -0 $EMU_PID 2>/dev/null || { echo "emulator died" | tee -a "$LOG"; break; }
    sleep 5
done
{
echo "=============================================="
echo "AMZOS emulator verification $(date '+%F %T')"
echo "=============================================="
echo "boot_completed = $BOOTED"
if [ "$BOOTED" = "1" ]; then
    echo "--- build fingerprint ---"
    adb shell getprop ro.build.fingerprint
    echo "--- spoof service check ---"
    adb shell service check spoof
    echo "--- spoof shell command ---"
    adb shell cmd spoof 2>&1 | head -20
    echo "--- HTTP API 8765 ---"
    adb forward tcp:18765 tcp:8765 >/dev/null 2>&1
    curl -s --max-time 5 http://127.0.0.1:18765/ping && echo || echo "HTTP API not reachable"
else
    echo "boot timeout, see log tail:"
    tail -50 "$LOG"
fi
} > "$REPORT" 2>&1
echo "[$(date '+%F %T')] report written to $REPORT" | tee -a "$LOG"
