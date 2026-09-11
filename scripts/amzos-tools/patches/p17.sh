#!/bin/bash
set -e
cd /root/aosp
python3 <<'PYEOF'
BASE = "/root/aosp/frameworks/base/services/core/java/com/android/server/spoof/"
# Fix 1: readInterfaceDescriptor -> readString
p1 = BASE + "PlayIntegritySpoofHook.java"
s = open(p1).read()
old1 = "data.readInterfaceDescriptor();"
assert s.count(old1) == 1, "fix1 count=%d" % s.count(old1)
s = s.replace(old1, "data.readString();")
open(p1, "w").write(s)
print("fix1 OK (readString)")
# Fix 2+3: SpoofManagerService
p2 = BASE + "SpoofManagerService.java"
s2 = open(p2).read()
tgt = "android.Manifest.permission.MANAGE_SPOOF"
cnt = s2.count(tgt)
assert cnt >= 1, "fix2 count=%d" % cnt
s2 = s2.replace(tgt, "\"android.permission.MANAGE_SPOOF\"")
if "import java.util.Set;" not in s2:
    anchor = "import java.io.FileDescriptor;"
    assert anchor in s2
    s2 = s2.replace(anchor, anchor + "\nimport java.util.Set;", 1)
open(p2, "w").write(s2)
print("fix2+3 OK (literal=%d, Set import added)" % cnt)
PYEOF
systemctl stop aospr21 2>/dev/null || true
systemctl reset-failed aospr21 2>/dev/null || true
pkill -9 -f "[s]oong_ui" 2>/dev/null || true
sleep 1
rm -f out/.lock
systemd-run --collect --unit=aospr22 --setenv=PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin bash /root/auto_build_loop.sh
sleep 5
echo "svc=$(systemctl is-active aospr22 2>/dev/null)"
date "+%T"
