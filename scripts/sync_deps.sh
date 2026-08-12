#!/bin/bash
# 精准同步缺失的依赖仓库
export PATH=/root/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
cd /root/aosp

# 优化 git 配置
git config --global http.postBuffer 524288000
git config --global http.version HTTP/1.1
git config --global http.lowSpeedLimit 0
git config --global http.lowSpeedTime 999999

MISSING_DEPS=(
    "platform/cts"
    "external/elfutils"
    "external/googletest"
    "external/kotlinc"
    "external/dagger"
    "external/guava"
    "external/libphonenumber"
    "external/jsr305"
)

echo "=== 同步缺失的依赖 ==="
for dep in "${MISSING_DEPS[@]}"; do
    echo "同步 $dep ..."
    repo sync -c -j1 --no-tags "$dep" 2>&1 | tail -2
    if [ -d "$dep" ] && [ -n "$(ls -A $dep 2>/dev/null)" ]; then
        echo "  OK $dep ($(du -sh $dep 2>/dev/null | cut -f1))"
    else
        echo "  FAILED $dep"
    fi
done

echo "=== 同步完成 ==="
