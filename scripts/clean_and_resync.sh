#!/bin/bash
# 清理被排除的项目并重新同步
export PATH=/root/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin

# 优化 git 配置
git config --global http.postBuffer 524288000
git config --global http.version HTTP/1.1
git config --global core.compression 9
git config --global http.lowSpeedLimit 0
git config --global http.lowSpeedTime 999999

cd /root/aosp

# 清理所有已存在但被排除的项目
echo "=== 清理被排除的项目 ==="
EXCLUDE_DIRS=(
    device/amlogic/yukawa
    device/amlogic/yukawa-kernel
    device/generic/arm64
    device/generic/armv7-a-neon
    device/generic/uml
    device/google/akita
    device/google/akita-kernel
    device/google/akita-sepolicy
    device/google/bluejay
    device/google/bluejay-kernel
    device/google/bluejay-sepolicy
    device/google/bramble
    device/google/bramble-sepolicy
    device/google/coral
    device/google/coral-kernel
    device/google/coral-sepolicy
    device/google/felix
    device/google/felix-kernel
    device/google/felix-sepolicy
    device/google/lynx
    device/google/lynx-kernel
    device/google/lynx-sepolicy
    device/google/pantah
    device/google/pantah-kernel
    device/google/pantah-sepolicy
    device/google/raviole
    device/google/raviole-kernel
    device/google/redbull
    device/google/redbull-kernel
    device/google/redbull-sepolicy
    device/google/redfin
    device/google/redfin-sepolicy
    device/google/sunfish
    device/google/sunfish-kernel
    device/google/sunfish-sepolicy
)

for dir in "${EXCLUDE_DIRS[@]}"; do
    if [ -d "/root/aosp/$dir" ]; then
        cd "/root/aosp/$dir" && git clean -fdx 2>/dev/null | tail -1
        cd /root/aosp
    fi
done
echo "清理完成"

# 后台启动同步
rm -f /root/aosp_sync.log
nohup repo sync -c -j8 --no-tags --no-clone-bundle > /root/aosp_sync.log 2>&1 &
SYNC_PID=$!
echo "同步已启动 PID=$SYNC_PID"

# 等待并检查初始进度
sleep 120
echo "=== 2分钟后状态 ==="
du -sh .repo 2>/dev/null
echo "git进程数: $(ps aux | grep 'git-remote-https' | grep -v grep | wc -l)"
echo "正在下载:"
ps aux | grep 'git-remote-https' | grep -v grep | sed 's|.*aosp/||' | head -8
