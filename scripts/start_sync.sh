#!/bin/bash
# 优化后的 AOSP 同步
export PATH=/root/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin

# 优化 git 配置
git config --global http.postBuffer 524288000
git config --global http.version HTTP/1.1
git config --global core.compression 9
git config --global http.lowSpeedLimit 0
git config --global http.lowSpeedTime 999999

cd /root/aosp

# 清理可能阻塞的项目
for proj in device/amlogic/yukawa-kernel device/amlogic/yukawa; do
    if [ -d "$proj" ]; then
        cd "/root/aosp/$proj" && git clean -fdx 2>/dev/null
        cd /root/aosp
    fi
done

# 后台启动同步
rm -f /root/aosp_sync.log
nohup repo sync -c -j8 --no-tags --no-clone-bundle > /root/aosp_sync.log 2>&1 &
SYNC_PID=$!
echo "同步已启动 PID=$SYNC_PID"

# 等待并检查初始进度
sleep 60
echo "=== 60秒后状态 ==="
du -sh .repo 2>/dev/null
ps aux | grep 'git-remote-https' | grep -v grep | wc -l
echo "正在下载:"
ps aux | grep 'git-remote-https' | grep -v grep | sed 's|.*aosp/||' | head -8
