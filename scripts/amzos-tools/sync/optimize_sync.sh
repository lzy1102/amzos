#!/bin/bash
# 优化 git 配置并重新同步关键仓库
export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin:/root/bin

echo "=== 优化 git 配置 ==="
git config --global http.postBuffer 524288000
git config --global http.version HTTP/1.1
git config --global core.compression 9
git config --global http.lowSpeedLimit 0
git config --global http.lowSpeedTime 999999
echo "  http.postBuffer: $(git config --global http.postBuffer)"
echo "  http.version: $(git config --global http.version)"

echo "=== 终止当前同步 ==="
killall -9 repo 2>/dev/null
killall -9 git-remote-https 2>/dev/null
sleep 2

echo "=== 测试 USTC 速度（frameworks/base）==="
cd /tmp
rm -rf test_speed
timeout 30 git clone --depth=1 --single-branch -b android-14.0.0_r73 https://mirrors.ustc.edu.cn/aosp/platform/frameworks/base test_speed 2>&1 | tail -10
if [ -d test_speed ]; then
    SIZE=$(du -sh test_speed | cut -f1)
    echo "  frameworks/base 下载大小: $SIZE"
    rm -rf test_speed
else
    echo "  下载失败或超时"
fi

echo "=== 同步关键仓库 ==="
cd /root/aosp
repo sync -c -j4 --no-tags --no-clone-bundle \
    build/make build/soong build/bazel build/blueprint \
    bionic \
    frameworks/base frameworks/native \
    frameworks/opt/telephony frameworks/opt/net/wifi \
    system/sepolicy system/core \
    hardware/libhardware hardware/interfaces \
    libcore art \
    2>&1 | tail -20

echo "=== 检查关键目录 ==="
for d in build/make frameworks/base frameworks/native bionic system/sepolicy hardware/libhardware; do
    [ -d "/root/aosp/$d" ] && echo "  OK  $d" || echo "  NO  $d"
done

echo "=== 继续全量同步 ==="
cd /root/aosp
nohup repo sync -c -j4 --no-tags --no-clone-bundle > /root/aosp_sync_full.log 2>&1 &
echo "  全量同步 PID=$!"
