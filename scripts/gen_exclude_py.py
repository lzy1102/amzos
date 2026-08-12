#!/usr/bin/env python3
"""动态生成排除列表，只排除manifest中实际存在的项目"""
import xml.etree.ElementTree as ET
import os

AOSP = "/root/aosp"

# 解析manifest获取所有项目名
manifest_path = os.path.join(AOSP, ".repo/manifests/default.xml")
tree = ET.parse(manifest_path)
root = tree.getroot()
manifest_projects = set()
for p in root.findall('.//project'):
    manifest_projects.add(p.get('name'))

print(f"Manifest中有 {len(manifest_projects)} 个项目")

# 要排除的路径模式
EXCLUDE_PATTERNS = [
    "device/amlogic/",
    "device/google/akita", "device/google/bluejay", "device/google/bramble",
    "device/google/coral", "device/google/felix", "device/google/lynx",
    "device/google/pantah", "device/google/raviole", "device/google/redbull",
    "device/google/redfin", "device/google/shusky", "device/google/tangorpro",
    "device/google/zuma", "device/google/cuttlefish", "device/google/gs101",
    "device/google/gs201",
    "device/linaro/",
    "device/generic/arm64", "device/generic/armv7-a-neon", "device/generic/uml",
    "platform/cts", "platform/test/", "platform/kernel/tests",
    "platform/trusty/",
    "platform/sdk", "platform/pdk", "platform/platform_testing",
    "platform/prebuilts/abi-dumps", "platform/prebuilts/android-emulator",
    "platform/prebuilts/asuite", "platform/prebuilts/bazel/darwin",
    "platform/prebuilts/checkcolor", "platform/prebuilts/checkstyle",
    "platform/prebuilts/clang-tools", "platform/prebuilts/cmdline-tools",
    "platform/prebuilts/devtools", "platform/prebuilts/gradle-plugin",
    "platform/prebuilts/ktlint", "platform/prebuilts/manifest-merger",
    "platform/prebuilts/maven_repo", "platform/prebuilts/qemu-kernel",
    "platform/prebuilts/r8", "platform/prebuilts/runtime",
    "platform/prebuilts/rust", "platform/prebuilts/tools",
    "platform/external/deqp", "platform/external/chromium-webview",
    "platform/external/clang", "platform/external/compiler-rt",
    "platform/external/robolectric", "platform/external/tensorflow",
    "platform/external/skia", "platform/external/webrtc",
    "platform/external/perfetto", "platform/external/mesa3d",
    "platform/external/crosvm", "platform/external/exoplayer",
    "platform/external/angle", "platform/external/AFLplusplus",
    "platform/external/ImageMagick", "platform/external/ltp",
    "platform/external/llvm-libc", "platform/external/nist-pkits",
    "platform/external/google-breakpad", "platform/external/google-fonts/",
    "platform/external/noto-fonts", "platform/external/naver-fonts",
    "platform/external/hyphenation-patterns", "platform/external/unicode",
    "platform/external/timezone-boundary-builder",
    "platform/packages/apps/Car/", "platform/packages/apps/TV",
    "platform/packages/apps/Tv", "platform/packages/apps/SystemUIGo",
    "platform/packages/apps/UniversalMediaPlayer", "platform/packages/apps/Protips",
    "platform/packages/apps/SpareParts", "platform/packages/apps/Gallery",
    "platform/packages/apps/Music", "platform/packages/apps/BasicSmsReceiver",
    "platform/packages/apps/Browser2", "platform/packages/apps/HTMLViewer",
    "platform/packages/apps/Tag", "platform/packages/apps/Calendar",
    "platform/packages/apps/Camera2", "platform/packages/apps/DeskClock",
    "platform/packages/apps/Dialer", "platform/packages/apps/DocumentsUI",
    "platform/packages/apps/EmergencyInfo", "platform/packages/apps/Messaging",
    "platform/packages/apps/Nfc", "platform/packages/apps/OnDeviceAppPrediction",
    "platform/packages/apps/SampleLocationAttribution", "platform/packages/apps/SecureElement",
    "platform/packages/apps/SettingsIntelligence", "platform/packages/apps/Stk",
    "platform/packages/apps/StorageManager", "platform/packages/apps/QuickAccessWallet",
    "platform/packages/apps/SafetyRegulatoryInfo", "platform/packages/apps/ManagedProvisioning",
    "platform/packages/apps/CarrierConfig", "platform/packages/apps/Contacts",
    "platform/packages/apps/KeyChain", "platform/packages/apps/ImsServiceEntitlement",
    "platform/packages/apps/Provision", "platform/packages/apps/PhoneCommon",
    "platform/packages/providers/", "platform/packages/screensavers/",
    "platform/packages/wallpapers/", "platform/packages/inputmethods/",
    "platform/packages/services/AlternativeNetworkAccess",
    "platform/packages/services/BuiltInPrintService", "platform/packages/services/Car",
    "platform/packages/services/DeviceAsWebcam", "platform/packages/services/Mms",
    "platform/packages/services/Mtp", "platform/packages/services/Telecomm",
    "platform/tools/aadevtools", "platform/tools/acloud", "platform/tools/apifinder",
    "platform/tools/apksig", "platform/tools/apkzlib", "platform/tools/carrier_settings",
    "platform/tools/content_addressed_storage", "platform/tools/currysrc",
    "platform/tools/deviceinfra", "platform/tools/dexter", "platform/tools/doc_generation",
    "platform/tools/external/", "platform/tools/external_updater",
    "platform/tools/lint_checks", "platform/tools/loganalysis", "platform/tools/metalava",
    "platform/tools/ndkports", "platform/tools/netsim", "platform/tools/platform-compat",
    "platform/tools/repohooks", "platform/tools/rr_prebuilt", "platform/tools/security",
    "platform/tools/test/", "platform/tools/treble", "platform/tools/trebuchet",
]

# KEEP模式（即使匹配排除模式也保留）
KEEP_PATTERNS = [
    "platform/tools/ndk",
    "platform/prebuilts/jdk",
    "platform/prebuilts/build-tools",
    "platform/prebuilts/clang",
    "platform/prebuilts/cmake",
    "platform/prebuilts/go",
    "platform/prebuilts/python",
    "platform/prebuilts/sdk",
    "platform/prebuilts/misc",
    "platform/prebuilts/gcc",
    "platform/prebuilts/vndk",
    "platform/prebuilts/libs",
    "platform/prebuilts/sysroot",
]

def should_exclude(proj_name):
    """判断项目是否应该排除"""
    # 先检查KEEP
    for keep in KEEP_PATTERNS:
        if proj_name.startswith(keep):
            return False
    # 再检查EXCLUDE
    for exc in EXCLUDE_PATTERNS:
        if proj_name.startswith(exc):
            return True
    return False

# 生成exclude.xml
exclude_file = os.path.join(AOSP, ".repo/local_manifests/exclude.xml")
with open(exclude_file, 'w') as f:
    f.write('<?xml version="1.0" encoding="UTF-8"?>\n')
    f.write('<manifest>\n')
    count = 0
    for proj in sorted(manifest_projects):
        if should_exclude(proj):
            f.write(f'  <remove-project name="{proj}" />\n')
            count += 1
    f.write('</manifest>\n')

print(f"已排除 {count} 个项目")
print(f"剩余 {len(manifest_projects) - count} 个项目需要同步")
