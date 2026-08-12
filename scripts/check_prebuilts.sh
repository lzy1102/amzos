#!/bin/bash
echo "=== prebuilts 目录结构 ==="
ls /root/aosp/prebuilts/ 2>/dev/null

echo ""
echo "=== prebuilts/jdk ==="
ls /root/aosp/prebuilts/jdk/ 2>/dev/null || echo "  jdk 目录缺失"

echo ""
echo "=== prebuilts/build-tools ==="
ls /root/aosp/prebuilts/build-tools/ 2>/dev/null || echo "  build-tools 目录缺失"

echo ""
echo "=== prebuilts/clang ==="
ls /root/aosp/prebuilts/clang/ 2>/dev/null || echo "  clang 目录缺失"

echo ""
echo "=== manifest 中的 prebuilts/jdk 项目 ==="
grep 'prebuilts/jdk' /root/aosp/.repo/manifests/default.xml | head -3

echo ""
echo "=== manifest 中的 prebuilts/build-tools 项目 ==="
grep 'prebuilts/build-tools' /root/aosp/.repo/manifests/default.xml | head -3

echo ""
echo "=== exclude.xml 中是否排除了 prebuilts ==="
grep 'prebuilts' /root/aosp/.repo/local_manifests/exclude.xml 2>/dev/null | head -10

echo ""
echo "=== 需要同步的prebuilts仓库 ==="
echo "prebuilts/jdk/jdk17"
echo "prebuilts/build-tools"
echo "prebuilts/clang/host/linux-x86"
echo "prebuilts/sdk"
echo "prebuilts/misc"
