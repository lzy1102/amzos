#!/bin/bash
# 删除所有Pixel设备目录，x86_64模拟器编译不需要
set +e
cd /root/aosp

echo "=== 清理Pixel设备目录 ==="

# 所有Pixel设备和相关目录（保留atv、cuttlefish、contexthub、trout、vrservices）
PIXEL_DIRS=(
    device/google/barbet
    device/google/barbet-sepolicy
    device/google/gs101
    device/google/gs101-sepolicy
    device/google/gs201
    device/google/gs201-sepolicy
    device/google/gs-common
    device/google/shusky
    device/google/shusky-kernel
    device/google/shusky-sepolicy
    device/google/sunfish
    device/google/sunfish-sepolicy
    device/google/tangorpro
    device/google/tangorpro-kernel
    device/google/tangorpro-sepolicy
    device/google/zuma
    device/google/zuma-sepolicy
)

for dir in "${PIXEL_DIRS[@]}"; do
    if [ -d "$dir" ]; then
        echo "删除 $dir"
        rm -rf "$dir"
    fi
done

echo ""
echo "=== 清理后device/google目录 ==="
ls device/google/

echo ""
echo "=== 检查是否还有断链接 ==="
find device/google -type l ! -exec test -e {} \; -print 2>/dev/null

echo ""
echo "=== 检查barbet是否还有引用 ==="
grep -rl "device/google/barbet" device/ 2>/dev/null | head -5
grep -rl "device/google/gs101" device/ 2>/dev/null | head -5
grep -rl "device/google/shusky" device/ 2>/dev/null | head -5

echo ""
echo "完成"
