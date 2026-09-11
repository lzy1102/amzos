#!/bin/bash
cd /root/aosp
source build/envsetup.sh
echo "=== Try aosp_x86_64-eng ==="
lunch aosp_x86_64-eng 2>&1 | tail -15
