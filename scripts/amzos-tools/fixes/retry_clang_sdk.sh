#!/bin/bash
# 重试 clang 和 sdk，使用 TUNA 镜像和更稳健的配置
TAG="android-14.0.0_r73"

# 优化配置
git config --global http.postBuffer 1048576000
git config --global http.version HTTP/1.1
git config --global core.compression 0
git config --global http.lowSpeedLimit 1000
git config --global http.lowSpeedTime 1800

RETRY_REPOS=(
    "prebuilts/clang/host/linux-x86|platform/prebuilts/clang/host/linux-x86"
    "prebuilts/sdk|platform/prebuilts/sdk"
    "prebuilts/misc|platform/prebuilts/misc"
)

for entry in "${RETRY_REPOS[@]}"; do
    IFS='|' read -r path name <<< "$entry"
    # 检查是否已有内容
    if [ -d "/root/aosp/$path" ] && [ -n "$(ls -A /root/aosp/$path 2>/dev/null)" ]; then
        files=$(ls "/root/aosp/$path" 2>/dev/null | wc -l)
        if [ "$files" -gt 2 ]; then
            echo "  ✓ $path 已有内容 ($files files)，跳过"
            continue
        fi
    fi

    echo ""
    echo "=== 重试 $path ==="
    rm -rf "/root/aosp/$path"

    # 先尝试 TUNA
    echo "  尝试 TUNA..."
    if git clone --depth=1 --branch "$TAG" \
        "https://aosp.tuna.tsinghua.edu.cn/$name" \
        "/root/aosp/$path" 2>&1 | tail -3; then
        sz=$(du -sh "/root/aosp/$path" 2>/dev/null | awk '{print $1}')
        files=$(ls "/root/aosp/$path" 2>/dev/null | wc -l)
        if [ "$files" -gt 2 ]; then
            echo "  ✓ TUNA 成功! $path ($sz, $files files)"
            continue
        fi
    fi

    # TUNA 失败，尝试 USTC 不带 tag
    echo "  TUNA失败，尝试 USTC master..."
    rm -rf "/root/aosp/$path"
    git clone --depth=1 "https://mirrors.ustc.edu.cn/aosp/$name" "/root/aosp/$path" 2>&1 | tail -3
    sz=$(du -sh "/root/aosp/$path" 2>/dev/null | awk '{print $1}')
    files=$(ls "/root/aosp/$path" 2>/dev/null | wc -l)
    echo "  → $path ($sz, $files files)"
done

echo ""
echo "=== 最终 prebuilts 状态 ==="
for d in jdk/jdk17 build-tools clang/host/linux-x86 sdk misc ndk go/linux-x86 rust; do
    path="/root/aosp/prebuilts/$d"
    if [ -d "$path" ] && [ -n "$(ls -A $path 2>/dev/null)" ]; then
        sz=$(du -sh "$path" 2>/dev/null | awk '{print $1}')
        files=$(ls "$path" 2>/dev/null | wc -l)
        echo "  ✓ prebuilts/$d ($sz, $files files)"
    else
        echo "  ✗ prebuilts/$d 缺失"
    fi
done
