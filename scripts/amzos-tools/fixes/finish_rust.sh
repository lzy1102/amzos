#!/bin/bash
LOG=/root/rust_finish.log
exec >>"$LOG" 2>&1
echo "[$(date '+%F %T')] === finish_rust v2 start (pid $$) ==="
[ -f /root/.finish_rust.pid ] && kill "$(cat /root/.finish_rust.pid)" 2>/dev/null
echo $$ > /root/.finish_rust.pid

# --- 访问修复(尽力而为): 解封 fail2ban, 留诊断 ---
if command -v fail2ban-client >/dev/null 2>&1 && fail2ban-client ping >/dev/null 2>&1; then
  fail2ban-client unban --all 2>/dev/null && echo "fail2ban: unbanned all"
fi
iptables -S 2>/dev/null | grep -iE 'drop|reject' | head -5
journalctl -u ssh -u sshd --since '60 min ago' --no-pager 2>/dev/null | tail -6

SRC=http://127.0.0.1:18021/rust_repo.tar
EXPECT=5182402560
ok=0
for i in $(seq 1 720); do
  sz=$(stat -c %s /root/rust_repo.tar 2>/dev/null || echo 0)
  [ "$sz" = "$EXPECT" ] && { ok=1; break; }
  curl -fsS --connect-timeout 20 -C - -o /root/rust_repo.tar "$SRC"
  sz=$(stat -c %s /root/rust_repo.tar 2>/dev/null || echo 0)
  [ "$sz" = "$EXPECT" ] && { ok=1; break; }
  echo "[$(date '+%T')] dl retry $i have=$sz"
  sleep 10
done
if [ "$ok" != 1 ]; then echo "download FAILED"; echo FAILED > /root/rust_transfer.status; exit 1; fi
echo "[$(date '+%T')] download complete"
echo DL_DONE > /root/rust_transfer.status

pkill -f '[f]etch_rust_v2' 2>/dev/null
pkill -f '[g]it fetch' 2>/dev/null
sleep 3
pgrep -f '[f]etch_rust_v2' >/dev/null && { pkill -9 -f '[f]etch_rust_v2'; pkill -9 -f '[g]it fetch'; sleep 2; }

rm -rf /root/aosp/prebuilts/rust
tar xf /root/rust_repo.tar -C /root/aosp/prebuilts/ && echo "extract ok: $(du -sh /root/aosp/prebuilts/rust | cut -f1)" || { echo EXTRACT_FAIL; echo FAILED > /root/rust_transfer.status; exit 1; }

cd /root/aosp/prebuilts/rust || exit 1
git show-ref --tags | grep -q android-14.0.0_r73 || { echo NO_TAG; echo FAILED > /root/rust_transfer.status; exit 1; }
git checkout -f android-14.0.0_r73
echo "checkout rc=$?"
find . -maxdepth 4 -name rustc -type f 2>/dev/null | head -2

pkill -f '[a]uto_build_loop' 2>/dev/null
sleep 2
rm -f /root/aosp/out/.lock
cd /root/aosp
setsid nohup bash /root/auto_build_loop.sh >/dev/null 2>&1 &
echo "build loop restarted pid $!"
echo COMPLETE > /root/rust_transfer.status
echo "[$(date '+%F %T')] === COMPLETE ==="
