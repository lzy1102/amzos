#!/bin/bash
# 重新克隆 frameworks/base，使用更稳健的配置
TAG="android-14.0.0_r73"

# 清理失败的状态
rm -rf /root/aosp/frameworks/base

# 优化 git 配置以处理大仓库
git config --global http.postBuffer 1048576000  # 1GB
git config --global http.version HTTP/1.1
git config --global core.compression 0
git config --global http.lowSpeedLimit 1000
git config --global http.lowSpeedTime 1800
# 禁用 HTTP/2 多路复用（代理可能不支持）
git config --global http.userAgent "git/2.41.0"

echo "=== 尝试 1: USTC 镜像 (HTTP/1.1, 大buffer) ==="
cd /root/aosp
git clone --depth=1 --branch "$TAG" \
    https://mirrors.ustc.edu.cn/aosp/platform/frameworks/base \
    /root/aosp/frameworks/base 2>&1 | tail -10

if [ -d /root/aosp/frameworks/base ] && [ -n "$(ls -A /root/aosp/frameworks/base 2>/dev/null)" ]; then
    sz=$(du -sh /root/aosp/frameworks/base | awk '{print $1}')
    files=$(ls /root/aosp/frameworks/base | wc -l)
    echo ""
    echo "✓ 成功! 大小: $sz, 文件数: $files"
    exit 0
fi

echo ""
echo "=== 尝试 2: TUNA 镜像 ==="
rm -rf /root/aosp/frameworks/base
git clone --depth=1 --branch "$TAG" \
    https://aosp.tuna.tsinghua.edu.cn/platform/frameworks/base \
    /root/aosp/frameworks/base 2>&1 | tail -10

if [ -d /root/aosp/frameworks/base ] && [ -n "$(ls -A /root/aosp/frameworks/base 2>/dev/null)" ]; then
    sz=$(du -sh /root/aosp/frameworks/base | awk '{print $1}')
    files=$(ls /root/aosp/frameworks/base | wc -l)
    echo ""
    echo "✓ TUNA成功! 大小: $sz, 文件数: $files"
    exit 0
fi

echo ""
echo "=== 尝试 3: USTC 不带tag (master分支) ==="
rm -rf /root/aosp/frameworks/base
git clone --depth=1 \
    https://mirrors.ustc.edu.cn/aosp/platform/frameworks/base \
    /root/aosp/frameworks/base 2>&1 | tail -10

if [ -d /root/aosp/frameworks/base ] && [ -n "$(ls -A /root/aosp/frameworks/base 2>/dev/null)" ]; then
    sz=$(du -sh /root/aosp/frameworks/base | awk '{print $1}')
    files=$(ls /root/aosp/frameworks/base | wc -l)
    echo ""
    echo "✓ master成功! 大小: $sz, 文件数: $files"
    exit 0
fi

echo ""
echo "✗ 所有尝试都失败"
exit 1
