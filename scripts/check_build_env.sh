#!/bin/bash
echo "=== Java 版本 ==="
java -version 2>&1
echo ""
echo "=== Python 版本 ==="
python3 --version
echo ""
echo "=== build/envsetup.sh 检查 ==="
ls -la /root/aosp/build/envsetup.sh
echo ""
echo "=== 关键编译文件检查 ==="
for f in build/envsetup.sh build/make/core/Makefile build/soong/soong_ui.bash; do
    if [ -f "/root/aosp/$f" ]; then
        echo "  ✓ $f"
    else
        echo "  ✗ $f 缺失"
    fi
done

echo ""
echo "=== 预构建工具链检查 ==="
ls /root/aosp/prebuilts/jdk/jdk17/ 2>/dev/null | head -3 || echo "  jdk17 prebuilt 缺失"
ls /root/aosp/prebuilts/build-tools/ 2>/dev/null | head -3 || echo "  build-tools prebuilt 缺失"

echo ""
echo "=== 内存和磁盘 ==="
free -h | head -2
df -h /root | tail -1

echo ""
echo "=== CPU 核心 ==="
nproc

echo ""
echo "=== 关键源文件验证 ==="
ls /root/aosp/frameworks/base/core/java/android/spoof/ 2>/dev/null | head -10
echo "---"
ls /root/aosp/frameworks/base/services/core/java/com/android/server/spoof/ 2>/dev/null | head -10
