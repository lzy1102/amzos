#!/bin/bash
# 切换到 TUNA 镜像并重新同步 AOSP 源码
set -e
export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin:/root/bin

echo "=== 切换 manifest 到 TUNA ==="
cd /root/aosp/.repo/manifests
git remote set-url origin https://aosp.tuna.tsinghua.edu.cn/platform/manifest
echo "  manifest URL: $(git remote get-url origin)"

echo "=== 切换所有项目到 TUNA ==="
count=0
for f in /root/aosp/.repo/projects/*/*/config /root/aosp/.repo/projects/*/*/*/config /root/aosp/.repo/projects/*/*/*/*/config; do
    [ -f "$f" ] || continue
    if grep -q 'mirrors.ustc.edu.cn' "$f" 2>/dev/null; then
        sed -i 's|mirrors.ustc.edu.cn/aosp|aosp.tuna.tsinghua.edu.cn|g' "$f"
        count=$((count + 1))
    fi
done
echo "  已将 $count 个项目从 USTC 切换到 TUNA"

echo "=== 创建 local manifest 排除大型设备仓库 ==="
mkdir -p /root/aosp/.repo/local_manifests
cat > /root/aosp/.repo/local_manifests/exclude.xml << 'XMLEOF'
<?xml version="1.0" encoding="UTF-8"?>
<manifest>
  <remove-project name="device/google/cuttlefish_prebuilts" />
  <remove-project name="device/google/coral-kernel" />
  <remove-project name="device/google/redfin-kernel" />
  <remove-project name="device/google/sunfish-kernel" />
  <remove-project name="device/google/bramble-kernel" />
  <remove-project name="device/google/barbet-kernel" />
</manifest>
XMLEOF
echo "  local manifest 已创建"

echo "=== 验证 ==="
echo "  当前镜像: $(grep -o 'aosp\.\(tuna\|ustc\)\.[^/]*' /root/aosp/.repo/projects/frameworks/base/config 2>/dev/null | head -1 || echo 'unknown')"
echo "  排除项目: $(cat /root/aosp/.repo/local_manifests/exclude.xml | grep remove-project | wc -l) 个"

echo "=== 开始同步 (TUNA, j8) ==="
cd /root/aosp
nohup repo sync -c -j8 --no-tags --no-clone-bundle -f > /root/aosp_sync.log 2>&1 &
SYNC_PID=$!
echo "  同步已启动, PID=$SYNC_PID"
echo "  日志: /root/aosp_sync.log"
sleep 5
echo "=== 前5秒输出 ==="
tail -10 /root/aosp_sync.log 2>/dev/null || echo "  (等待输出...)"
