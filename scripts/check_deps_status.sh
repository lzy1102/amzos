#!/bin/bash
echo "=== 缺失依赖状态 ==="
for dep in platform/cts external/elfutils external/googletest external/kotlinc external/dagger external/guava external/libphonenumber external/jsr305; do
    if [ -d "/root/aosp/$dep" ] && [ -n "$(ls /root/aosp/$dep 2>/dev/null)" ]; then
        echo "OK $dep ($(du -sh /root/aosp/$dep 2>/dev/null | cut -f1))"
    else
        echo "MISSING $dep"
    fi
done
echo "=== 当前下载 ==="
ps aux | grep 'git-remote-https' | grep -v grep | sed 's|.*aosp/||'
