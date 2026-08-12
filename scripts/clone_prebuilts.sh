#!/bin/bash
# 克隆编译必需的 prebuilts 仓库
TAG="android-14.0.0_r73"
BASE="https://mirrors.ustc.edu.cn/aosp"

# git 配置
git config --global http.postBuffer 524288000
git config --global http.version HTTP/1.1
git config --global core.compression 0

# 定义需要克隆的 prebuilts: path|name
REPOS=(
    "prebuilts/jdk/jdk17|platform/prebuilts/jdk/jdk17"
    "prebuilts/build-tools|platform/prebuilts/build-tools"
    "prebuilts/clang/host/linux-x86|platform/prebuilts/clang/host/linux-x86"
    "prebuilts/sdk|platform/prebuilts/sdk"
    "prebuilts/misc|platform/prebuilts/misc"
    "prebuilts/ndk|platform/prebuilts/ndk"
    "prebuilts/cmake|platform/prebuilts/cmake"
    "prebuilts/go/linux-x86|platform/prebuilts/go/linux-x86"
    "prebuilts/python/linux-x86|platform/prebuilts/python/linux-x86"
    "prebuilts/rust|platform/prebuilts/rust"
)

echo "=== 开始克隆 prebuilts 仓库 ==="
SUCCESS=0
FAILED=0

for entry in "${REPOS[@]}"; do
    IFS='|' read -r path name <<< "$entry"
    if [ -d "/root/aosp/$path" ] && [ -n "$(ls -A /root/aosp/$path 2>/dev/null)" ]; then
        echo "  ✓ $path 已存在，跳过"
        SUCCESS=$((SUCCESS + 1))
        continue
    fi

    echo ""
    echo "  克隆 $name ..."
    mkdir -p "/root/aosp/$path"
    rm -rf "/root/aosp/$path"

    # 尝试带 tag
    if git clone --depth=1 --branch "$TAG" "$BASE/$name" "/root/aosp/$path" 2>&1 | tail -2; then
        sz=$(du -sh "/root/aosp/$path" 2>/dev/null | awk '{print $1}')
        echo "  ✓ $path ($sz)"
        SUCCESS=$((SUCCESS + 1))
    else
        echo "  ⚠ tag失败，尝试master..."
        rm -rf "/root/aosp/$path"
        if git clone --depth=1 "$BASE/$name" "/root/aosp/$path" 2>&1 | tail -2; then
            sz=$(du -sh "/root/aosp/$path" 2>/dev/null | awk '{print $1}')
            echo "  → $path ($sz)"
            SUCCESS=$((SUCCESS + 1))
        else
            echo "  ✗ $path 失败"
            FAILED=$((FAILED + 1))
            rm -rf "/root/aosp/$path"
        fi
    fi
done

echo ""
echo "=== 完成: $SUCCESS 成功, $FAILED 失败 ==="
echo ""
echo "=== prebuilts 目录 ==="
ls /root/aosp/prebuilts/
echo ""
du -sh /root/aosp/prebuilts/ 2>/dev/null
