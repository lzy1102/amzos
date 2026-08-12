#!/bin/bash
# 找出所有只有.git符号链接没有源文件的仓库
cd /root/aosp
empty_repos=""
count=0
while IFS= read -r proj; do
    path=$(echo "$proj" | sed 's|^platform/||')
    if [ -d "$path" ]; then
        # 统计非.git文件数量
        file_count=$(ls -A "$path" 2>/dev/null | grep -v '^\.git$' | wc -l)
        if [ "$file_count" -eq 0 ]; then
            count=$((count+1))
            empty_repos="$empty_repos $proj"
            echo "EMPTY: $path"
        fi
    fi
done < .repo/project.list
echo "===TOTAL_EMPTY==="
echo "$count"
echo "===REPO_LIST==="
echo "$empty_repos"
