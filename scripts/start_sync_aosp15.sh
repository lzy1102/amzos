#!/bin/bash
# 启动Android 15源码同步
cd /root/aosp

# 优化git配置
git config --global http.postBuffer 524288000
git config --global http.version HTTP/1.1
git config --global core.compression 9
git config --global http.lowSpeedLimit 0
git config --global http.lowSpeedTime 999999

# 清理可能的锁文件
find .repo -name "*.lock" -delete 2>/dev/null

# 启动同步
echo "开始同步 Android 15 (android-15.0.0_r1)..."
echo "开始时间: $(date)"
echo "manifest revision: $(grep 'default.*revision' .repo/manifests/default.xml | head -1)"

nohup /root/bin/repo sync -c -j4 --no-tags --no-clone-bundle --prune > /root/sync_aosp15.log 2>&1 &
SYNC_PID=$!
echo "同步PID: $SYNC_PID"
echo $SYNC_PID > /root/sync_aosp15.pid

sleep 5
echo "--- 同步状态 ---"
ps -p $SYNC_PID > /dev/null 2>&1 && echo "进程运行中" || echo "进程已退出"
echo "--- 日志前10行 ---"
head -10 /root/sync_aosp15.log 2>/dev/null
