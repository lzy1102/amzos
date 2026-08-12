#!/bin/bash
cd /root/aosp

# 环境设置
export USE_CCACHE=1
export CCACHE_EXEC=/usr/bin/ccache
ccache -M 50G 2>/dev/null || true
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
export PATH=$JAVA_HOME/bin:$PATH

# 初始化
source build/envsetup.sh
lunch aosp_x86_64-ap2a-userdebug

echo ""
echo "============================================"
echo " 开始编译: framework services"
echo " 开始时间: $(date)"
echo "============================================"
echo ""

# 编译 framework 和 services（包含我们的修改）
make -j$(nproc) framework services 2>&1 | tee /root/build_framework.log | tail -200
RESULT=${PIPESTATUS[0]}

echo ""
echo "结束时间: $(date)"
echo "编译结果: $RESULT"

if [ $RESULT -eq 0 ]; then
    echo ""
    echo "============================================"
    echo " ✓ framework services 编译成功!"
    echo "============================================"
    echo ""
    echo "产物位置: out/target/product/generic_x86_64/"
    ls -la out/target/product/generic_x86_64/system/framework/ 2>/dev/null | head -20
else
    echo ""
    echo "============================================"
    echo " ✗ 编译失败"
    echo "============================================"
    echo ""
    echo "=== 最后50行错误日志 ==="
    tail -50 /root/build_framework.log
fi
