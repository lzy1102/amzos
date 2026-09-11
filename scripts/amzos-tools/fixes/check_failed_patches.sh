#!/bin/bash
echo "=== 检查失败patch的文件 ==="
FILES=(
    "frameworks/base/core/java/android/os/Build.java"
    "frameworks/base/services/core/java/com/android/providers/settings/SettingsProvider.java"
    "frameworks/opt/telephony/src/java/com/android/internal/telephony/PhoneInterfaceManager.java"
    "frameworks/base/wifi/java/android/net/wifi/WifiInfo.java"
    "frameworks/base/core/java/android/bluetooth/BluetoothAdapter.java"
    "frameworks/base/services/core/java/com/android/server/SettingsManagerService.java"
    "frameworks/base/services/core/java/com/android/server/SystemConfigManager.java"
)
for f in "${FILES[@]}"; do
    if [ -f "/root/aosp/$f" ]; then
        echo "  ✓ $f"
    else
        # 尝试find
        found=$(find /root/aosp -name "$(basename $f)" -type f 2>/dev/null | head -3)
        if [ -n "$found" ]; then
            echo "  ~ $f 不在预期位置，找到:"
            echo "$found" | sed 's/^/      /'
        else
            echo "  ✗ $f 缺失"
        fi
    fi
done

echo ""
echo "=== Build.java MODEL 定义 ==="
grep -n "MODEL" /root/aosp/frameworks/base/core/java/android/os/Build.java 2>/dev/null | head -5

echo ""
echo "=== SettingsProvider 搜索 ==="
find /root/aosp/frameworks -name "SettingsProvider.java" -type f 2>/dev/null | head -3

echo ""
echo "=== PhoneInterfaceManager 搜索 ==="
find /root/aosp/frameworks -name "PhoneInterfaceManager.java" -type f 2>/dev/null | head -3

echo ""
echo "=== WifiInfo 搜索 ==="
find /root/aosp/frameworks -name "WifiInfo.java" -type f 2>/dev/null | head -3

echo ""
echo "=== BluetoothAdapter 搜索 ==="
find /root/aosp/frameworks -name "BluetoothAdapter.java" -type f 2>/dev/null | head -3
