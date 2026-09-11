#!/bin/bash
set -e
systemctl stop aospr12 2>/dev/null || true
systemctl reset-failed aospr12 2>/dev/null || true
systemctl stop aospr13 2>/dev/null || true
systemctl reset-failed aospr13 2>/dev/null || true
pkill -9 -f "[s]oong_ui" 2>/dev/null || true
sleep 1
echo "=== 广域搜索 Manifest.java ==="
CANDS=$(find /root/aosp/frameworks/base -maxdepth 6 -name "Manifest.java" 2>/dev/null | grep -v tests | head -10)
echo "$CANDS"
TARGET=""
for c in $CANDS; do
  if grep -q "public static final class permission" "$c" 2>/dev/null; then TARGET="$c"; break; fi
done
if [ -n "$TARGET" ]; then
  echo "TARGET=$TARGET"
  python3 - "$TARGET" <<'PYEOF'
import sys
mp=sys.argv[1]
s=open(mp).read()
if "MANAGE_SPOOF" in s:
    print("已存在，跳过")
else:
    anchor="public static final class permission {"
    s=s.replace(anchor, anchor+"\n\n        public static final String MANAGE_SPOOF = \"android.permission.MANAGE_SPOOF\";",1)
    open(mp,"w").write(s)
    print("INJECTED into",mp)
PYEOF
else
  echo "未找到含 permission 类的 Manifest.java -> 改为剥离注解"
  grep -rl "@RequiresPermission(android.Manifest.permission.MANAGE_SPOOF)" /root/aosp/frameworks/base/core/java/android/spoof/ /root/aosp/frameworks/base/services/core/java/com/android/server/spoof/ 2>/dev/null | while read f; do
    sed -i "/@RequiresPermission(android.Manifest.permission.MANAGE_SPOOF)/d" "$f"
    echo "stripped: $f"
  done
fi
cd /root/aosp
rm -f out/.lock
systemd-run --collect --unit=aospr13 --setenv=PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin bash /root/auto_build_loop.sh
sleep 5
echo "svc=$(systemctl is-active aospr13 2>/dev/null)"
date "+%T"
