#!/bin/bash
cd /root/aosp
export USE_CCACHE=1
export CCACHE_EXEC=/usr/bin/ccache
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
export PATH=$JAVA_HOME/bin:$PATH

source build/envsetup.sh
lunch aosp_x86_64-ap2a-userdebug

echo "TARGET_RELEASE=$TARGET_RELEASE"
echo "TARGET_PRODUCT=$TARGET_PRODUCT"

echo ""
echo "=== 开始编译 ==="
echo "开始时间: $(date)"

# 直接 make，确保在同一个 shell 中
make -j12 framework services 2>&1 | tee /root/build_framework.log | tail -200
RESULT=${PIPESTATUS[0]}

echo ""
echo "结束时间: $(date)"
echo "编译结果: $RESULT"

if [ $RESULT -eq 0 ]; then
    echo "✓ framework services 编译成功!"
    ls out/target/product/generic_x86_64/system/framework/ 2>/dev/null | head -10
else
    echo "✗ 编译失败"
    grep -iE "error|fatal" /root/build_framework.log | tail -20
fi
