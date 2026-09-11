#!/bin/bash
# 杀掉所有 repo sync 进程
echo "=== 杀掉所有 repo/git sync 进程 ==="
pkill -9 -f "repo.*sync" 2>/dev/null
sleep 2
pkill -9 -f "git-remote" 2>/dev/null
pkill -9 -f "git fetch" 2>/dev/null
sleep 2
ps -ef | grep -E 'repo|git' | grep -v grep | head -5

echo ""
echo "=== 检查当前镜像配置 ==="
cd /root/aosp
grep -E 'fetch=|mirrors.ustc|aosp.tuna' .repo/manifests/default.xml 2>/dev/null | head -3
echo "manifest remote:"
git -C .repo/manifests remote -v 2>/dev/null

echo ""
echo "=== 切换到 TUNA 镜像 ==="
# 先备份 manifest
cd /root/aosp/.repo/manifests
git remote set-url origin https://aosp.tuna.tsinghua.edu.cn/platform/manifest 2>/dev/null
git fetch origin --depth=1 2>&1 | tail -5

# 更新所有项目的 remote URL 到 TUNA
echo ""
echo "=== 更新所有项目 remote URL ==="
tuna_count=0
ustc_count=0
for config in /root/aosp/.repo/projects/*/*/config /root/aosp/.repo/projects/*/*/*/config /root/aosp/.repo/projects/*/*/*/*/config; do
    [ -f "$config" ] || continue
    if grep -q 'mirrors.ustc.edu.cn' "$config" 2>/dev/null; then
        sed -i 's|mirrors.ustc.edu.cn/aosp|aosp.tuna.tsinghua.edu.cn|g' "$config"
        ustc_count=$((ustc_count + 1))
    fi
done
echo "  转换 $ustc_count 个项目从 USTC 到 TUNA"

# 修改 manifest 中的 fetch URL
cd /root/aosp
python3 -c "
import re
with open('.repo/manifests/default.xml', 'r') as f:
    content = f.read()
# 替换 fetch URL
content = re.sub(r'fetch=\"[^\"]*\"', 'fetch=\"https://aosp.tuna.tsinghua.edu.cn\"', content, count=1)
with open('.repo/manifests/default.xml', 'w') as f:
    f.write(content)
print('manifest fetch URL 已更新')
"

echo ""
echo "=== 优化 git 配置 ==="
git config --global http.postBuffer 524288000
git config --global http.version HTTP/1.1
git config --global core.compression 0
git config --global http.lowSpeedLimit 1000
git config --global http.lowSpeedTime 600

echo ""
echo "=== 启动新的 repo sync（j4，仅关键仓库）==="
cd /root/aosp
# 先同步最关键的编译依赖仓库
nohup repo sync -c -j4 --no-tags --no-clone-bundle --force-broken \
    build/make build/soong build/bazel build/blueprint \
    bionic \
    frameworks/base frameworks/native \
    frameworks/opt/telephony frameworks/opt/net/wifi \
    system/sepolicy system/core system/netd system/libbase \
    hardware/interfaces hardware/libhardware \
    libcore art \
    > /tmp/repo_sync_critical.log 2>&1 &

SYNC_PID=$!
echo "  sync PID: $SYNC_PID"
echo "  日志: /tmp/repo_sync_critical.log"

# 等待几秒看是否启动正常
sleep 15
echo ""
echo "=== 15秒后状态 ==="
ps -p $SYNC_PID > /dev/null && echo "  sync 进程运行中" || echo "  sync 进程已退出"
tail -20 /tmp/repo_sync_critical.log
