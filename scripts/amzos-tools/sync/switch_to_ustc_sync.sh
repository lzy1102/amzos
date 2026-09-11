#!/bin/bash
# 切换回 USTC 镜像并重新同步（排除不必要仓库，j4 避免限流）
export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin:/root/bin

# 1. 终止现有同步进程（不杀自己）
echo "=== 终止现有同步 ==="
CURRENT_PID=$$
for pid in $(pgrep -f 'repo sync' 2>/dev/null); do
    [ "$pid" = "$CURRENT_PID" ] && continue
    kill -9 "$pid" 2>/dev/null && echo "  killed repo sync PID=$pid"
done
for pid in $(pgrep -f 'git-remote-https' 2>/dev/null); do
    kill -9 "$pid" 2>/dev/null && echo "  killed git-remote-https PID=$pid"
done
for pid in $(pgrep -f 'git fetch.*aosp' 2>/dev/null); do
    kill -9 "$pid" 2>/dev/null && echo "  killed git fetch PID=$pid"
done
sleep 2
echo "  剩余进程: $(pgrep -f 'repo sync' | wc -l)"

# 2. 切换所有项目回 USTC
echo "=== 切换回 USTC ==="
cd /root/aosp/.repo/manifests
git remote set-url origin https://mirrors.ustc.edu.cn/aosp/platform/manifest
echo "  manifest: $(git remote get-url origin)"

count=0
for f in /root/aosp/.repo/projects/*/*/config /root/aosp/.repo/projects/*/*/*/config /root/aosp/.repo/projects/*/*/*/*/config; do
    [ -f "$f" ] || continue
    if grep -q 'aosp.tuna.tsinghua.edu.cn' "$f" 2>/dev/null; then
        sed -i 's|aosp.tuna.tsinghua.edu.cn|mirrors.ustc.edu.cn/aosp|g' "$f"
        count=$((count + 1))
    fi
done
echo "  已将 $count 个项目从 TUNA 切换回 USTC"

# 3. 确认 exclude.xml 已就位
echo "=== 检查 exclude.xml ==="
if [ -f /root/aosp/.repo/local_manifests/exclude.xml ]; then
    echo "  排除项目数: $(grep 'remove-project' /root/aosp/.repo/local_manifests/exclude.xml | wc -l)"
else
    echo "  WARNING: exclude.xml 不存在"
fi

# 4. 启动同步
echo "=== 启动同步 (USTC, j4) ==="
cd /root/aosp
nohup repo sync -c -j4 --no-tags --no-clone-bundle > /root/aosp_sync.log 2>&1 &
SYNC_PID=$!
echo "  同步已启动 PID=$SYNC_PID"
sleep 10
echo "=== 同步日志 ==="
tail -15 /root/aosp_sync.log 2>/dev/null
echo "=== 进程数 ==="
pgrep -f 'git fetch' | wc -l
