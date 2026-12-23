#!/bin/bash
cd /root/aosp
export OUT_DIR=/root/out-pixel
export ALLOW_MISSING_DEPENDENCIES=true DISABLE_DEXPREOPT_CHECK=true WITH_DEXPREOPT=false SELINUX_IGNORE_NEVERALLOWS=true
source build/envsetup.sh >/dev/null 2>&1
lunch aosp_raven-ap2a-userdebug >/dev/null 2>&1
echo "=== pixel raven build start: $(date -u) ===" > /root/bsRaven.log
m ${JOBS:--j8} >> /root/bsRaven.log 2>&1
echo "exit-$?" >> /root/bsRaven.log
