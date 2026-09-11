#!/bin/bash
set -e
echo "=== 验证 libcore json stream 目录 ==="
DIR=/root/aosp/libcore/luni/src/main/java/com/android/json/stream
ls "$DIR" 2>/dev/null | head -8
COUNT=$(ls $DIR/*.java 2>/dev/null | wc -l)
echo "java_files=$COUNT"
[ "$COUNT" -ge 2 ] || { echo "FATAL: 源文件不足"; exit 1; }
echo "=== 创建 jsonlib 宿主模块 ==="
cat > "$DIR/host_jsonlib.bp" <<'BPEOF'
// Local host wrapper exposing libcore streaming JSON classes to host tools.
filegroup {
    name: "android-json-stream-host-srcs",
    srcs: ["*.java"],
}

java_library_host {
    name: "jsonlib",
    srcs: [":android-json-stream-host-srcs"],
}
BPEOF
echo "bp_created"
cd /root/aosp
systemctl stop aospr13 2>/dev/null || true
systemctl reset-failed aospr13 2>/dev/null || true
pkill -9 -f "[s]oong_ui" 2>/dev/null || true
pkill -9 -f "[k]ati" 2>/dev/null || true
sleep 1
rm -f out/.lock
systemd-run --collect --unit=aospr14 --setenv=PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin bash /root/auto_build_loop.sh
sleep 5
echo "svc=$(systemctl is-active aospr14 2>/dev/null)"
date "+%T"
