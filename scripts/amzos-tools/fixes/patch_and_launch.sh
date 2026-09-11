#!/bin/bash
set -e
cd /root/aosp/build/blueprint
cp bootstrap/bootstrap.go /root/bootstrap.go.bak
python3 <<PY
p="bootstrap/bootstrap.go"
s=open(p).read()
old="\x60env -i \$env \"\$\$BUILDER\"\x60 +"
new="\x60env -i \$env GOMEMLIMIT=8GiB GOGC=50 \"\$\$BUILDER\"\x60 +"
cnt=s.count(old)
assert cnt==1, "match_count=%d" % cnt
open(p,"w").write(s.replace(old,new))
print("PATCHED OK")
PY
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
