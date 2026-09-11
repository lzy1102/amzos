#!/bin/bash
set -e
echo "=== 目录存在性验证 ==="
for d in cts vts test tools; do
  [ -d /root/aosp/$d ] && echo "$d EXISTS" || echo "$d MISSING"
done
echo "=== 变量定义搜索 ==="
grep -rn "COMPATIBILITY_TESTCASES_OUT_" /root/aosp/build/make/core/main.mk | head -3
cd /root/aosp
python3 <<"PYEOF"
p="build/make/core/main.mk"
s=open(p).read()
old="$$" + "(eval my_testcases := $$" + "(COMPATIBILITY_TESTCASES_OUT_$(suite))))"
# 用精确行匹配而非拼接猜测：直接按行处理
lines=s.split("\n")
hits=[i for i,l in enumerate(lines) if "COMPATIBILITY_TESTCASES_OUT_" in l and "my_testcases" in l]
assert len(hits)==1, "hits=%d" % len(hits)
i=hits[0]
orig=lines[i]
new=orig.replace(
  "$$(COMPATIBILITY_TESTCASES_OUT_$(suite))",
  "$(if $(strip $(COMPATIBILITY_TESTCASES_OUT_$(suite))),$(COMPATIBILITY_TESTCASES_OUT_$(suite)),$(HOST_OUT_TESTCASES))"
)
assert new!=orig, "replace produced no change"
lines[i]=new
open(p,"w").write("\n".join(lines))
print("PATCHED line %d:" % (i+1))
print("OLD:", orig.strip())
print("NEW:", lines[i].strip())
PYEOF
systemctl stop aospr7 2>/dev/null || true
systemctl reset-failed aospr7 2>/dev/null || true
pkill -9 -f "[s]oong_ui" 2>/dev/null || true
pkill -9 -f "[k]ati" 2>/dev/null || true
sleep 1
rm -f out/.lock
systemd-run --collect --unit=aospr8 --setenv=PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin bash /root/auto_build_loop.sh
sleep 5
echo "svc=$(systemctl is-active aospr8 2>/dev/null)"
date "+%T"
