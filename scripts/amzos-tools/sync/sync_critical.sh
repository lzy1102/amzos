#!/bin/bash
# 先同步关键仓库（应用 patches 所需），再继续全量同步
export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin:/root/bin

echo "=== 终止当前同步 ==="
killall -9 repo 2>/dev/null
killall -9 git-remote-https 2>/dev/null
sleep 2

echo "=== 同步关键仓库 (j8) ==="
cd /root/aosp
repo sync -c -j8 --no-tags --no-clone-bundle \
    build/make \
    build/soong \
    build/bazel \
    build/blueprint \
    bionic \
    frameworks/base \
    frameworks/native \
    frameworks/opt/telephony \
    frameworks/opt/net/wifi \
    system/sepolicy \
    system/core \
    hardware/libhardware \
    hardware/interfaces \
    libcore \
    art \
    2>&1 | tail -30

echo "=== 关键仓库同步完成 ==="
echo "=== 检查关键目录 ==="
for d in build/make frameworks/base frameworks/native bionic system/sepolicy hardware/libhardware; do
    if [ -d "/root/aosp/$d" ]; then
        echo "  OK  $d"
    else
        echo "  NO  $d"
    fi
done

echo "=== 继续全量同步 (j4) ==="
cd /root/aosp
nohup repo sync -c -j4 --no-tags --no-clone-bundle > /root/aosp_sync_full.log 2>&1 &
echo "  全量同步 PID=$!"
