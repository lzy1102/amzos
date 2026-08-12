#!/bin/bash
# 同步缺失的仓库
export PATH=/root/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
cd /root/aosp

MISSING_PROJECTS="system/apex"

for proj in $MISSING_PROJECTS; do
    if [ ! -d "$proj" ] || [ -z "$(ls -A $proj 2>/dev/null)" ]; then
        echo "=== 同步 $proj ==="
        # 清理可能阻止的项目
        for i in 1 2 3 4 5; do
            OUTPUT=$(repo sync -c -j1 --no-tags $proj 2>&1)
            echo "$OUTPUT" | tail -3
            PROBLEM=$(echo "$OUTPUT" | grep "Cannot remove project" | head -1 | cut -d: -f2 | tr -d ' ')
            if [ -z "$PROBLEM" ]; then
                echo "  $proj 同步成功"
                break
            fi
            echo "  清理阻塞项目: $PROBLEM"
            cd "/root/aosp/$PROBLEM" 2>/dev/null && git clean -fdx 2>&1 | tail -2
            cd /root/aosp
        done
    else
        echo "$proj 已存在"
    fi
done

# 检查 csuite_test 来源
echo "=== 搜索 csuite_test 定义 ==="
find /root/aosp -name "*.go" -exec grep -l "csuite_test" {} \; 2>/dev/null | head -5
echo "=== 搜索 library_linking_strategy 定义 ==="
find /root/aosp -name "*.go" -exec grep -l "library_linking_strategy" {} \; 2>/dev/null | head -5
