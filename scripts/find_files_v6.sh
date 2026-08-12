#!/bin/bash
cd /root/aosp
echo "=== bionic/libc 结构 ==="
ls bionic/libc/ 2>/dev/null | head -30
echo "=== bionic system_properties 目录搜索 ==="
find bionic -type d -name "*system_prop*" 2>/dev/null
find bionic -name "system_properties.cpp" 2>/dev/null
echo "=== bionic prop_spoof ==="
find bionic -name "prop_spoof*" 2>/dev/null
echo "=== packages/modules/Connectivity/framework wifi ==="
find packages/modules/Connectivity -name "WifiInfo*" 2>/dev/null
find packages/modules/Connectivity -name "WifiInfo.java" 2>/dev/null
echo "=== 全局 WifiInfo.java 深度搜索 ==="
find . -name "WifiInfo.java" 2>/dev/null | head -10
echo "=== 全局 BluetoothAdapter.java 深度搜索 ==="
find . -name "BluetoothAdapter.java" 2>/dev/null | head -10
echo "=== packages/modules 下 bluetooth ==="
find packages/modules -path "*bluetooth*" -name "*.java" 2>/dev/null | head -5
ls packages/modules/ 2>/dev/null
