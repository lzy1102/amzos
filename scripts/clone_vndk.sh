#!/bin/bash
# 批量克隆 VNDK 和其他缺失的 prebuilts 仓库
TAG="android-14.0.0_r73"
BASE="https://mirrors.ustc.edu.cn/aosp"

git config --global http.postBuffer 524288000
git config --global http.version HTTP/1.1
git config --global core.compression 0

REPOS=(
    "prebuilts/vndk/v29|platform/prebuilts/vndk/v29"
    "prebuilts/vndk/v30|platform/prebuilts/vndk/v30"
    "prebuilts/vndk/v31|platform/prebuilts/vndk/v31"
    "prebuilts/vndk/v32|platform/prebuilts/vndk/v32"
    "prebuilts/vndk/v33|platform/prebuilts/vndk/v33"
    "prebuilts/vndk/v34|platform/prebuilts/vndk/v34"
)

for entry in "${REPOS[@]}"; do
    IFS='|' read -r path name <<< "$entry"
    if [ -d "/root/aosp/$path" ] && [ -n "$(ls -A /root/aosp/$path 2>/dev/null)" ]; then
        echo "  ✓ $path 已存在"
        continue
    fi
    echo "  克隆 $name ..."
    rm -rf "/root/aosp/$path"
    if git clone --depth=1 --branch "$TAG" "$BASE/$name" "/root/aosp/$path" 2>&1 | tail -2; then
        sz=$(du -sh "/root/aosp/$path" 2>/dev/null | awk '{print $1}')
        echo "  ✓ $path ($sz)"
    else
        echo "  ⚠ tag失败，尝试master..."
        rm -rf "/root/aosp/$path"
        git clone --depth=1 "$BASE/$name" "/root/aosp/$path" 2>&1 | tail -2
        sz=$(du -sh "/root/aosp/$path" 2>/dev/null | awk '{print $1}')
        echo "  → $path ($sz)"
    fi
done

echo ""
echo "=== VNDK 状态 ==="
ls /root/aosp/prebuilts/vndk/ 2>/dev/null
for v in v29 v30 v31 v32 v33 v34; do
    sz=$(du -sh "/root/aosp/prebuilts/vndk/$v" 2>/dev/null | awk '{print $1}')
    echo "  $v: $sz"
done
