#!/bin/bash
cd /root/aosp
echo "=== Connectivity 模块 ==="
ls packages/modules/Connectivity/ 2>/dev/null
echo "=== WifiInfo 全局搜索(含class) ==="
grep -rln "class WifiInfo" --include="*.java" . 2>/dev/null | grep -v aosp-spoof | head -5
echo "=== BluetoothAdapter 全局搜索(含class) ==="
grep -rln "class BluetoothAdapter" --include="*.java" . 2>/dev/null | grep -v aosp-spoof | head -5
echo "=== Build.java getString 方法 ==="
grep -n "private static String getString\|static String getString" frameworks/base/core/java/android/os/Build.java | head -5
echo "=== Build.java 所有字段=getString ==="
grep -n '= getString(' frameworks/base/core/java/android/os/Build.java | head -20
echo "=== system_properties.cpp (中划线) ==="
ls bionic/libc/system-properties/system_properties.cpp 2>/dev/null
grep -n "__system_property_get\|return strlen\|int.*get" bionic/libc/system-properties/system_properties.cpp 2>/dev/null | head -10
echo "=== prop_spoof.cpp 是否存在 ==="
ls -la bionic/libc/system-properties/prop_spoof.cpp 2>/dev/null
echo "=== Layer.cpp isSecure 方法 ==="
sed -n '755,770p' frameworks/native/services/surfaceflinger/Layer.cpp
