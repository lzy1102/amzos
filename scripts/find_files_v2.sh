#!/bin/bash
cd /root/aosp
echo "=== WifiInfo 实际位置 ==="
find . -name "WifiInfo.java" -not -path "*/aosp-spoof/*" 2>/dev/null
echo "=== BluetoothAdapter 实际位置 ==="
find . -name "BluetoothAdapter.java" -not -path "*/aosp-spoof/*" 2>/dev/null
echo "=== wifi module 路径 ==="
find . -type d -name "wifi" -path "*/frameworks/*" 2>/dev/null | head -10
echo "=== bluetooth module 路径 ==="
find . -type d -name "bluetooth" -path "*/frameworks/*" 2>/dev/null | head -10
echo "=== Build.java MODEL 字段 ==="
grep -n "MODEL = " frameworks/base/core/java/android/os/Build.java | head -5
echo "=== Build.java getSerial ==="
grep -n "getSerial\|ro.serialno" frameworks/base/core/java/android/os/Build.java | head -10
echo "=== SurfaceFlinger Layer secure ==="
grep -rn "setSecure\|isSecure\|eSecure" frameworks/native/services/surfaceflinger/Layer.cpp 2>/dev/null | head -10
echo "=== SurfaceFlinger BufferStateLayer ==="
grep -rn "setSecure\|isSecure\|eSecure" frameworks/native/services/surfaceflinger/BufferStateLayer.cpp 2>/dev/null | head -10
echo "=== SurfaceFlinger secure 全局搜索 ==="
grep -rln "secure" frameworks/native/services/surfaceflinger/*.cpp 2>/dev/null | head -10
echo "=== bionic system_properties 锚点 ==="
grep -n "return strlen" bionic/libc/system_properties/system_properties.cpp 2>/dev/null | head -5
