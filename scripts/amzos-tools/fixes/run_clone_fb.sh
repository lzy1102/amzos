#!/bin/bash
TAG="android-14.0.0_r73"
LOG="/root/clone_fb.log"
echo "=== 开始克隆 frameworks/base $(date) ===" > $LOG

# 尝试 USTC
git clone --depth=1 --branch "$TAG" \
    https://mirrors.ustc.edu.cn/aosp/platform/frameworks/base \
    /root/aosp/frameworks/base >> $LOG 2>&1

if [ $? -eq 0 ] && [ -n "$(ls -A /root/aosp/frameworks/base 2>/dev/null)" ]; then
    sz=$(du -sh /root/aosp/frameworks/base | awk '{print $1}')
    files=$(ls /root/aosp/frameworks/base | wc -l)
    echo "" >> $LOG
    echo "✓ USTC 成功! 大小: $sz, 文件数: $files" >> $LOG
    echo "DONE:USTC" >> $LOG
    exit 0
fi

echo "USTC失败，尝试TUNA..." >> $LOG
rm -rf /root/aosp/frameworks/base
git clone --depth=1 --branch "$TAG" \
    https://aosp.tuna.tsinghua.edu.cn/platform/frameworks/base \
    /root/aosp/frameworks/base >> $LOG 2>&1

if [ $? -eq 0 ] && [ -n "$(ls -A /root/aosp/frameworks/base 2>/dev/null)" ]; then
    sz=$(du -sh /root/aosp/frameworks/base | awk '{print $1}')
    files=$(ls /root/aosp/frameworks/base | wc -l)
    echo "" >> $LOG
    echo "✓ TUNA 成功! 大小: $sz, 文件数: $files" >> $LOG
    echo "DONE:TUNA" >> $LOG
    exit 0
fi

echo "TUNA也失败" >> $LOG
echo "DONE:FAILED" >> $LOG
exit 1
