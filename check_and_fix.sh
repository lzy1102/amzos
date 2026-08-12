#!/bin/bash
echo "=== AUTO_FIX STATUS ==="
ps -p 1274329 -o pid,etime,cmd 2>/dev/null
echo "=== STDOUT TAIL ==="
tail -15 /root/auto_fix_build_stdout.log 2>/dev/null
echo "=== ERRORS IN LOG ==="
grep -c 'newer SDK' /root/build_auto.log 2>/dev/null
echo "=== UNIQUE APEX MODULES WITH SDK CONFLICT ==="
grep -o 'for "[^"]*": newer SDK' /root/build_auto.log 2>/dev/null | sed 's/for "//;s/": newer SDK//' | sort -u
echo "=== STOP AUTO_FIX ==="
kill 1274329 2>/dev/null
pkill -f auto_fix_build.py 2>/dev/null
sleep 3
echo "=== RUN FIX SCRIPT ==="
python3 /root/fix_sdk_conflicts.py
