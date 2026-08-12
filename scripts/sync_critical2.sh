#!/bin/bash
# 同步关键缺失仓库（不使用--depth）
export PATH=/root/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
cd /root/aosp

# 优化git配置
git config --global http.postBuffer 524288000
git config --global http.version HTTP/1.1
git config --global http.lowSpeedLimit 0
git config --global http.lowSpeedTime 999999

# 关键仓库列表
CRITICAL_REPOS="
frameworks/libs/modules-utils
packages/modules/NeuralNetworks
packages/modules/common
hardware/google/interfaces
packages/modules/Connectivity
packages/modules/Media
packages/modules/Permission
packages/modules/RemoteKeyProvisioning
packages/modules/Virtualization
packages/modules/AppSearch
"

echo "=== 开始同步关键仓库 ==="
echo "时间: $(date)"

for repo in $CRITICAL_REPOS; do
    echo "--- 同步: $repo ---"
    repo sync -j2 "$repo" 2>&1 | tail -5
    # 检查是否有源文件
    file_count=$(ls -A "$repo" 2>/dev/null | grep -v '^\.git$' | wc -l)
    if [ "$file_count" -gt 0 ]; then
        echo "  ✓ $repo 有 $file_count 个文件/目录"
    else
        echo "  ✗ $repo 仍为空"
    fi
done

echo "=== 关键仓库同步完成 ==="
echo "时间: $(date)"
