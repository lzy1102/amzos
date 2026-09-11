#!/bin/bash
# 克隆编译必需的缺失仓库
TAG="android-14.0.0_r73"
BASE="https://mirrors.ustc.edu.cn/aosp"

git config --global http.postBuffer 524288000
git config --global http.version HTTP/1.1
git config --global core.compression 0

# 编译aosp_x86_64需要的额外仓库
REPOS=(
    "kernel/configs|platform/kernel/configs"
    "system/libbase|platform/system/libbase"
    "system/libfmq|platform/system/libfmq"
    "system/libvintf|platform/system/libvintf"
    "system/unwinding|platform/system/unwinding"
    "system/tools/aidl|platform/system/tools/aidl"
    "system/tools/hidl|platform/system/tools/hidl"
    "system/tools/mkbootimg|platform/system/tools/mkbootimg"
    "system/tools/daprot|platform/system/tools/daprot"
    "system/update_engine|platform/system/update_engine"
    "external/googletest|platform/external/googletest"
    "external/protobuf|platform/external/protobuf"
    "external/llvm|platform/external/llvm"
    "external/libcxx|platform/external/libcxx"
    "external/libcxxabi|platform/external/libcxxabi"
    "external/libunwind|platform/external/libunwind"
    "external/zlib|platform/external/zlib"
    "external/boringssl|platform/external/boringssl"
    "external/openssl|platform/external/openssl"
    "external/icu|platform/external/icu"
    "external/expat|platform/external/expat"
    "external/libxml2|platform/external/libxml2"
    "external/sqlite|platform/external/sqlite"
    "external/fmtlib|platform/external/fmtlib"
    "external/jsoncpp|platform/external/jsoncpp"
    "packages/modules/adb|platform/packages/modules/adb"
    "tools/asuite|platform/tools/asuite"
)

echo "=== 批量克隆缺失仓库 ==="
SUCCESS=0
FAILED=0

for entry in "${REPOS[@]}"; do
    IFS='|' read -r path name <<< "$entry"
    if [ -d "/root/aosp/$path" ] && [ -n "$(ls -A /root/aosp/$path 2>/dev/null)" ]; then
        SUCCESS=$((SUCCESS + 1))
        continue
    fi

    echo "  克隆 $name ..."
    mkdir -p "/root/aosp/$path"
    rm -rf "/root/aosp/$path"

    if git clone --depth=1 --branch "$TAG" "$BASE/$name" "/root/aosp/$path" 2>&1 | tail -1; then
        sz=$(du -sh "/root/aosp/$path" 2>/dev/null | awk '{print $1}')
        echo "  ✓ $path ($sz)"
        SUCCESS=$((SUCCESS + 1))
    else
        echo "  ⚠ tag失败，尝试master..."
        rm -rf "/root/aosp/$path"
        if git clone --depth=1 "$BASE/$name" "/root/aosp/$path" 2>&1 | tail -1; then
            sz=$(du -sh "/root/aosp/$path" 2>/dev/null | awk '{print $1}')
            echo "  → $path ($sz)"
            SUCCESS=$((SUCCESS + 1))
        else
            echo "  ✗ $path 失败"
            FAILED=$((FAILED + 1))
            rm -rf "/root/aosp/$path"
        fi
    fi
done

echo ""
echo "=== 完成: $SUCCESS 成功, $FAILED 失败 ==="
