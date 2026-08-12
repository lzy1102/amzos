#!/bin/bash
# 修复 Android.bp 中的双逗号问题
sed -i 's/prop_spoof.cpp",,/prop_spoof.cpp",/' /root/aosp/bionic/libc/system_properties/Android.bp
echo "=== 修复后 ==="
grep -n 'prop_spoof' /root/aosp/bionic/libc/system_properties/Android.bp
echo ""
echo "=== 重新编译 ==="
cd /root/aosp
export USE_CCACHE=1
export CCACHE_EXEC=/usr/bin/ccache
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
export PATH=$JAVA_HOME/bin:$PATH

source build/envsetup.sh 2>/dev/null
lunch aosp_x86_64-ap2a-userdebug 2>&1 | tail -5

echo ""
echo "=== 开始编译 ==="
make -j$(nproc) framework services 2>&1 | tee /root/build_framework.log | tail -100
RESULT=${PIPESTATUS[0]}
echo ""
echo "编译结果: $RESULT"
if [ $RESULT -eq 0 ]; then
    echo "✓ 成功!"
else
    echo "✗ 失败"
    tail -30 /root/build_framework.log
fi
