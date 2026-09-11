#!/bin/bash
set -e
cd /root/aosp
python3 <<'PYEOF'
p="build/make/core/main.mk"
s=open(p).read()
# 1) 恢复原始条件表达式（撤销回退补丁）
old_line='          $(eval my_testcases := $(if $(strip $(COMPATIBILITY_TESTCASES_OUT_$(suite))),$(COMPATIBILITY_TESTCASES_OUT_$(suite)),$(HOST_OUT_TESTCASES))))'
new_line='          $(eval my_testcases := $$(COMPATIBILITY_TESTCASES_OUT_$(suite))))'
assert s.count(old_line)==1, "line1 count=%d" % s.count(old_line)
s=s.replace(old_line,new_line)
# 2) 从套件处理列表剔除缺失仓库的套件
old_list="$(foreach suite,general-tests device-tests vts tvts art-host-tests host-unit-tests,"
new_list="$(foreach suite,general-tests device-tests art-host-tests host-unit-tests,"
assert s.count(old_list)==1, "list count=%d" % s.count(old_list)
s=s.replace(old_list,new_list)
open(p,"w").write(s)
print("PATCHED OK: restored original cond + removed vts/tvts from suite list")
PYEOF
grep -n "foreach suite," build/make/core/main.mk | head -1
systemctl stop aospr8 2>/dev/null || true
systemctl reset-failed aospr8 2>/dev/null || true
pkill -9 -f "[s]oong_ui" 2>/dev/null || true
pkill -9 -f "[k]ati" 2>/dev/null || true
sleep 1
rm -f out/.lock
systemd-run --collect --unit=aospr9 --setenv=PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin bash /root/auto_build_loop.sh
sleep 5
echo "svc=$(systemctl is-active aospr9 2>/dev/null)"
date "+%T"
