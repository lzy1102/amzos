#!/bin/bash
set -e
cd /root/aosp
python3 <<'PYEOF'
# ---- Fix 1: GaidSpoofHook.FakeGaidBinder 补 shellCommand ----
p1 = "frameworks/base/core/java/android/spoof/GaidSpoofHook.java"
s = open(p1).read()
anchor = '        @Override public boolean unlinkToDeath(DeathRecipient recipient, int flags) { return false; }\n'
assert s.count(anchor) == 1, "unlinkToDeath anchor count=%d" % s.count(anchor)
stub = (
    '        @Override\n'
    '        public void shellCommand(java.io.FileDescriptor in,\n'
    '                java.io.FileDescriptor out, java.io.FileDescriptor err,\n'
    '                String[] args, android.os.ShellCallback callback,\n'
    '                android.os.ResultReceiver resultReceiver) {\n'
    '            // GAID 伪造 binder 不响应 shell 命令\n'
    '            if (resultReceiver != null) resultReceiver.send(0, null);\n'
    '        }\n'
)
s = s.replace(anchor, anchor + stub, 1)
open(p1, "w").write(s)
print("fix1 OK (shellCommand stub added)")

# ---- Fix 2: ContextImpl 调用签名适配 ----
p2 = "frameworks/base/core/java/android/app/ContextImpl.java"
s2 = open(p2).read()
old2 = (
    "        if (PlayIntegritySpoofHook.isPlayIntegrityService(service)) {\n"
    "            android.os.IBinder fake = PlayIntegritySpoofHook.interceptBindService(service);\n"
    "            if (fake != null) {\n"
    "                return true;\n"
    "            }\n"
    "        }"
)
assert old2 in s2, "contextimpl block not found"
new2 = (
    "        if (PlayIntegritySpoofHook.isPlayIntegrityService(service)) {\n"
    "            String spoofPkg = service.getPackage() != null ? service.getPackage()\n"
    "                    : (service.getComponent() != null\n"
    "                       ? service.getComponent().getPackageName() : null);\n"
    "            if (PlayIntegritySpoofHook.interceptBindService(spoofPkg, conn)) {\n"
    "                return true;\n"
    "            }\n"
    "        }"
)
s2 = s2.replace(old2, new2, 1)
open(p2, "w").write(s2)
print("fix2 OK (signature adapted)")
PYEOF
systemctl stop aospr27 2>/dev/null || true
systemctl reset-failed aospr27 2>/dev/null || true
pkill -9 -f "[s]oong_ui" 2>/dev/null || true
sleep 1
rm -f out/.lock
systemd-run --collect --unit=aospr28 --setenv=PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin bash /root/auto_build_loop.sh
sleep 5
echo "svc=$(systemctl is-active aospr28 2>/dev/null)"
date "+%T"
