#!/bin/bash
# 检查所有空检出仓库并强制重新检出
cd /root/aosp

echo "=== 检查空检出仓库 ==="
empty_repos=()
total_repos=0
empty_count=0

# 遍历所有git仓库
while IFS= read -r gitdir; do
    repo_dir=$(dirname "$gitdir")
    # 跳过.repo目录
    if [[ "$repo_dir" == *"/.repo/"* ]]; then
        continue
    fi
    total_repos=$((total_repos + 1))

    # 计算实际文件数（排除.git）
    file_count=$(find "$repo_dir" -type f -not -path "*/.git/*" 2>/dev/null | wc -l)
    git_count=$(cd "$repo_dir" && git ls-files 2>/dev/null | wc -l)

    if [ "$git_count" -gt 0 ] && [ "$file_count" -eq 0 ]; then
        rel_path=${repo_dir#/root/aosp/}
        empty_repos+=("$rel_path")
        empty_count=$((empty_count + 1))
        echo "  空检出: $rel_path (git跟踪: $git_count 文件)"
    fi
done < <(find . -name ".git" -type d 2>/dev/null | head -200)

echo ""
echo "=== 统计 ==="
echo "检查仓库数: $total_repos"
echo "空检出数: $empty_count"

if [ $empty_count -gt 0 ]; then
    echo ""
    echo "=== 开始强制重新检出 ==="
    for repo in "${empty_repos[@]}"; do
        echo "--- 检出 $repo ---"
        cd "/root/aosp/$repo"
        # 强制从git重新检出
        git checkout -f HEAD 2>&1 | tail -2
        git clean -fd 2>&1 | tail -2
        file_count=$(find . -type f -not -path "./.git/*" 2>/dev/null | wc -l)
        echo "  文件数: $file_count"
        cd /root/aosp
    done
fi

echo ""
echo "=== 完成 ==="
