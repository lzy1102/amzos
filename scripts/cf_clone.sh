#!/bin/bash
cd /root/aosp/device/google
rm -rf cuttlefish
git clone --depth 1 --branch android-14.0.0_r73 https://android.googlesource.com/device/google/cuttlefish 2>&1
echo "exit-$?"
