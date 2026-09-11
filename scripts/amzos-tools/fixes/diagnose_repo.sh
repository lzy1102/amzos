#!/bin/bash
echo "=== 完整 remote 配置 ==="
grep -A3 '<remote' /root/aosp/.repo/manifests/default.xml | head -10

echo ""
echo "=== 检查 .repo 状态 ==="
ls -la /root/aosp/.repo/*.lock 2>/dev/null
ls /root/aosp/.repo/project_objects/ 2>/dev/null | head -5
ls /root/aosp/.repo/projects/frameworks/ 2>/dev/null

echo ""
echo "=== 检查 frameworks/base project config ==="
cat /root/aosp/.repo/projects/frameworks/base/config 2>/dev/null || echo "  无 config 文件"
cat /root/aosp/.repo/project.frameworks/base.git/config 2>/dev/null || echo "  无 .git config"

echo ""
echo "=== 清理 lock 文件 ==="
find /root/aosp/.repo -name "*.lock" -type f 2>/dev/null | head -10
find /root/aosp/.repo -name "*.lock" -type f -delete 2>/dev/null
echo "  已清理"

echo ""
echo "=== 尝试 repo sync frameworks/base ==="
cd /root/aosp
export PATH="/root/bin:$PATH"
timeout 120 /root/bin/repo sync -c -j1 --no-tags --no-clone-bundle frameworks/base 2>&1 | tail -20
echo "EXIT=$?"

echo ""
echo "=== frameworks/base 状态 ==="
ls /root/aosp/frameworks/base 2>/dev/null | head -10
du -sh /root/aosp/frameworks/base 2>/dev/null
