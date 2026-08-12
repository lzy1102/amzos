#!/bin/bash
cd /root/aosp
echo "=== system_properties.cpp Read 函数 ==="
grep -n "Read\|__system_property_get\|Get" bionic/libc/system_properties/system_properties.cpp | head -20
echo "=== system_properties.cpp 250-310 ==="
sed -n '250,310p' bionic/libc/system_properties/system_properties.cpp
echo "=== Connectivity wifi 搜索 ==="
find packages/modules/Connectivity -name "*.java" -path "*wifi*" 2>/dev/null | grep -i "wifi" | head -20
echo "=== Connectivity bluetooth 搜索 ==="
find packages/modules/Connectivity -name "*.java" 2>/dev/null | head -20
