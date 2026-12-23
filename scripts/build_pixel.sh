#!/bin/bash
cd /root/aosp
export OUT_DIR=/root/out-pixel
export ALLOW_MISSING_DEPENDENCIES=true DISABLE_DEXPREOPT_CHECK=true WITH_DEXPREOPT=false SELINUX_IGNORE_NEVERALLOWS=true
source build/envsetup.sh >/dev/null 2>&1
lunch aosp_oriole-ap2a-userdebug >/dev/null 2>&1
echo "=== pixel oriole build start: $(date -u) ===" > /root/bsPixel.log
m ${JOBS:--j8} >> /root/bsPixel.log 2>&1
echo "exit-$?" >> /root/bsPixel.log
