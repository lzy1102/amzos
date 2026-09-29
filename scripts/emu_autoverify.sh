#!/bin/bash
# Fully automatic emulator boot + spoof verification (no manual steps)
export ANDROID_SDK_ROOT=/root/android-sdk ANDROID_HOME=/root/android-sdk
export PATH=/root/android-sdk/platform-tools:$PATH
ADB=/root/android-sdk/platform-tools/adb
EMU=/root/aosp/prebuilts/android-emulator/linux-x86_64/emulator
LOG=/root/emu_auto.log
REPORT=/root/emu_auto_report.txt

pkill -9 -f 'qemu-system-x86_64' 2>/dev/null
pkill -9 -f 'emulator -avd' 2>/dev/null
sleep 3
rm -f /root/.android/avd/aosp_test.avd/system.img.qcow2
rm -f "$LOG" "$REPORT"

cd /root/aosp
export OUT_DIR=/root/out-emu
source build/envsetup.sh >/dev/null 2>&1
lunch sdk_phone64_x86_64-ap2a-userdebug >/dev/null 2>&1

"$ADB" kill-server >/dev/null 2>&1
"$ADB" start-server >/dev/null 2>&1

setsid "$EMU" -no-window -gpu swiftshader_indirect -no-audio -no-boot-anim \
    -no-snapshot -wipe-data -show-kernel -feature VirtioWifi,VirtioVsockPipe \
    > "$LOG" 2>&1 < /dev/null &
EMU_PID=$!

BOOTED=0
for i in $(seq 1 180); do
    B=$("$ADB" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')
    [ "$B" = "1" ] && { BOOTED=1; break; }
    kill -0 $EMU_PID 2>/dev/null || { echo "emulator died" >> "$LOG"; break; }
    sleep 5
done

{
echo "===== AMZOS auto verification $(date -u) ====="
echo "boot_completed=$BOOTED"
if [ "$BOOTED" = "1" ]; then
    echo "--- fingerprint ---"
    "$ADB" shell getprop ro.build.fingerprint 2>&1 | tr -d '\r'
    echo "--- goldfish modules (auto-loaded) ---"
    "$ADB" shell lsmod 2>&1 | tr -d '\r' | grep -E 'goldfish|virtio-gpu' | head -6
    echo "--- goldfish devices ---"
    "$ADB" shell 'ls /dev/ | grep -i goldfish' 2>&1 | tr -d '\r'
    echo "--- spoof service ---"
    "$ADB" shell service check spoof 2>&1 | tr -d '\r'
    echo "--- rild link errors ---"
    "$ADB" logcat -b crash -d 2>&1 | tr -d '\r' | grep -c 'libril-modem-lib'
    echo "--- param-server random profile ---"
    curl -s --max-time 10 -H "X-API-Key: ${PARAM_API_KEY}" \
        http://127.0.0.1:8000/api/v1/profiles/random -o /tmp/prof.json && \
        echo "profile fetched: $(head -c 120 /tmp/prof.json)"
    echo "--- push to spoof HTTP API ---"
    "$ADB" forward tcp:18765 tcp:8765 >/dev/null 2>&1
    curl -s --max-time 15 -X POST -H 'Content-Type: application/json' \
        --data @/tmp/prof.json http://127.0.0.1:18765/create
    echo ""
    echo "--- applied values ---"
    "$ADB" shell 'cmd spoof get ro.product.model; cmd spoof get ro.build.fingerprint' 2>&1 | tr -d '\r'
else
    echo "BOOT FAILED, log tail:"
    tail -40 "$LOG"
fi
} > "$REPORT" 2>&1
cat "$REPORT"
echo "report: $REPORT"
