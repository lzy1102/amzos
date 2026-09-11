#!/bin/bash
# AOSP build on NVMe out/ - detached from session to survive SSH drops
cd /root/aosp
source build/envsetup.sh
lunch aosp_x86_64-ap2a-userdebug
export ALLOW_MISSING_DEPENDENCIES=true
export DISABLE_DEXPREOPT_CHECK=true
# 15GB RAM + swap: -j8 safer than -j12 to avoid OOM thrash
WITH_DEXPREOPT=false m -j8
echo "BUILD_EXIT_CODE=$?"
