#!/bin/bash
# 检查之前缺失的依赖仓库
export PATH=/root/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
cd /root/aosp

echo "=== 检查之前缺失的依赖 ==="
DEPS=(
    "platform/cts"
    "external/elfutils"
    "frameworks/base"
    "frameworks/av"
    "packages/modules"
    "hardware/interfaces"
    "build/soong"
    "build/bazel"
    "external/googletest"
    "system/tools/xsdc"
    "system/apex"
    "external/icu"
    "external/expat"
    "external/libxml2"
    "external/protobuf"
    "external/protobuf"
    "external/boringssl"
    "external/zlib"
    "external/sqlite"
    "external/okhttp"
    "external/kotlinc"
    "external/dagger"
    "external/guava"
    "external/libphonenumber"
    "external/jsr305"
)

for dep in "${DEPS[@]}"; do
    if [ -d "$dep" ] && [ -n "$(ls -A $dep 2>/dev/null)" ]; then
        echo "OK $dep ($(du -sh $dep 2>/dev/null | cut -f1))"
    else
        echo "MISSING $dep"
    fi
done

echo "=== 修复 googletest ==="
rm -rf external/googletest 2>/dev/null
# 从 .repo/projects 恢复
if [ -d ".repo/projects/external/googletest.git" ]; then
    echo "googletest 项目存在，尝试checkout"
    repo sync -c -j1 --no-tags external/googletest 2>&1 | tail -5
else
    echo "googletest 项目不存在于 .repo/projects"
fi
