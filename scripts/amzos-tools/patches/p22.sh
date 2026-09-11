#!/bin/bash
set -e
cd /root/aosp
python3 <<'PYEOF'
p = "frameworks/base/services/java/com/android/server/SystemServer.java"
s = open(p).read()
old = (
    '        // === 改机服务注册 ===\n'
    '        t = new TimingsAndLog(TAG, "StartSpoofManagerService");\n'
    '        try {\n'
    '            mSystemServiceManager.startService(SpoofManagerService.class);\n'
    '        } catch (Throwable e) {\n'
    '            reportWbf("starting SpoofManagerService", e);\n'
    '        }\n'
    '        t.traceEnd();'
)
assert old in s, "spoof registration block not found"
new = (
    '        // === 改机服务注册 ===\n'
    '        try {\n'
    '            SpoofManagerService svc = new SpoofManagerService(mContext);\n'
    '            ServiceManager.addService("spoof", svc);\n'
    '        } catch (Throwable e) {\n'
    '            reportWtf("starting SpoofManagerService", e);\n'
    '        }'
)
s = s.replace(old, new, 1)
open(p, "w").write(s)
print("PATCHED OK")
PYEOF
systemctl stop aospr30 2>/dev/null || true
systemctl reset-failed aospr30 2>/dev/null || true
pkill -9 -f "[s]oong_ui" 2>/dev/null || true
sleep 1
rm -f out/.lock
systemd-run --collect --unit=aospr31 --setenv=PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin bash /root/auto_build_loop.sh
sleep 5
echo "svc=$(systemctl is-active aospr31 2>/dev/null)"
date "+%T"
