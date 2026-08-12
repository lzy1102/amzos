#!/bin/bash
# 本地检出所有已下载的仓库文件
cd /root/aosp

echo "=== .repo大小 ==="
du -sh .repo/ 2>/dev/null

echo ""
echo "=== 统计空检出仓库 ==="
empty_count=0
total_count=0
for gitdir in .repo/projects/*/*.git .repo/projects/*/*/*.git .repo/projects/*/*/*/*.git .repo/projects/*/*/*/*/*.git; do
    [ -d "$gitdir" ] || continue
    total_count=$((total_count + 1))
    project_path=$(echo "$gitdir" | sed 's|.repo/projects/||; s|.git$||')
    if [ -d "$project_path" ]; then
        file_count=$(ls -A "$project_path" 2>/dev/null | grep -v '^\.git$' | wc -l)
        if [ "$file_count" -eq 0 ]; then
            empty_count=$((empty_count + 1))
        fi
    fi
done
echo "总仓库数: $total_count"
echo "空检出仓库数: $empty_count"

echo ""
echo "=== 开始本地检出 (repo sync -l) ==="
echo "这会从已下载的.git中检出文件，不需要网络..."
timeout 600 repo sync -l -j8 2>&1 | tail -30

echo ""
echo "=== 检出后统计空仓库 ==="
empty_count2=0
for gitdir in .repo/projects/*/*.git .repo/projects/*/*/*.git .repo/projects/*/*/*/*.git .repo/projects/*/*/*/*/*.git; do
    [ -d "$gitdir" ] || continue
    project_path=$(echo "$gitdir" | sed 's|.repo/projects/||; s|.git$||')
    if [ -d "$project_path" ]; then
        file_count=$(ls -A "$project_path" 2>/dev/null | grep -v '^\.git$' | wc -l)
        if [ "$file_count" -eq 0 ]; then
            empty_count2=$((empty_count2 + 1))
        fi
    fi
done
echo "检出后空仓库数: $empty_count2"

echo ""
echo "=== 检查关键缺失模块定义 ==="
echo "cts_defaults:"
grep -rl 'name: "cts_defaults"' --include='*.bp' cts/ 2>/dev/null | head -3
echo ""
echo "apex-lowest-min-sdk-version:"
grep -rl 'apex-lowest-min-sdk-version' --include='*.bp' build/ 2>/dev/null | head -3
echo ""
echo "framework-system-server-module-defaults:"
grep -rl 'framework-system-server-module-defaults' --include='*.bp' frameworks/ 2>/dev/null | grep -v 'defaults:' | head -3
