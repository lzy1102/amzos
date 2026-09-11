#!/bin/bash
set -e
echo "=== 创建本地 jsonlib 存根（复制+重包名）==="
SRC=/root/aosp/frameworks/base/core/java/android/util
DST=/root/aosp/localstub/jsonlib/com/android/json/stream
mkdir -p "$DST"
for f in JsonReader JsonWriter JsonToken; do
  [ -f "$SRC/$f.java" ] || { echo "FATAL: $SRC/$f.java 不存在"; exit 1; }
  sed "s|^package android\.util;|package com.android.json.stream;|" "$SRC/$f.java" > "$DST/$f.java"
done
ls -la "$DST"
cat > /root/aosp/localstub/jsonlib/Android.bp <<'BPEOF'
// 本地存根：为宿主工具提供缺失的 com.android.json.stream 流式 JSON 类。
// 源自 frameworks/base/core/java/android/util 的同名实现，仅改包名。
filegroup {
    name: "android-json-stream-stub-srcs",
    srcs: ["com/android/json/stream/*.java"],
}

java_library_host {
    name: "jsonlib",
    srcs: [":android-json-stream-stub-srcs"],
}
BPEOF
echo "bp_created"
cd /root/aosp
systemctl stop aospr13 2>/dev/null || true
systemctl reset-failed aospr13 2>/dev/null || true
pkill -9 -f "[s]oong_ui" 2>/dev/null || true
sleep 1
rm -f out/.lock
systemd-run --collect --unit=aospr14 --setenv=PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin bash /root/auto_build_loop.sh
sleep 5
echo "svc=$(systemctl is-active aospr14 2>/dev/null)"
date "+%T"
