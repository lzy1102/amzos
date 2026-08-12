#!/bin/bash
# AOSP 编译环境初始化
export PATH=/root/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
cd /root/aosp

echo "=== Java 版本 ==="
java -version 2>&1 | head -3
echo "=== 设置 JAVA_HOME ==="
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
echo $JAVA_HOME

echo "=== source envsetup ==="
source build/envsetup.sh 2>&1 | tail -5

echo "=== lunch aosp_x86_64-userdebug ==="
lunch aosp_x86_64-userdebug 2>&1 | tail -20

echo "=== 环境变量检查 ==="
echo "TARGET_PRODUCT=$TARGET_PRODUCT"
echo "TARGET_BUILD_VARIANT=$TARGET_BUILD_VARIANT"
echo "TARGET_ARCH=$TARGET_ARCH"

echo "=== 保存环境到文件供后续使用 ==="
env | grep -E "TARGET_|ANDROID_|OUT_DIR|JAVA_HOME|PATH" > /tmp/aosp_env.sh
echo "export PATH=$PATH" >> /tmp/aosp_env.sh
echo "环境已保存到 /tmp/aosp_env.sh"
