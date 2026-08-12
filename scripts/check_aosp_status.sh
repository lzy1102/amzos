#!/bin/bash
echo '=== 关键目录检查 ==='
cd /root/aosp
for d in build/make build/soong bionic frameworks/base frameworks/native system/sepolicy system/core hardware/interfaces libcore art; do
    if [ -d "$d" ] && [ -n "$(ls -A $d 2>/dev/null)" ]; then
        echo "OK $d ($(du -sh $d 2>/dev/null | cut -f1))"
    else
        echo "MISSING $d"
    fi
done
echo '=== repo sync 状态 ==='
pgrep -af 'repo sync' | head -5
pgrep -af 'git' | wc -l
echo '=== 磁盘 ==='
df -h /root | tail -1
echo '=== .repo 大小 ==='
du -sh .repo 2>/dev/null
