#!/bin/bash
cd /root/aosp
echo "=== 全局 WifiInfo ==="
find . -name "WifiInfo.java" 2>/dev/null | grep -v aosp-spoof
echo "=== 全局 BluetoothAdapter ==="
find . -name "BluetoothAdapter.java" 2>/dev/null | grep -v aosp-spoof
echo "=== packages/modules 结构 ==="
ls packages/modules/ 2>/dev/null
echo "=== wifi module 搜索 ==="
find packages/modules -name "WifiInfo*" 2>/dev/null
find packages/modules -name "BluetoothAdapter*" 2>/dev/null
echo "=== Build.java 完整字段 ==="
sed -n '130,170p' frameworks/base/core/java/android/os/Build.java
echo "=== Build.java getSerial 完整 ==="
sed -n '255,275p' frameworks/base/core/java/android/os/Build.java
echo "=== bionic system_properties 完整文件 ==="
ls bionic/libc/system-properties/ 2>/dev/null
ls bionic/libc/system_properties/ 2>/dev/null
echo "=== system_properties 实际内容 ==="
grep -n "return\|__system_property_get" bionic/libc/system-properties/system_properties.cpp 2>/dev/null | head -20
grep -n "return\|__system_property_get" bionic/libc/system_properties/system_properties.cpp 2>/dev/null | head -20
