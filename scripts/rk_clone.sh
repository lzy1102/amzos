#!/bin/bash
cd /root/aosp/device/google
rm -rf raviole-kernel
git clone --depth 1 --branch android-14.0.0_r73 https://android.googlesource.com/device/google/raviole-kernel 2>&1 | tail -3
echo "exit-$?"
ls raviole-kernel/vendor_boot.modules.load 2>&1
