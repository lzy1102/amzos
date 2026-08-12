#!/bin/bash
# 清理所有有未跟踪文件的项目并同步xsdc
export PATH=/root/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
cd /root/aosp

# 循环清理所有被排除但有未跟踪文件的项目
for i in 1 2 3 4 5; do
    echo "=== 尝试同步 (第$i次) ==="
    OUTPUT=$(repo sync -c -j1 --no-tags system/tools/xsdc 2>&1)
    echo "$OUTPUT" | tail -5

    # 查找有问题的项目
    PROBLEM=$(echo "$OUTPUT" | grep "Cannot remove project" | head -1 | cut -d: -f2 | tr -d ' ')
    if [ -z "$PROBLEM" ]; then
        echo "=== 同步成功 ==="
        break
    fi

    echo "清理项目: $PROBLEM"
    cd "/root/aosp/$PROBLEM" 2>/dev/null && git clean -fdx 2>&1 | tail -3
    cd /root/aosp
done

echo "=== 验证 xsdc ==="
ls system/tools/xsdc/ 2>/dev/null | head -5
