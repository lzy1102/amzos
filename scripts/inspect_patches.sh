#!/bin/bash
echo "=== apply_patches.py 行数 ==="
wc -l /root/aosp-spoof/scripts/apply_patches.py
echo "=== patch 函数列表 ==="
grep -n "def patch_" /root/aosp-spoof/scripts/apply_patches.py
echo "=== WifiInfo 搜索 ==="
find /root/aosp -name "WifiInfo.java" -not -path "*/aosp-spoof/*" 2>/dev/null
echo "=== BluetoothAdapter 搜索 ==="
find /root/aosp -name "BluetoothAdapter.java" -not -path "*/aosp-spoof/*" 2>/dev/null
echo "=== wifi framework 路径 ==="
find /root/aosp/frameworks -name "*.java" -path "*wifi*" 2>/dev/null | head -10
