#!/bin/bash
# 修复 googletest 项目状态
export PATH=/root/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
cd /root/aosp

# 检查 googletest 状态
echo "=== googletest 状态 ==="
ls -la external/googletest/.git 2>/dev/null
file external/googletest/.git 2>/dev/null

# 删除并重新checkout
echo "=== 修复 googletest ==="
rm -rf external/googletest
cd /root/aosp
# repo sync 会自动重新checkout
echo "googletest 已删除，将在下次 repo sync 时重新checkout"

# 检查是否有其他类似问题的项目
echo "=== 检查其他 unsupported checkout state 项目 ==="
for proj_dir in $(find /root/aosp -maxdepth 3 -name ".git" -type f 2>/dev/null | head -20); do
    echo "检查: $proj_dir"
done
