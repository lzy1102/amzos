#!/bin/bash
set -e
UTIL=/root/aosp/frameworks/base/core/java/android/util
INTUTIL=/root/aosp/frameworks/base/core/java/com/android/internal/util
DST=/root/aosp/localstub/jsonlib/com/android/json/stream
echo "=== 补拷依赖文件 ==="
for f in JsonScope; do
  [ -f "$UTIL/$f.java" ] || { echo "FATAL: 缺 $f"; exit 1; }
  sed "s|^package android\.util;|package com.android.json.stream;|" "$UTIL/$f.java" > "$DST/$f.java"
done
[ -f "$INTUTIL/StringPool.java" ] && sed "s|^package com\.android\.internal\.util;|package com.android.json.stream;|" "$INTUTIL/StringPool.java" > "$DST/StringPool.java" || echo "(StringPool 源不存在，稍后看报错)"
ls "$DST"
echo "=== 剥离 ravenwood 注解/导入 ==="
sed -i "/[r]avenwood/d" $DST/*.java
echo "=== 同包化后移除多余 import ==="
sed -i "/^import com\.android\.internal\.util\.StringPool;$/d" $DST/*.java
sed -i "/^import com\.android\.json\.stream\./d" $DST/*.java
echo "=== 剩余外部 import 清单 ==="
grep -h "^import" $DST/*.java | grep -vE "java\.(io|util|lang|net)|javax" | sort -u | head -10 || echo "(仅JDK)"
cd /root/aosp
systemctl stop aospr14 2>/dev/null || true
systemctl reset-failed aospr14 2>/dev/null || true
pkill -9 -f "[s]oong_ui" 2>/dev/null || true
sleep 1
rm -f out/.lock
systemd-run --collect --unit=aospr15 --setenv=PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin bash /root/auto_build_loop.sh
sleep 5
echo "svc=$(systemctl is-active aospr15 2>/dev/null)"
date "+%T"
