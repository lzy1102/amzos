#!/bin/bash
set -e
echo "=== Tethering/apex 150-165 行（修改前）==="
sed -n "150,165p" /root/aosp/packages/modules/Connectivity/Tethering/apex/Android.bp
python3 <<'PYEOF'
p = "/root/aosp/packages/modules/Connectivity/Tethering/apex/Android.bp"
lines = open(p).read().split("\n")
done = False
for i, l in enumerate(lines):
    if "com.android.tethering-bootclasspath-fragment" in l and "name:" in l:
        for j in range(i+1, min(i+10, len(lines))):
            if "enabled: false" in lines[j]:
                lines[j] = lines[j].replace("enabled: false", "enabled: true")
                print("PATCHED line %d: %s" % (j+1, lines[j].strip()))
                done = True
                break
            if lines[j].strip().startswith("}"):
                break
        break
assert done, "fragment enabled:false not found"
open(p, "w").write("\n".join(lines))
PYEOF
echo "=== 预防性侦察：其余 disabled 模块性质 ==="
echo "--- nearby/service:55-68 ---"
sed -n "55,68p" /root/aosp/packages/modules/Connectivity/nearby/service/Android.bp 2>/dev/null | head -8
echo "--- remoteauth/service:50-62 ---"
sed -n "50,62p" /root/aosp/packages/modules/Connectivity/remoteauth/service/Android.bp 2>/dev/null | head -8
cd /root/aosp
systemctl stop aospr29 2>/dev/null || true
systemctl reset-failed aospr29 2>/dev/null || true
pkill -9 -f "[s]oong_ui" 2>/dev/null || true
sleep 1
rm -f out/.lock
systemd-run --collect --unit=aospr30 --setenv=PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin bash /root/auto_build_loop.sh
sleep 5
echo "svc=$(systemctl is-active aospr30 2>/dev/null)"
date "+%T"
