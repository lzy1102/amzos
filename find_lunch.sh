#!/bin/bash
cd /root/aosp
source build/envsetup.sh
echo "=== Available lunch combos (x86_64) ==="
lunch --print-all 2>&1 | grep x86_64 | head -20
echo "=== Done ==="
