#!/bin/bash
# 切换到 TUNA 镜像，低并发同步

echo "=== 1. 杀掉当前同步 ==="
screen -S aosp_sync -X quit 2>/dev/null
pkill -9 -f 'git-remote-https' 2>/dev/null
pkill -9 -f 'repo sync' 2>/dev/null
sleep 5

echo "=== 2. 检查 TUNA 是否可用 ==="
cd /tmp
rm -rf tuna_test
git clone --depth=1 https://aosp.tuna.tsinghua.edu.cn/platform/build tuna_test 2>&1 | tail -3
if [ -d tuna_test ]; then
    echo "  TUNA 可用!"
    du -sh tuna_test
    rm -rf tuna_test
else
    echo "  TUNA 不可用，尝试其他方案..."
    # 尝试 Google source
    rm -rf google_test
    git clone --depth=1 https://android.googlesource.com/platform/build google_test 2>&1 | tail -3
    if [ -d google_test ]; then
        echo "  Google source 可用!"
        du -sh google_test
        rm -rf google_test
    else
        echo "  Google source 也不可用"
    fi
fi

echo "=== 3. 更新所有项目 remote URL 到 TUNA ==="
# 更新 manifest 仓库
cd /root/aosp/.repo/manifests
git remote set-url origin https://aosp.tuna.tsinghua.edu.cn/platform/manifest
echo "  manifest URL: $(git remote get-url origin)"

# 更新所有项目 remote URL
tuna_count=0
for config in /root/aosp/.repo/projects/*/*/config /root/aosp/.repo/projects/*/*/*/config /root/aosp/.repo/projects/*/*/*/*/config; do
    [ -f "$config" ] || continue
    if grep -q 'mirrors.ustc.edu.cn' "$config" 2>/dev/null; then
        sed -i 's|mirrors.ustc.edu.cn/aosp|aosp.tuna.tsinghua.edu.cn|g' "$config"
        tuna_count=$((tuna_count + 1))
    fi
done
echo "  已将 $tuna_count 个项目从 USTC 切换到 TUNA"

echo "=== 4. 重启 repo sync (TUNA, j2) ==="
export PATH=/root/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
export REPO_URL='https://aosp.tuna.tsinghua.edu.cn/git-repo/'

cd /root/aosp
screen -dmS aosp_sync bash -c "export PATH=$PATH; export REPO_URL=$REPO_URL; cd /root/aosp && repo sync -c -j2 --no-tags --no-clone-bundle 2>&1 | tee /root/repo_sync8.log"
echo "  repo sync 已启动 in screen (TUNA, j2)"

echo "=== 5. 等待 20 秒后检查速度 ==="
sleep 20
ps aux | grep 'git-remote-https' | grep -v grep | wc -l
echo "  git processes running"

rx1=$(cat /proc/net/dev | grep eno1 | awk '{print $2}')
sleep 10
rx2=$(cat /proc/net/dev | grep eno1 | awk '{print $2}')
speed=$(( (rx2 - rx1) / 1024 / 10 ))
echo "  Speed: ${speed} KB/s"
