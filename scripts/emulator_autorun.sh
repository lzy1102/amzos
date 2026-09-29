#!/bin/bash
# AMZOS 模拟器全自动验证：启动无头模拟器 → 等待开机 → 验证改机服务 → 输出报告
# 用法: systemd-run --unit=aospemu bash /root/amzos-tools/build/emulator_autorun.sh
# 注意：不要加 set -u，envsetup/lunch 会因 unbound variable 失败
AOSP=/root/aosp
TOOLS=/root/amzos-tools
LOG=$TOOLS/logs/emulator_run.log
REPORT=$TOOLS/logs/verification_report.txt
EMU=$AOSP/prebuilts/android-emulator/linux-x86_64/emulator

mkdir -p "$TOOLS/logs"
echo "[$(date '+%F %T')] === emulator_autorun start ===" | tee -a "$LOG"

cd "$AOSP"
source build/envsetup.sh >/dev/null 2>&1
lunch aosp_x86_64-ap2a-userdebug >/dev/null 2>&1

pkill -f '[q]emu-system-x86_64' 2>/dev/null; sleep 2
adb start-server >/dev/null 2>&1
adb devices | grep -q emulator && adb emu kill 2>/dev/null; sleep 2

echo "[$(date '+%F %T')] launching headless emulator..." | tee -a "$LOG"
"$EMU" -no-window -gpu swiftshader_indirect -no-audio -no-boot-anim \
    -no-snapshot -memory 4096 -cores 4 -wipe-data -port 5554 \
    -feature VirtioWifi,VirtioVsockPipe \
    -kernel "$AOSP/prebuilts/qemu-kernel/x86_64/ranchu/kernel-qemu" \
    >> "$LOG" 2>&1 &
EMU_PID=$!

cleanup() { kill $EMU_PID 2>/dev/null; }
trap cleanup EXIT

# 等待开机（最长 20 分钟）
BOOTED=0
for i in $(seq 1 240); do
    B=$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')
    if [ "$B" = "1" ]; then BOOTED=1; break; fi
    # 模拟器进程死了就提前退出
    kill -0 $EMU_PID 2>/dev/null || { echo "emulator died" | tee -a "$LOG"; break; }
    sleep 5
done

{
echo "=============================================="
echo "AMZOS 模拟器验证报告  $(date '+%F %T')"
echo "=============================================="
echo "boot_completed = $BOOTED"
if [ "$BOOTED" = "1" ]; then
    echo "--- build fingerprint ---"
    adb shell getprop ro.build.fingerprint
    echo "--- spoof 服务注册检查 ---"
    adb shell service check spoof
    echo "--- spoof shell 命令 ---"
    adb shell cmd spoof 2>&1 | head -20
    echo "--- 设备端 HTTP API (:8765) ---"
    adb forward tcp:18765 tcp:8765 >/dev/null 2>&1
    curl -s --max-time 5 http://127.0.0.1:18765/ping && echo || echo "HTTP API 不可达"
else
    echo "!!! 开机超时或失败，见 $LOG 尾部："
    tail -30 "$LOG"
fi
} > "$REPORT" 2>&1

echo "[$(date '+%F %T')] report written to $REPORT" | tee -a "$LOG"
