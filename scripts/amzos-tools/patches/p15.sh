#!/bin/bash
echo "=== KeystoreSpoofHook.java 28-36 行（cat -A 显示隐藏字符）==="
sed -n "28,36p" /root/aosp/frameworks/base/services/core/java/com/android/server/spoof/KeystoreSpoofHook.java | cat -A | head -12
echo "=== 分片 list 定位 ==="
BASE=$(find /root/aosp/out/soong/.intermediates/frameworks/base/services/core/services.core.unboosted -type d -name "srcjars" 2>/dev/null | grep "jar31" | head -1)
echo "srcjars_dir=$BASE"
if [ -n "$BASE" ] && [ -f "$BASE/list" ]; then
  echo "--- list 总行数 ---"; wc -l < "$BASE/list"
  echo "--- KeystoreSpoofHook 在本分片? ---"; grep -c "KeystoreSpoofHook" "$BASE/list" || true
  echo "--- locksettings 在本分片? ---"; grep -c "locksettings/AesEncryptionUtil" "$BASE/list" || true
fi
echo "=== 对照：非分片的完整 list ==="
FULL=$(find /root/aosp/out/soong/.intermediates/frameworks/base/services/core/services.core.unboosted -name ".list" -o -name "list" 2>/dev/null | grep -v "jar3" | head -1)
[ -n "$FULL" ] && { wc -l < "$FULL"; grep -c "AesEncryptionUtil" "$FULL" || true; }
date "+%T"
