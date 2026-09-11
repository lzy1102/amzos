#!/bin/bash
# 杀掉当前同步并用更高并发重启

echo "=== 1. 杀掉当前 repo sync ==="
screen -S aosp_sync -X quit 2>/dev/null
pkill -9 -f 'git-remote-https' 2>/dev/null
pkill -9 -f 'repo sync' 2>/dev/null
sleep 5

echo "=== 2. 确认清理 ==="
remaining=$(ps aux | grep -E 'git-remote-https|repo sync' | grep -v grep | wc -l)
echo "  剩余进程: $remaining"

echo "=== 3. 检查 git 配置 ==="
git config --global --list 2>/dev/null | grep -i proxy || echo "  无 git proxy 配置"
echo "  git version: $(git --version)"

echo "=== 4. 重启 repo sync (j16, USTC) ==="
export PATH=/root/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
export REPO_URL='https://mirrors.ustc.edu.cn/aosp/git-repo/'

cd /root/aosp
screen -dmS aosp_sync bash -c "export PATH=$PATH; export REPO_URL=$REPO_URL; cd /root/aosp && repo sync -c -j16 --no-tags --no-clone-bundle 2>&1 | tee /root/repo_sync7.log"
echo "  repo sync 已启动 in screen (j16)"
sleep 10

echo "=== 5. 检查新同步状态 ==="
ps aux | grep 'git-remote-https' | grep -v grep | wc -l
echo "  git processes running"

echo "=== 6. 网络速度检查 (10秒) ==="
rx1=$(cat /proc/net/dev | grep eno1 | awk '{print $2}')
sleep 10
rx2=$(cat /proc/net/dev | grep eno1 | awk '{print $2}')
speed=$(( (rx2 - rx1) / 1024 / 10 ))
echo "  Speed: ${speed} KB/s"
