#!/bin/bash
# 简化版 - 使用 USTC 镜像直接同步
echo "=== 杀掉所有 sync 进程 ==="
pkill -9 -f "repo.*sync" 2>/dev/null
pkill -9 -f "git-remote" 2>/dev/null
pkill -9 -f "git fetch" 2>/dev/null
pkill -9 -f "git-remote-http" 2>/dev/null
sleep 3
echo "  剩余进程:"
ps -ef | grep -E 'repo|git' | grep -v grep | head -3

echo ""
echo "=== 检查 manifest remote ==="
cd /root/aosp/.repo/manifests
git remote set-url origin https://mirrors.ustc.edu.cn/aosp/platform/manifest 2>/dev/null
git remote -v

echo ""
echo "=== 优化 git 配置 ==="
git config --global http.postBuffer 524288000
git config --global http.version HTTP/1.1
git config --global core.compression 0
git config --global http.lowSpeedLimit 1000
git config --global http.lowSpeedTime 600

echo ""
echo "=== 启动 repo sync 关键仓库 ==="
cd /root/aosp
# 使用 -j2 避免限流，先同步编译必需的关键仓库
nohup repo sync -c -j2 --no-tags --no-clone-bundle --force-broken \
    build/make build/soong build/bazel build/blueprint \
    bionic \
    frameworks/base frameworks/native \
    frameworks/opt/telephony frameworks/opt/net/wifi \
    system/sepolicy system/core system/netd \
    hardware/interfaces hardware/libhardware \
    libcore art \
    > /tmp/repo_sync_critical.log 2>&1 &

SYNC_PID=$!
echo "  sync PID: $SYNC_PID"

# 等待30秒看下载情况
sleep 30
echo ""
echo "=== 30秒后状态 ==="
ps -p $SYNC_PID > /dev/null && echo "  sync 进程运行中" || echo "  sync 进程已退出"
echo ""
echo "=== 日志输出 ==="
tail -30 /tmp/repo_sync_critical.log

echo ""
echo "=== 网络活动 ==="
ss -tn state established 2>/dev/null | grep -E '443|80' | head -5
