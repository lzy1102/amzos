#!/bin/bash
cd /root/aosp

echo "=== 检查 frameworks/base bare repo ==="
ls -la .repo/projects/frameworks/base.git/ 2>/dev/null | head -10
echo ""
echo "=== bare repo config ==="
cat .repo/projects/frameworks/base.git/config 2>/dev/null
echo ""
echo "=== bare repo objects ==="
du -sh .repo/projects/frameworks/base.git/objects 2>/dev/null
find .repo/projects/frameworks/base.git/objects -type f 2>/dev/null | head -5
echo ""
echo "=== bare repo HEAD ==="
cat .repo/projects/frameworks/base.git/HEAD 2>/dev/null
echo ""
echo "=== bare repo refs ==="
find .repo/projects/frameworks/base.git/refs -type f 2>/dev/null | head -5
git --git-dir=.repo/projects/frameworks/base.git log --oneline -3 2>&1 | head -5
echo ""
echo "=== 尝试 repo sync -l (本地checkout) ==="
export PATH="/root/bin:$PATH"
timeout 60 /root/bin/repo sync -l -j1 frameworks/base 2>&1 | tail -10
echo "EXIT=$?"
echo ""
echo "=== frameworks/base 状态 ==="
ls /root/aosp/frameworks/base 2>/dev/null | head -10
du -sh /root/aosp/frameworks/base 2>/dev/null
