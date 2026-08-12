#!/bin/bash
echo "=== repo sync 进程 ==="
ps -ef | grep 'repo.*sync' | grep -v grep | awk '{print $2, $3, $5}'

echo ""
echo "=== 关键仓库检查 ==="
for d in build/make frameworks/base frameworks/native bionic system/sepolicy system/core hardware/interfaces hardware/libhardware libcore art; do
  if [ -d "/root/aosp/$d" ]; then
    sz=$(du -sh "/root/aosp/$d" 2>/dev/null | awk '{print $1}')
    echo "  ✓ $d ($sz)"
  else
    echo "  ✗ $d 缺失"
  fi
done

echo ""
echo "=== .repo 大小 ==="
du -sh /root/aosp/.repo 2>/dev/null

echo ""
echo "=== AOSP 总大小 ==="
du -sh /root/aosp 2>/dev/null

echo ""
echo "=== 最近的 repo sync 输出 ==="
ls -la /tmp/repo_sync*.log 2>/dev/null
ls -la /root/aosp/.repo/*.log 2>/dev/null

echo ""
echo "=== 当前 CPU/IO ==="
top -bn1 | head -5
iostat -x 1 1 2>/dev/null | tail -10 || echo "iostat不可用"
