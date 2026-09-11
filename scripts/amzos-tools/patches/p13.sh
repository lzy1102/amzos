#!/bin/bash
set -e
DST=/root/aosp/localstub/jsonlib/com/android/json/stream
echo "=== 搜索 MalformedJsonException ==="
FOUND=$(find /root/aosp/frameworks/base/core/java/android/util /root/aosp/libcore -maxdepth 6 -name "MalformedJsonException.java" 2>/dev/null | head -1)
if [ -n "$FOUND" ]; then
  echo "found: $FOUND"
  HEAD=$(head -3 "$FOUND" | grep "^package")
  echo "$HEAD"
  PKG=$(echo "$HEAD" | sed "s/^package //; s/;//; s/ .*//")
  sed "s|^package $PKG;|package com.android.json.stream;|" "$FOUND" > "$DST/MalformedJsonException.java"
else
  echo "(源不存在，写最小实现)"
  cat > "$DST/MalformedJsonException.java" <<'JAVAEOF'
package com.android.json.stream;

import java.io.IOException;

final class MalformedJsonException extends IOException {
    MalformedJsonException(String msg) {
        super(msg);
    }

    MalformedJsonException(String msg, Throwable throwable) {
        super(msg, throwable);
    }
}
JAVAEOF
fi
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
