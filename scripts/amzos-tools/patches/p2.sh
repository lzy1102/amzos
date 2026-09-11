#!/bin/bash
set -e
cd /root/aosp/build/blueprint
cp bootstrap/bootstrap.go /root/bootstrap.go.bak3
python3 <<"PYEOF"
p="bootstrap/bootstrap.go"
s=open(p).read()
old=\x27`env -i $env "$$BUILDER" ` +\x27
new=\x27`env -i $env GOMEMLIMIT=8GiB GOGC=50 "$$BUILDER" ` +\x27
cnt=s.count(old)
assert cnt==1, "count=%d" % cnt
open(p,"w").write(s.replace(old,new))
print("PATCHED OK")
PYEOF
grep -n "GOMEMLIMIT" bootstrap/bootstrap.go | head -2
cd /root/aosp
systemctl stop aospr4 2>/dev/null || true
systemctl reset-failed aospr4 2>/dev/null || true
rm -f out/.lock
systemd-run --collect --unit=aospr5 --setenv=PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin bash /root/auto_build_loop.sh
sleep 5
echo "svc=$(systemctl is-active aospr5 2>/dev/null)"
tail -1 /root/auto_build_loop.log
date "+%T"
