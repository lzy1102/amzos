#!/bin/bash
# 同步剩余缺失的依赖
export PATH=/root/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
cd /root/aosp

git config --global http.postBuffer 524288000
git config --global http.version HTTP/1.1
git config --global http.lowSpeedLimit 0
git config --global http.lowSpeedTime 999999

# 先杀掉残留的git进程
for pid in $(ps aux | grep -E 'git-remote|git fetch|main.py' | grep -v grep | awk '{print $2}'); do
    kill -9 $pid 2>/dev/null
done
sleep 2

MISSING_DEPS=(
    "external/kotlinc"
    "external/elfutils"
    "external/dagger"
    "external/guava"
    "external/libphonenumber"
    "external/jsr305"
)

echo "=== 同步缺失的依赖 ==="
for dep in "${MISSING_DEPS[@]}"; do
    if [ -d "$dep" ] && [ -n "$(ls $dep 2>/dev/null)" ]; then
        echo "SKIP $dep (已存在)"
        continue
    fi
    echo "同步 $dep ..."
    timeout 300 repo sync -c -j1 --no-tags "$dep" 2>&1 | tail -2
    if [ -d "$dep" ] && [ -n "$(ls $dep 2>/dev/null)" ]; then
        echo "  OK $dep ($(du -sh $dep 2>/dev/null | cut -f1))"
    else
        echo "  FAILED $dep (超时或失败)"
    fi
done

echo "=== 同步完成 ==="
echo "=== 最终状态 ==="
for dep in "${MISSING_DEPS[@]}"; do
    if [ -d "$dep" ] && [ -n "$(ls $dep 2>/dev/null)" ]; then
        echo "OK $dep"
    else
        echo "MISSING $dep"
    fi
done
