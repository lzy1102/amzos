#!/bin/bash
echo "=== manifest remote 配置 ==="
grep -E '<remote|<default' /root/aosp/.repo/manifests/default.xml | head -5

echo ""
echo "=== system/sepolicy 项目定义 ==="
grep 'system/sepolicy' /root/aosp/.repo/manifests/default.xml | head -3

echo ""
echo "=== frameworks/base 项目定义 ==="
grep 'frameworks/base"' /root/aosp/.repo/manifests/default.xml | head -3

echo ""
echo "=== 测试正确URL (platform/system/sepolicy) ==="
curl -sI --connect-timeout 10 "https://mirrors.ustc.edu.cn/aosp/platform/system/sepolicy/info/refs?service=git-upload-pack" 2>&1 | head -5

echo ""
echo "=== 测试 frameworks/base ==="
curl -sI --connect-timeout 10 "https://mirrors.ustc.edu.cn/aosp/platform/frameworks/base/info/refs?service=git-upload-pack" 2>&1 | head -5

echo ""
echo "=== 测试 git clone system/sepolicy ==="
cd /tmp
rm -rf test_clone2
timeout 90 git clone --depth=1 https://mirrors.ustc.edu.cn/aosp/platform/system/sepolicy /tmp/test_clone2 2>&1 | tail -5
echo "EXIT=$?"
du -sh /tmp/test_clone2 2>/dev/null
ls /tmp/test_clone2 2>/dev/null | head -5
rm -rf /tmp/test_clone2
