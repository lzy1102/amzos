#!/bin/bash
set -e
systemctl stop aospr12 2>/dev/null || true
systemctl reset-failed aospr12 2>/dev/null || true
pkill -9 -f "[s]oong_ui" 2>/dev/null || true
sleep 1
echo "=== 定位 Manifest.java ==="
MP=$(find /root/aosp/frameworks/base/core/java/android -maxdepth 1 -name "Manifest.java" | head -1)
echo "found: $MP"
[ -n "$MP" ] || { echo "FATAL: Manifest.java 不存在"; exit 1; }
XML=$(find /root/aosp/frameworks/base/core/res -maxdepth 1 -name "AndroidManifest.xml" | head -1)
echo "found: $XML"
[ -n "$XML" ] || { echo "FATAL: res AndroidManifest.xml 不存在"; exit 1; }
python3 - "$MP" "$XML" <<'PYEOF'
import sys
mp, xmlp = sys.argv[1], sys.argv[2]
s = open(mp).read()
if "MANAGE_SPOOF" in s:
    print("Manifest.java: 已存在，跳过")
else:
    anchor = "public static final class permission {"
    assert anchor in s, "anchor not found"
    s = s.replace(anchor, anchor + "\n\n        public static final String MANAGE_SPOOF = \"android.permission.MANAGE_SPOOF\";", 1)
    open(mp, "w").write(s)
    print("Manifest.java: 已注入")
s2 = open(xmlp).read()
if "MANAGE_SPOOF" in s2:
    print("res xml: 已存在，跳过")
else:
    idx = s2.find('<permission android:name="android.permission.')
    assert idx >= 0
    ls = s2.rfind("\n", 0, idx) + 1
    decl = ('  <!-- spoof manage permission -->\n'
            '  <permission android:name="android.permission.MANAGE_SPOOF"\n'
            '      android:protectionLevel="signature" />\n\n')
    s2 = s2[:ls] + decl + s2[ls:]
    open(xmlp, "w").write(s2)
    print("res xml: 已声明")
PYEOF
cd /root/aosp
rm -f out/.lock
systemd-run --collect --unit=aospr13 --setenv=PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin bash /root/auto_build_loop.sh
sleep 5
echo "svc=$(systemctl is-active aospr13 2>/dev/null)"
date "+%T"
