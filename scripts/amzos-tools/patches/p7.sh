#!/bin/bash
echo "=== spoof 引用的全部权限常量 ==="
grep -rhn "Manifest\.permission\.[A-Z_]*" /root/aosp/frameworks/base/core/java/android/spoof/ /root/aosp/frameworks/base/services/core/java/com/android/server/spoof/ 2>/dev/null | grep -oE "Manifest\.permission\.[A-Z_]+" | sort -u
cd /root/aosp || exit 1
python3 <<'PYEOF'
import re, sys
# 1) Manifest.java 注入常量
p = "frameworks/base/core/java/android/Manifest.java"
s = open(p).read()
if "MANAGE_SPOOF" in s:
    print("Manifest.java: 已存在，跳过")
else:
    anchor = "public static final class permission {"
    assert anchor in s, "anchor not found in Manifest.java"
    ins = anchor + "\n\n        public static final String MANAGE_SPOOF = \"android.permission.MANAGE_SPOOF\";"
    s = s.replace(anchor, ins, 1)
    open(p, "w").write(s)
    print("Manifest.java: 已注入 MANAGE_SPOOF")
# 2) core/res/AndroidManifest.xml 权限声明
p2 = "frameworks/base/core/res/AndroidManifest.xml"
s2 = open(p2).read()
if "MANAGE_SPOOF" in s2:
    print("AndroidManifest.xml: 已存在，跳过")
else:
    idx = s2.find('<permission android:name="android.permission.')
    assert idx >= 0, "no permission tag found"
    line_start = s2.rfind("\n", 0, idx) + 1
    decl = ('  <!-- 改机系统管理权限 -->\n'
            '  <permission android:name="android.permission.MANAGE_SPOOF"\n'
            '      android:protectionLevel="signature" />\n\n')
    s2 = s2[:line_start] + decl + s2[line_start:]
    open(p2, "w").write(s2)
    print("AndroidManifest.xml: 已声明 MANAGE_SPOOF")
PYEOF
systemctl stop aospr11 2>/dev/null || true
systemctl reset-failed aospr11 2>/dev/null || true
pkill -9 -f "[s]oong_ui" 2>/dev/null || true
pkill -9 -f "[k]ati" 2>/dev/null || true
sleep 1
rm -f out/.lock
systemd-run --collect --unit=aospr12 --setenv=PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin bash /root/auto_build_loop.sh
sleep 5
echo "svc=$(systemctl is-active aospr12 2>/dev/null)"
date "+%T"
