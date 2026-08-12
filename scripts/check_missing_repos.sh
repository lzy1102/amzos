#!/bin/bash
# 检查缺失的关键仓库
cd /root/aosp

echo "=== 检查关键仓库是否存在 ==="
for d in cts build/soong system/apex prebuilts/sdk prebuilts/module_sdk; do
    if [ -d "$d" ]; then
        echo "✓ $d 存在"
    else
        echo "✗ $d 缺失"
    fi
done

echo ""
echo "=== 检查cts_defaults定义位置 ==="
grep -rl 'name: "cts_defaults"' --include='*.bp' . 2>/dev/null | head -5

echo ""
echo "=== 检查apex-lowest-min-sdk-version定义 ==="
grep -rl 'name: "apex-lowest-min-sdk-version"' --include='*.bp' . 2>/dev/null | head -5

echo ""
echo "=== 检查framework-system-server-module-defaults定义 ==="
grep -rl 'name: "framework-system-server-module-defaults"' --include='*.bp' . 2>/dev/null | head -5

echo ""
echo "=== 检查latest_android_media_audio_common_types定义 ==="
grep -rl 'latest_android_media_audio_common_types' --include='*.bp' . 2>/dev/null | head -5

echo ""
echo "=== 检查vhalclient_defaults定义 ==="
grep -rl 'name: "vhalclient_defaults"' --include='*.bp' . 2>/dev/null | head -5

echo ""
echo "=== 检查deqp_and_deps_defaults定义 ==="
grep -rl 'name: "deqp_and_deps_defaults"' --include='*.bp' . 2>/dev/null | head -5

echo ""
echo "=== 检查framework-sources-module-defaults定义 ==="
grep -rl 'name: "framework-sources-module-defaults"' --include='*.bp' . 2>/dev/null | head -5

echo ""
echo "=== 检查mts-target-sdk-version-current定义 ==="
grep -rl 'name: "mts-target-sdk-version-current"' --include='*.bp' . 2>/dev/null | head -5
