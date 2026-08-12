#!/bin/bash
# AOSP完整编译脚本
cd /root/aosp

echo "================================================"
echo " AOSP 编译开始"
echo " 时间: $(date)"
echo "================================================"

# 环境初始化
source build/envsetup.sh
if [ $? -ne 0 ]; then
    echo "错误: build/envsetup.sh 失败"
    exit 1
fi

# 选择目标 (Android 14需要<product>-<release>-<variant>格式)
lunch aosp_x86_64-ap2a-userdebug
if [ $? -ne 0 ]; then
    echo "错误: lunch 失败"
    exit 1
fi

echo "================================================"
echo " 开始编译 (m -j12)"
echo "================================================"

# 编译（先framework，再全量）
m -j12 2>&1 | tee /root/build_aosp_full.log

BUILD_EXIT=${PIPESTATUS[0]}
echo "================================================"
echo " 编译结束: $(date)"
echo " 退出码: $BUILD_EXIT"
echo "================================================"

if [ $BUILD_EXIT -eq 0 ]; then
    echo "编译成功！"
else
    echo "编译失败，查看日志: /root/build_aosp_full.log"
    # 显示最后50行错误
    echo "=== 最后50行 ==="
    tail -50 /root/build_aosp_full.log
fi

exit $BUILD_EXIT
