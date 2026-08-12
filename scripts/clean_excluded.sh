#!/bin/bash
# 删除所有被排除但已存在的设备目录
export PATH=/root/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
cd /root/aosp

echo "=== 删除被排除的设备目录 ==="
EXCLUDE_DIRS=(
    device/amlogic/yukawa
    device/amlogic/yukawa-kernel
    device/generic/arm64
    device/generic/armv7-a-neon
    device/generic/uml
    device/google/akita
    device/google/akita-kernel
    device/google/akita-sepolicy
    device/google/bluejay
    device/google/bluejay-kernel
    device/google/bluejay-sepolicy
    device/google/bramble
    device/google/bramble-sepolicy
    device/google/coral
    device/google/coral-kernel
    device/google/coral-sepolicy
    device/google/felix
    device/google/felix-kernel
    device/google/felix-sepolicy
    device/google/lynx
    device/google/lynx-kernel
    device/google/lynx-sepolicy
    device/google/pantah
    device/google/pantah-kernel
    device/google/pantah-sepolicy
    device/google/raviole
    device/google/raviole-kernel
    device/google/redbull
    device/google/redbull-kernel
    device/google/redbull-sepolicy
    device/google/redfin
    device/google/redfin-sepolicy
    device/google/sunfish
    device/google/sunfish-kernel
    device/google/sunfish-sepolicy
    # 其他可能的残留
    device/google/shusky
    device/google/shusky-kernel
    device/google/cuttlefish
    device/google/cuttlefish_prebuilts
    device/google/caimito
    device/google/caimito-kernel
    device/google/comet
    device/google/comet-kernel
    device/google/tangorpro
    device/google/tangorpro-kernel
    device/google/zebra
)

for dir in "${EXCLUDE_DIRS[@]}"; do
    if [ -d "$dir" ]; then
        echo "删除 $dir"
        rm -rf "$dir"
    fi
done

echo "=== 删除完成 ==="
echo "=== 检查残留的 device/google 目录 ==="
ls -d device/google/*/ 2>/dev/null | head -20
