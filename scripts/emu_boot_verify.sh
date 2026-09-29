#!/bin/bash
# 模拟器 userdata GPT 重建 + 开机 + spoof/restore 端到端验证（编译机一键脚本）
#
# 关键点：必须带 -feature VirtioVsockPipe。
#   QEMU 二进制里的 virtio-vsock-pci 设备类型注册与 "-device virtio-vsock-pci,guest-cid=77"
#   参数都被 feature 0x4e (VirtioVsockPipe) 门控；缺该 feature 时 vsock 设备不存在，
#   guest 侧 qemu_pipe_open_ns("qemud","sensors") 只试 vsock CID2:5000 且无 goldfish_pipe
#   回退 → MultihalSensors 构造 LOG_ALWAYS_FATAL → vendor.sensors-hal-multihal 每 5s SIGABRT
#   → ISensors/sensorservice 永不注册 → system_server DeviceStateProviderImpl 死等
#   → Watchdog → zygote 循环 → sys.boot_completed 永远为 0。
#
# 用法: bash scripts/emu_boot_verify.sh        （自解锁，可重复执行）
# 依赖: /root/android-sdk、/root/aosp、AVD aosp_test、OUT_DIR=/root/out-emu
set -eo pipefail
export ANDROID_SDK_ROOT=/root/android-sdk
export ANDROID_HOME=/root/android-sdk
export PATH=/root/android-sdk/platform-tools:/root/aosp/prebuilts/android-emulator/linux-x86_64:$PATH
AVD=/root/.android/avd/aosp_test.avd
OUT_UD=/root/out-emu/target/product/emu64x/userdata-qemu.img
AVD_UD=$AVD/userdata-qemu.img
HW=$AVD/hardware-qemu.ini
LOG=/root/emu_klog.log
SERIAL=emulator-5560
LOCK=/root/.emu_one
RUNLOCK=/root/.emu_run_once

if ! mkdir "$RUNLOCK" 2>/dev/null; then echo ALREADY_RUNNING; exit 0; fi
if ! mkdir "$LOCK" 2>/dev/null; then echo locked; rmdir "$RUNLOCK" 2>/dev/null; exit 0; fi
trap 'rmdir "$LOCK" 2>/dev/null || true; rmdir "$RUNLOCK" 2>/dev/null || true' EXIT

echo "=== stop qemu ==="
for p in $(pgrep -f 'qemu-system-x86' 2>/dev/null || true); do
  [ -r "/proc/$p/cmdline" ] || continue
  c=$(tr '\0' ' ' < "/proc/$p/cmdline" 2>/dev/null || true)
  case "$c" in *aosp_test*) kill -9 "$p" 2>/dev/null || true ;; esac
done
for p in $(pgrep -f 'emulator -avd aosp_test' 2>/dev/null || true); do
  [ -r "/proc/$p/cmdline" ] || continue
  c=$(tr '\0' ' ' < "/proc/$p/cmdline" 2>/dev/null || true)
  case "$c" in *bash*|*fix*|*boot*) continue ;; *emulator*) kill -9 "$p" 2>/dev/null || true ;; esac
done
sleep 3
adb kill-server 2>/dev/null || true
sleep 2
fuser -k 5037/tcp 2>/dev/null || true
sleep 1
rm -f "$AVD"/*.lock "$AVD"/*.qcow2 2>/dev/null || true

echo "=== which userdata is used? ==="
grep -E 'userdata|metadata|encryption|cache' "$HW" 2>/dev/null || true
echo "avd_ud=$(stat -c '%s %n' "$AVD_UD" 2>/dev/null || echo missing)"
echo "out_ud=$(stat -c '%s %n' "$OUT_UD" 2>/dev/null || echo missing)"
file "$AVD_UD" 2>/dev/null || true
file "$OUT_UD" 2>/dev/null || true

rebuild_ud() {
  local img="$1"
  echo "rebuild $img"
  # stop any mount
  local m
  for m in $(findmnt -n -o TARGET -S "$img" 2>/dev/null || true); do
    umount "$m" 2>/dev/null || true
  done
  # also try loop
  local lo
  for lo in $(losetup -j "$img" -O NAME -n 2>/dev/null || true); do
    umount "${lo}p1" 2>/dev/null || true
    umount "${lo}p2" 2>/dev/null || true
    losetup -d "$lo" 2>/dev/null || true
  done

  # 6GiB GPT: 16MiB metadata + rest data (align 1MiB)
  # sectors: metadata 16MiB = 32768 sectors; start at 2048 (1MiB)
  truncate -s 6G "$img"
  # wipe and create GPT via sfdisk
  sfdisk --wipe always "$img" <<'EOF'
label: gpt
unit: sectors
first-lba: 2048

start=2048, size=32768, type=0FC63DAF-8483-4772-8E79-3D69D8477DE4, name="metadata"
start=34816, type=0FC63DAF-8483-4772-8E79-3D69D8477DE4, name="data"
EOF
  sfdisk -l "$img"
  # format via loop
  local ldev
  ldev=$(losetup --find --show -P "$img")
  echo "loop=$ldev"
  sleep 1
  # partitions may be ${ldev}p1 p2
  mkfs.ext4 -F -L metadata -O ^has_journal,^metadata_csum,^64bit "${ldev}p1"
  mkfs.ext4 -F -L data -O has_journal "${ldev}p2"
  # verify by-name labels
  blkid "${ldev}p1" || true
  blkid "${ldev}p2" || true
  # GPT partition names
  sfdisk -d "$img"
  losetup -d "$ldev"
  echo "rebuild_ok $img"
}

# Prefer AVD copy if hardware points there or out missing; rebuild BOTH to be safe
if [ -f "$AVD_UD" ]; then rebuild_ud "$AVD_UD"; fi
if [ -f "$OUT_UD" ]; then rebuild_ud "$OUT_UD"; fi

# If hardware-qemu path is out, also sync size in config (already 6G)

echo "=== start with -show-kernel, NO adb ==="
: > "$LOG"
cd /root/aosp
setsid nohup emulator -avd aosp_test \
  -port 5560 -no-window -feature VirtioWifi,VirtioVsockPipe -gpu swiftshader_indirect \
  -no-audio -no-boot-anim -no-snapshot -no-metrics \
  -show-kernel -qemu -monitor unix:/tmp/qmon,server=on,wait=off \
  >>"$LOG" 2>&1 </dev/null &
disown || true

qpid=""
for i in $(seq 1 60); do
  qpid=""
  for p in $(pgrep -f 'qemu-system-x86' 2>/dev/null || true); do
    [ -r "/proc/$p/cmdline" ] || continue
    c=$(tr '\0' ' ' < "/proc/$p/cmdline" 2>/dev/null || true)
    case "$c" in *aosp_test*) qpid=$p; break ;; esac
  done
  [ -n "$qpid" ] && break
  sleep 1
done
echo "qpid=${qpid:-none}"
[ -n "$qpid" ] || { echo NO_QEMU; tail -40 "$LOG"; exit 1; }

nq=0
for p in $(pgrep -f 'qemu-system-x86' 2>/dev/null || true); do
  [ -r "/proc/$p/cmdline" ] || continue
  c=$(tr '\0' ' ' < "/proc/$p/cmdline" 2>/dev/null || true)
  case "$c" in *aosp_test*) nq=$((nq+1)) ;; esac
done
echo "qemu_count=$nq"
[ "$nq" -eq 1 ] || { echo "not_single $nq"; exit 1; }

for i in $(seq 1 60); do
  if ss -lnt | grep -q '127.0.0.1:5561'; then echo "listen i=$i"; break; fi
  kill -0 "$qpid" 2>/dev/null || { echo DIED; tail -50 "$LOG"; exit 1; }
  sleep 2
done

echo "=== watch boot (NO adb) 180s ==="
for i in 1 2 3 4 5 6; do
  sleep 30
  echo "--- t=$((i*30))s ---"
  grep -E 'metadata|adbd|sys.boot|boot_completed|InitUsers|fs_mgr|EXT4|panic|watchdog|Boot completed' "$LOG" | tail -30 || true
  if grep -q 'sys.boot_completed' "$LOG" 2>/dev/null; then echo SAW_BOOT_PROP; fi
  # detect progress past metadata wait
  if grep -q 'partition(s) not found after polling timeout: metadata' "$LOG"; then
    echo STILL_WAITING_METADATA
  fi
  if grep -qi 'boot_completed\|Starting service.*adbd\|init: starting service' "$LOG"; then
    echo SAW_INIT_PROGRESS
  fi
done

echo "=== tail ==="
tail -60 "$LOG"

# only now try ONE adb connect if listen and recvq clean
rq=$(ss -lnt | awk '/127.0.0.1:5561/{print $2; exit}')
echo "recvq=${rq:-?}"
if [ "${rq:-9}" -lt 3 ] 2>/dev/null; then
  adb start-server || true
  sleep 2
  timeout 10 adb connect 127.0.0.1:5561 || true
  sleep 5
  adb devices -l
  for i in $(seq 1 60); do
    st=$(adb -s "$SERIAL" get-state 2>/dev/null || echo none)
    bc=""
    [ "$st" = "device" ] && bc=$(adb -s "$SERIAL" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)
    [ $((i % 6)) -eq 0 ] && echo "i=$i st=$st boot=$bc"
    [ "$bc" = "1" ] && { echo BOOT_OK; break; }
    sleep 5
  done
  bc=$(adb -s "$SERIAL" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)
  echo "final_boot=$bc"
  if [ "$bc" = "1" ]; then
    fp=$(adb -s "$SERIAL" shell getprop ro.build.fingerprint | tr -d '\r')
    model=$(adb -s "$SERIAL" shell getprop ro.product.model | tr -d '\r')
    brand=$(adb -s "$SERIAL" shell getprop ro.product.brand | tr -d '\r')
    spoof=$(adb -s "$SERIAL" shell service check spoof | tr -d '\r')
    ip=$(adb -s "$SERIAL" shell ip route | awk '/src/{print $9; exit}' | tr -d '\r')
    REPORT=/root/verify_restore_report.txt
    {
      echo "date=$(date)"
      echo "boot=1"
      echo "fp=$fp"
      echo "model=$model"
      echo "brand=$brand"
      echo "spoof=$spoof"
      echo "ip=$ip"
      echo "ping_code=$(curl -s -o /dev/null -w '%{http_code}' --max-time 5 http://$ip:8765/ping || echo fail)"
      echo "restore_nonjson_code=$(curl -s -o /dev/null -w '%{http_code}' --max-time 5 -X POST http://$ip:8765/restore -H 'Content-Type: application/octet-stream' --data-binary notjson || echo fail)"
      echo "huge_cl_response=$(curl -s -o /dev/null -w '%{http_code}' --max-time 5 -X POST http://$ip:8765/restore -H 'Content-Type: application/json' -H 'Content-Length: 2097152' --data-binary '{\"path\":\"x\"}' || echo fail)"
      echo "restore_empty_code=$(curl -s -o /dev/null -w '%{http_code}' --max-time 5 -X POST http://$ip:8765/restore -H 'Content-Type: application/json' -d '{}' || echo fail)"
      echo "restore_missing=$(curl -s --max-time 5 -X POST http://$ip:8765/restore -H 'Content-Type: application/json' -d '{\"path\":\"/sdcard/nope.spoofpkg\"}' || echo fail)"
      printf 'TESTPKG' > /tmp/t.spoofpkg
      adb -s "$SERIAL" push /tmp/t.spoofpkg /sdcard/t.spoofpkg >/dev/null 2>&1 || true
      echo "restore_good=$(curl -s -w '|%{http_code}' --max-time 5 -X POST http://$ip:8765/restore -H 'Content-Type: application/json' -d '{\"path\":\"/sdcard/t.spoofpkg\"}' | tr '\n' ' ' || echo fail)"
      echo "ping_after=$(curl -s -o /dev/null -w '%{http_code}' --max-time 5 http://$ip:8765/ping || echo fail)"
    } | tee "$REPORT"
  else
    echo NOT_BOOTED
    tail -80 "$LOG"
    exit 2
  fi
else
  echo "recvq high skip adb"
  exit 3
fi

echo "=== DONE $(date) ==="
