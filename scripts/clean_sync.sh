#!/bin/bash
# 彻底清理所有同步进程并重新启动
export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin:/root/bin

echo "=== 彻底清理所有同步进程 ==="
# 杀掉所有 repo 相关进程
killall -9 repo 2>/dev/null
killall -9 git-remote-https 2>/dev/null
# 杀掉所有 git fetch 进程（通过 PID 文件）
for pid in $(pgrep -f 'git fetch.*aosp'); do
    kill -9 "$pid" 2>/dev/null
done
# 杀掉所有 repo python 主进程
for pid in $(pgrep -f 'repo/main.py'); do
    kill -9 "$pid" 2>/dev/null
done
sleep 3
echo "  剩余 repo 进程: $(pgrep -f 'repo' | wc -l)"
echo "  剩余 git fetch 进程: $(pgrep -f 'git fetch' | wc -l)"

echo "=== 验证镜像配置 ==="
cd /root/aosp/.repo/manifests
git remote set-url origin https://mirrors.ustc.edu.cn/aosp/platform/manifest
echo "  manifest: $(git remote get-url origin)"

# 确保所有项目都用 USTC
for f in /root/aosp/.repo/projects/*/*/config /root/aosp/.repo/projects/*/*/*/config /root/aosp/.repo/projects/*/*/*/*/config; do
    [ -f "$f" ] || continue
    if grep -q 'aosp.tuna.tsinghua.edu.cn' "$f" 2>/dev/null; then
        sed -i 's|aosp.tuna.tsinghua.edu.cn|mirrors.ustc.edu.cn/aosp|g' "$f"
    fi
done
echo "  项目镜像已统一为 USTC"

echo "=== 验证 exclude.xml ==="
echo "  排除项目数: $(grep 'remove-project' /root/aosp/.repo/local_manifests/exclude.xml | wc -l)"

echo "=== 启动新同步 (USTC, j4) ==="
cd /root/aosp
nohup repo sync -c -j4 --no-tags --no-clone-bundle > /root/aosp_sync.log 2>&1 &
SYNC_PID=$!
echo "  同步 PID=$SYNC_PID"
sleep 15
echo "=== 同步日志 ==="
tail -20 /root/aosp_sync.log 2>/dev/null
echo "=== 活跃 git fetch 进程 ==="
ps -ef | grep 'git-remote-https' | grep -v grep | head -5
echo "=== .repo 大小 ==="
du -sh /root/aosp/.repo
