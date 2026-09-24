#!/system/bin/sh
# Guest-side /restore verification for AMZOS spoof HTTP API (port 8765).
# Runs as an init oneshot service after sys.boot_completed=1, talks to
# 127.0.0.1:8765 via toybox nc (loopback, no adb/host networking needed).
# stdout/stderr go to kmsg via stdio_to_kmsg; host reads /root/emu_klog.log.
echo "SPOOF_VERIFY_BEGIN"
TB=/system/bin/toybox
{
CURLREADY=0
i=1
while [ "$i" -le 60 ]; do
  if printf "GET /ping HTTP/1.0\r\nHost: x\r\n\r\n" | "$TB" nc -w 5 127.0.0.1 8765 2>/dev/null | "$TB" grep -q '"status"'; then
    CURLREADY=1
    break
  fi
  sleep 5
  i=$((i + 1))
done
echo "WAIT_OK=$CURLREADY"
if [ "$CURLREADY" != "1" ]; then
  echo "SPOOF_VERIFY_FAIL_NOPING"
  exit 1
fi
echo "--- ping ---"
printf "GET /ping HTTP/1.0\r\nHost: x\r\n\r\n" | "$TB" nc -w 10 127.0.0.1 8765
echo "--- info ---"
printf "GET /info HTTP/1.0\r\nHost: x\r\n\r\n" | "$TB" nc -w 10 127.0.0.1 8765
echo "--- restore_415 ---"
BODY415="hello"
LEN415=$(printf "%s" "$BODY415" | "$TB" wc -c)
{ printf "POST /restore HTTP/1.0\r\nHost: x\r\nContent-Type: text/plain\r\nContent-Length: %s\r\n\r\n%s" "$LEN415" "$BODY415"; } | "$TB" nc -w 10 127.0.0.1 8765
echo "--- restore_400 ---"
BODY400="{}"
LEN400=$(printf "%s" "$BODY400" | "$TB" wc -c)
{ printf "POST /restore HTTP/1.0\r\nHost: x\r\nContent-Type: application/json\r\nContent-Length: %s\r\n\r\n%s" "$LEN400" "$BODY400"; } | "$TB" nc -w 10 127.0.0.1 8765
echo "--- restore_413 ---"
# 服务端只看 Content-Length 头（>1MB 即 413，不读 body），直接谎报长度即可覆盖该分支
{ printf "POST /restore HTTP/1.0\r\nHost: x\r\nContent-Type: application/json\r\nContent-Length: 2000000\r\n\r\n{}"; } | "$TB" nc -w 10 127.0.0.1 8765 | "$TB" head -c 600
echo ""
echo "--- backup ---"
BODYB="{\"path\":\"/sdcard/verify.spoofpkg\",\"packages\":[]}"
LENB=$(printf "%s" "$BODYB" | "$TB" wc -c)
RESP=$( { printf "POST /backup HTTP/1.0\r\nHost: x\r\nContent-Type: application/json\r\nContent-Length: %s\r\n\r\n%s" "$LENB" "$BODYB"; } | "$TB" nc -w 60 127.0.0.1 8765 )
echo "$RESP"
BP=$(printf "%s" "$RESP" | /system/bin/grep -o '"path":"[^"]*"' | /system/bin/head -n 1 | /system/bin/cut -d '"' -f 4)
echo "BACKUP_PATH=$BP"
if [ -z "$BP" ]; then
  echo "SPOOF_VERIFY_FAIL_NOBACKUPPATH"
  exit 1
fi
echo "--- restore_200 ---"
BODYR=$(printf '{"path":"%s"}' "$BP")
LENR=$(printf "%s" "$BODYR" | "$TB" wc -c)
{ printf "POST /restore HTTP/1.0\r\nHost: x\r\nContent-Type: application/json\r\nContent-Length: %s\r\n\r\n%s" "$LENR" "$BODYR"; } | "$TB" nc -w 60 127.0.0.1 8765
echo "--- ping_after ---"
printf "GET /ping HTTP/1.0\r\nHost: x\r\n\r\n" | "$TB" nc -w 10 127.0.0.1 8765
echo "--- download ---"
BP_URL=$(printf "%s" "$BP" | "$TB" tr -d '\\')
echo "DOWNLOAD_PATH=$BP_URL"
printf "GET /download?path=%s HTTP/1.0\r\nHost: x\r\n\r\n" "$BP_URL" | "$TB" nc -w 30 127.0.0.1 8765 | "$TB" head -c 300
echo ""
echo "--- notfound ---"
printf "GET /nope HTTP/1.0\r\nHost: x\r\n\r\n" | "$TB" nc -w 10 127.0.0.1 8765
echo "--- netstate ---"
sleep 2
"$TB" cat /sys/class/net/eth0/operstate 2>&1 || echo no_eth0_operstate
sleep 2
"$TB" cat /sys/class/net/eth0/carrier 2>&1 || true
sleep 1
"$TB" cat /sys/class/net/eth0/address 2>&1 || true
sleep 2
echo "--- route ---"
sleep 1
"$TB" cat /proc/net/route 2>&1 || echo no_route
sleep 2
echo "--- tcp listen (5555=15B3,8765=223D) ---"
sleep 1
"$TB" cat /proc/net/tcp 2>/dev/null | /system/bin/grep -iE "15B3|223D" | "$TB" head -6 || echo no_listen_match
sleep 2
echo "--- dev counters ---"
sleep 1
ETH0LINE=$("$TB" cat /proc/net/dev 2>/dev/null | /system/bin/grep eth0 || echo NOLINE)
echo "ETH0STATS=$ETH0LINE"
sleep 2
echo "--- fib local addrs ---"
sleep 1
HASIP=$("$TB" cat /proc/net/fib_trie 2>/dev/null | /system/bin/grep -c "10\.0\.2\.15" || echo 0)
echo "HAS_10_0_2_15=$HASIP"
echo "--- lease ---"
/system/bin/getprop 2>/dev/null | /system/bin/grep -iE "dhcp|eth0|net\.dns|gateway" | "$TB" head -20 || echo no_lease_props
echo "--- routewait ---"
ri=1
while [ "$ri" -le 12 ]; do
  if "$TB" cat /proc/net/route 2>/dev/null | /system/bin/grep -q "00000000"; then echo "ROUTE_OK i=$ri"; break; fi
  sleep 5
  ri=$((ri + 1))
done
echo "--- gw80 ---"
printf "GET / HTTP/1.0\r\nHost: x\r\n\r\n" | "$TB" nc -w 6 10.0.2.2 80 2>&1 | "$TB" head -c 200 || echo gw_fail
echo ""
echo "SPOOF_VERIFY_END"
} 2>&1 | { "$TB" tee /data/local/tmp/verify_out.txt 2>/dev/null || /system/bin/cat; }
exit 0
