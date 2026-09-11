#!/bin/bash
# 修复 Android.bp 中的双逗号问题
sed -i 's/prop_spoof.cpp",,/prop_spoof.cpp",/' /root/aosp/bionic/libc/system_properties/Android.bp
echo "=== prop_spoof in Android.bp ==="
grep -n 'prop_spoof' /root/aosp/bionic/libc/system_properties/Android.bp

cd /root/aosp
export USE_CCACHE=1
export CCACHE_EXEC=/usr/bin/ccache
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
export PATH=$JAVA_HOME/bin:$PATH

# 关键：source 和 lunch 必须在当前 shell 执行
source build/envsetup.sh
lunch aosp_x86_64-ap2a-userdebug

# 显式 export 关键变量
export TARGET_RELEASE=ap2a
export TARGET_PRODUCT=aosp_x86_64
export TARGET_BUILD_VARIANT=userdebug

echo ""
echo "=== 编译配置验证 ==="
echo "TARGET_PRODUCT=$TARGET_PRODUCT"
echo "TARGET_RELEASE=$TARGET_RELEASE"
echo "TARGET_BUILD_VARIANT=$TARGET_BUILD_VARIANT"
echo "TARGET_ARCH=$TARGET_ARCH"

echo ""
echo "=== 开始编译: framework services ==="
echo "开始时间: $(date)"
echo ""

# 使用 m 命令（envsetup.sh 定义的 wrapper，会继承所有环境变量）
m framework services 2>&1 | tee /root/build_framework.log | tail -200
RESULT=${PIPESTATUS[0]}

echo ""
echo "结束时间: $(date)"
echo "编译结果: $RESULT"

if [ $RESULT -eq 0 ]; then
    echo ""
    echo "=== ✓ framework services 编译成功! ==="
    ls -la out/target/product/generic_x86_64/system/framework/ 2>/dev/null | head -10
else
    echo ""
    echo "=== ✗ 编译失败 ==="
    echo "=== 最后50行日志 ==="
    tail -50 /root/build_framework.log
fi
