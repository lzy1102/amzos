#!/bin/bash
# 直接用 git clone 绕过 repo 工具
pkill -9 -f 'repo.*sync' 2>/dev/null
sleep 2

TAG="android-14.0.0_r73"
BASE="https://mirrors.ustc.edu.cn/aosp"

echo "=== 检查已存在的关键仓库 ==="
for proj in build/make bionic libcore art hardware/libhardware; do
    if [ -d "/root/aosp/$proj" ] && [ -n "$(ls -A /root/aosp/$proj 2>/dev/null)" ]; then
        echo "  ✓ $proj 已存在 ($(du -sh /root/aosp/$proj 2>/dev/null | awk '{print $1}'))"
    fi
done

echo ""
echo "=== 直接 git clone 缺失的关键仓库 ==="

# 定义需要克隆的仓库: path|name
REPOS=(
    "system/sepolicy|platform/system/sepolicy"
    "system/core|platform/system/core"
    "system/netd|platform/system/netd"
    "frameworks/native|platform/frameworks/native"
    "hardware/interfaces|platform/hardware/interfaces"
)

for entry in "${REPOS[@]}"; do
    IFS='|' read -r path name <<< "$entry"
    if [ -d "/root/aosp/$path" ] && [ -n "$(ls -A /root/aosp/$path 2>/dev/null)" ]; then
        echo "  ✓ $path 已存在，跳过"
        continue
    fi

    echo ""
    echo "  克隆 $name → $path ..."
    rm -rf "/root/aosp/$path"
    mkdir -p "/root/aosp/$path"

    # 先尝试带 tag 的克隆
    if git clone --depth=1 --branch "$TAG" "$BASE/$name" "/root/aosp/$path" 2>&1 | tail -3; then
        sz=$(du -sh "/root/aosp/$path" 2>/dev/null | awk '{print $1}')
        echo "  ✓ $path 完成 ($sz)"
    else
        echo "  ✗ $path 克隆失败，尝试不带 tag..."
        rm -rf "/root/aosp/$path"
        git clone --depth=1 "$BASE/$name" "/root/aosp/$path" 2>&1 | tail -3
        sz=$(du -sh "/root/aosp/$path" 2>/dev/null | awk '{print $1}')
        echo "  → $path ($sz)"
    fi
done

echo ""
echo "=== 完成 ==="
echo "已克隆的仓库:"
for entry in "${REPOS[@]}"; do
    IFS='|' read -r path name <<< "$entry"
    sz=$(du -sh "/root/aosp/$path" 2>/dev/null | awk '{print $1}')
    echo "  $path: $sz"
done
