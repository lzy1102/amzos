#!/bin/bash
echo "=== 部署 MalformedJsonException（修正版）==="
SRC=/root/aosp/frameworks/base/core/java/android/util/MalformedJsonException.java
[ -f "$SRC" ] || { echo "FATAL: src missing"; exit 1; }
DST=/root/aosp/localstub/jsonlib/com/android/json/stream
sed "s|^package android\.util;|package com.android.json.stream;|" "$SRC" > "$DST/MalformedJsonException.java"
ls "$DST"
cd /root/aosp
systemctl stop aospr15 2>/dev/null || true
systemctl reset-failed aospr15 2>/dev/null || true
pkill -9 -f "[s]oong_ui" 2>/dev/null || true
sleep 1
rm -f out/.lock
systemd-run --collect --unit=aospr16 --setenv=PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin bash /root/auto_build_loop.sh
sleep 5
echo "svc=$(systemctl is-active aospr16 2>/dev/null)"
date "+%T"
