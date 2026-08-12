#!/bin/bash
# 杀掉所有 git/repo 进程并用 USTC 镜像重启同步

echo "=== 1. 杀掉所有 git/repo 进程 ==="
for pid in $(ps aux | grep -E 'git-remote-https|git fetch|repo sync' | grep -v grep | awk '{print $2}'); do
    echo "  killing PID $pid"
    kill -9 "$pid" 2>/dev/null
done
sleep 3

echo "=== 2. 确认清理 ==="
remaining=$(ps aux | grep -E 'git-remote-https|repo sync' | grep -v grep | wc -l)
echo "  剩余进程: $remaining"

echo "=== 3. 检查 manifest URL ==="
manifest_url=$(git -C /root/aosp/.repo/manifests remote get-url origin 2>/dev/null)
echo "  manifest URL: $manifest_url"

echo "=== 4. 当前同步状态 ==="
echo "  AOSP 大小: $(du -sh /root/aosp 2>/dev/null | cut -f1)"
echo "  已下载项目: $(ls /root/aosp/.repo/projects/ 2>/dev/null | wc -l)"
echo "  manifest 项目总数: $(grep -c '<project' /root/aosp/.repo/manifests/default.xml 2>/dev/null)"

echo "=== 5. 重启 repo sync (USTC, j4) ==="
export PATH=/root/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
export REPO_URL='https://mirrors.ustc.edu.cn/aosp/git-repo/'

cd /root/aosp
nohup repo sync -c -j4 --no-tags --no-clone-bundle > /root/repo_sync3.log 2>&1 &
echo "  repo sync 已启动, PID=$!"
echo "  日志: /root/repo_sync3.log"
echo "=== 完成 ==="
