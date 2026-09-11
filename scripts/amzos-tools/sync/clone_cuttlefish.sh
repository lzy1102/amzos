#!/bin/bash
for i in 1 2 3 4 5; do
  git clone --depth=1 --branch=android-14.0.0_r73 https://mirrors.tuna.tsinghua.edu.cn/git/AOSP/device/google/cuttlefish.git /root/aosp/device/google/cuttlefish && { echo CLONE-OK; exit 0; }
  sleep 30
done
echo CLONE-FAIL
exit 1
