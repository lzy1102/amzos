#!/bin/bash
cd /root/aosp
echo "=== frameworks/base/wifi 结构 ==="
find frameworks/base/wifi -name "*.java" 2>/dev/null | head -20
echo "=== WifiInfo 在 wifi 目录 ==="
find frameworks/base/wifi -name "WifiInfo*" 2>/dev/null
echo "=== 全局 .wifi. 路径 WifiInfo ==="
find . -path "*wifi*" -name "WifiInfo.java" 2>/dev/null | head -10
echo "=== frameworks/base 下 bluetooth ==="
find frameworks/base -path "*bluetooth*" -name "*.java" 2>/dev/null | head -10
echo "=== bionic system-properties 文件确认 ==="
ls -la bionic/libc/system-properties/system_properties.cpp 2>&1
echo "=== system_properties.cpp 头部 ==="
head -50 bionic/libc/system-properties/system_properties.cpp 2>/dev/null
echo "=== system_properties.cpp 的 get 函数 ==="
grep -n "Get\|get\|return" bionic/libc/system-properties/system_properties.cpp 2>/dev/null | head -20
echo "=== SettingsProvider 正确路径 ==="
ls frameworks/base/packages/SettingsProvider/src/com/android/providers/settings/SettingsProvider.java 2>&1
echo "=== PhoneInterfaceManager 正确路径 ==="
ls packages/services/Telephony/src/com/android/phone/PhoneInterfaceManager.java 2>&1
