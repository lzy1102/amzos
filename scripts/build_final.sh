#!/bin/bash
cd /root/aosp
export USE_CCACHE=1
export CCACHE_EXEC=/usr/bin/ccache
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
export PATH=$JAVA_HOME/bin:$PATH

# source 和 lunch
source build/envsetup.sh
lunch aosp_x86_64-ap2a-userdebug

# 验证
echo "TARGET_RELEASE=$TARGET_RELEASE"
echo "TARGET_PRODUCT=$TARGET_PRODUCT"
echo "TARGET_BUILD_VARIANT=$TARGET_BUILD_VARIANT"

if [ -z "$TARGET_RELEASE" ]; then
    echo "ERROR: TARGET_RELEASE not set!"
    exit 1
fi

echo ""
echo "=== 开始编译 ==="
echo "开始时间: $(date)"

# 直接使用 build/soong/soong_ui.bash 构建，绕过 m wrapper
build/soong/soong_ui.bash --make-mode --dir=$(pwd) framework services 2>&1 | tee /root/build_framework.log | tail -200
RESULT=${PIPESTATUS[0]}

echo ""
echo "结束时间: $(date)"
echo "编译结果: $RESULT"

if [ $RESULT -eq 0 ]; then
    echo "✓ framework services 编译成功!"
else
    echo "✗ 编译失败"
    echo "=== 错误日志 ==="
    grep -i "error" /root/build_framework.log | tail -20
fi
