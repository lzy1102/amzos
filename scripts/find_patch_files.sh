#!/bin/bash
cd /root/aosp
echo "=== SettingsProvider ==="
find . -name "SettingsProvider.java" -not -path "*/aosp-spoof/*" 2>/dev/null | head -5
echo "=== PhoneInterfaceManager ==="
find . -name "PhoneInterfaceManager.java" -not -path "*/aosp-spoof/*" 2>/dev/null | head -5
echo "=== WifiInfo ==="
find . -name "WifiInfo.java" -not -path "*/aosp-spoof/*" 2>/dev/null | head -5
echo "=== BluetoothAdapter ==="
find . -name "BluetoothAdapter.java" -not -path "*/aosp-spoof/*" 2>/dev/null | head -5
echo "=== SurfaceFlinger 相关 ==="
find frameworks/native/services/surfaceflinger -name "*.cpp" 2>/dev/null | head -10
echo "=== Build.java (Patch 04) ==="
find . -name "Build.java" -path "*/os/*" -not -path "*/aosp-spoof/*" 2>/dev/null | head -5
