#!/bin/bash
# AOSP 编译脚本 - 完整版
cd /root/aosp

echo "=== 1. 初始化编译环境 ==="
export USE_CCACHE=1
export CCACHE_EXEC=/usr/bin/ccache
ccache -M 50G 2>/dev/null || true

# 设置 Java
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
export PATH=$JAVA_HOME/bin:$PATH

echo "=== 2. source envsetup + lunch ==="
# 必须在同一个shell中执行source和lunch
source build/envsetup.sh
if [ $? -ne 0 ]; then
    echo "ERROR: source build/envsetup.sh failed"
    exit 1
fi

echo ""
echo "=== 3. lunch ==="
lunch aosp_x86_64-userdebug
if [ $? -ne 0 ]; then
    echo "ERROR: lunch failed"
    exit 1
fi

echo ""
echo "=== 4. 编译配置 ==="
echo "TARGET_PRODUCT: $TARGET_PRODUCT"
echo "TARGET_BUILD_VARIANT: $TARGET_BUILD_VARIANT"
echo "TARGET_ARCH: $TARGET_ARCH"

echo ""
echo "=== 5. 开始编译 ==="
echo "开始时间: $(date)"
echo "编译目标: framework services"
echo ""

# 使用 m 命令（envsetup.sh 中定义的 make wrapper）
m framework services 2>&1 | tee /root/build_framework.log | tail -100
RESULT=${PIPESTATUS[0]}

echo ""
echo "结束时间: $(date)"
echo "编译结果: $RESULT"

if [ $RESULT -eq 0 ]; then
    echo ""
    echo "=== ✓ framework services 编译成功! ==="
    echo "开始全量编译..."
    m 2>&1 | tee /root/build_full.log | tail -100
    FULL_RESULT=${PIPESTATUS[0]}
    echo "全量编译结果: $FULL_RESULT"
else
    echo ""
    echo "=== ✗ 编译失败 ==="
    echo "查看完整日志: /root/build_framework.log"
    tail -30 /root/build_framework.log
fi
