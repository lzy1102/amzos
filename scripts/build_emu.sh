#!/bin/bash
# 编译模拟器镜像（sdk_phone64_x86_64）。JOBS 可控制并发，默认 -j8。
cd /root/aosp
export OUT_DIR=/root/out-emu
export ALLOW_MISSING_DEPENDENCIES=true DISABLE_DEXPREOPT_CHECK=true WITH_DEXPREOPT=false SELINUX_IGNORE_NEVERALLOWS=true
source build/envsetup.sh >/dev/null 2>&1
lunch sdk_phone64_x86_64-ap2a-userdebug >/dev/null 2>&1
echo "=== emulator build start: $(date -u) ===" > /root/bsEmu.log
m ${JOBS:--j8} >> /root/bsEmu.log 2>&1
echo "exit-$?" >> /root/bsEmu.log
