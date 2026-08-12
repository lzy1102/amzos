#!/bin/bash
# 克隆 frameworks/base（最大的仓库）和其他缺失仓库
TAG="android-14.0.0_r73"
BASE="https://mirrors.ustc.edu.cn/aosp"

echo "=== 检查所有编译必需仓库 ==="
REQUIRED=(
    "build/make"
    "build/soong"
    "build/bazel"
    "build/blueprint"
    "bionic"
    "frameworks/base"
    "frameworks/native"
    "frameworks/opt/telephony"
    "frameworks/opt/net/wifi"
    "system/sepolicy"
    "system/core"
    "system/netd"
    "hardware/interfaces"
    "hardware/libhardware"
    "libcore"
    "art"
)

for proj in "${REQUIRED[@]}"; do
    if [ -d "/root/aosp/$proj" ] && [ -n "$(ls -A /root/aosp/$proj 2>/dev/null)" ]; then
        sz=$(du -sh "/root/aosp/$proj" 2>/dev/null | awk '{print $1}')
        echo "  ✓ $proj ($sz)"
    else
        echo "  ✗ $proj 缺失"
    fi
done

echo ""
echo "=== 克隆缺失仓库 ==="
# 需要克隆的: path|name
CLONE_REPOS=(
    "build/soong|platform/build/soong"
    "build/bazel|platform/build/bazel"
    "build/blueprint|platform/build/blueprint"
    "frameworks/opt/telephony|platform/frameworks/opt/telephony"
    "frameworks/opt/net/wifi|platform/frameworks/opt/net/wifi"
    "frameworks/base|platform/frameworks/base"
)

for entry in "${CLONE_REPOS[@]}"; do
    IFS='|' read -r path name <<< "$entry"
    if [ -d "/root/aosp/$path" ] && [ -n "$(ls -A /root/aosp/$path 2>/dev/null)" ]; then
        echo "  ✓ $path 已存在，跳过"
        continue
    fi

    echo ""
    echo "  克隆 $name → $path ..."
    rm -rf "/root/aosp/$path"
    mkdir -p "/root/aosp/$path"

    # 带tag的浅克隆
    if git clone --depth=1 --branch "$TAG" "$BASE/$name" "/root/aosp/$path" 2>&1 | tail -3; then
        sz=$(du -sh "/root/aosp/$path" 2>/dev/null | awk '{print $1}')
        echo "  ✓ $path 完成 ($sz)"
    else
        echo "  ⚠ tag克隆失败，尝试master..."
        rm -rf "/root/aosp/$path"
        git clone --depth=1 "$BASE/$name" "/root/aosp/$path" 2>&1 | tail -3
        sz=$(du -sh "/root/aosp/$path" 2>/dev/null | awk '{print $1}')
        echo "  → $path ($sz)"
    fi
done

echo ""
echo "=== 最终状态 ==="
for proj in "${REQUIRED[@]}"; do
    if [ -d "/root/aosp/$proj" ] && [ -n "$(ls -A /root/aosp/$proj 2>/dev/null)" ]; then
        sz=$(du -sh "/root/aosp/$proj" 2>/dev/null | awk '{print $1}')
        echo "  ✓ $proj ($sz)"
    else
        echo "  ✗ $proj 仍然缺失"
    fi
done

echo ""
echo "=== AOSP 总大小 ==="
du -sh /root/aosp 2>/dev/null
