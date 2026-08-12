#!/bin/bash
cd /root/aosp
echo "=== system_properties.cpp 实际内容（关键部分）==="
grep -n "return\|__system_property_get\|strlen" bionic/libc/system_properties/system_properties.cpp 2>/dev/null | head -30
echo "=== system_properties.cpp 前80行 ==="
head -80 bionic/libc/system_properties/system_properties.cpp 2>/dev/null
echo "=== prop_spoof.cpp 内容（前30行）==="
head -30 bionic/libc/system_properties/prop_spoof.cpp 2>/dev/null
echo "=== Android.bp 是否已包含 prop_spoof ==="
grep -n "prop_spoof" bionic/libc/system_properties/Android.bp 2>/dev/null
echo "=== frameworks/opt/net/wifi 是否存在 ==="
ls frameworks/opt/net/wifi/ 2>&1 | head -5
echo "=== SurfaceFlinger Layer.cpp setSecure 搜索 ==="
grep -n "setSecure\|eLayerSecure\|eSecure" frameworks/native/services/surfaceflinger/Layer.cpp 2>/dev/null | head -10
