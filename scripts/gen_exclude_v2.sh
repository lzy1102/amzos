#!/bin/bash
# 动态生成排除列表，只排除manifest中实际存在的项目
cd /root/aosp

# 获取manifest中所有项目名
manifest_projects=$(grep '<project' .repo/manifests/default.xml | sed 's/.*name="\([^"]*\)".*/\1/' | sort)

# 要排除的项目列表（按路径模式）
EXCLUDE_PATTERNS="
device/amlogic
device/google/akita
device/google/bluejay
device/google/bramble
device/google/coral
device/google/felix
device/google/lynx
device/google/pantah
device/google/raviole
device/google/redbull
device/google/redfin
device/google/shusky
device/google/tangorpro
device/google/zuma
device/google/cuttlefish
device/google/gs101
device/google/gs201
device/linaro
device/generic/arm64
device/generic/armv7-a-neon
device/generic/uml
platform/cts
platform/test
platform/kernel/tests
platform/trusty
platform/sdk
platform/pdk
platform/platform_testing
platform/prebuilts/abi-dumps
platform/prebuilts/android-emulator
platform/prebuilts/asuite
platform/prebuilts/bazel/darwin
platform/prebuilts/checkcolor
platform/prebuilts/checkstyle
platform/prebuilts/clang-tools
platform/prebuilts/cmdline-tools
platform/prebuilts/devtools
platform/prebuilts/gradle-plugin
platform/prebuilts/ktlint
platform/prebuilts/manifest-merger
platform/prebuilts/maven_repo
platform/prebuilts/qemu-kernel
platform/prebuilts/r8
platform/prebuilts/runtime
platform/prebuilts/rust
platform/prebuilts/tools
platform/external/deqp
platform/external/chromium-webview
platform/external/clang
platform/external/compiler-rt
platform/external/robolectric
platform/external/tensorflow
platform/external/skia
platform/external/webrtc
platform/external/perfetto
platform/external/mesa3d
platform/external/crosvm
platform/external/exoplayer
platform/external/angle
platform/external/AFLplusplus
platform/external/ImageMagick
platform/external/ltp
platform/external/llvm-libc
platform/external/nist-pkits
platform/external/google-breakpad
platform/external/google-fonts
platform/external/noto-fonts
platform/external/naver-fonts
platform/external/hyphenation-patterns
platform/external/unicode
platform/external/timezone-boundary-builder
platform/packages/apps/Car
platform/packages/apps/TV
platform/packages/apps/Tv
platform/packages/apps/SystemUIGo
platform/packages/apps/UniversalMediaPlayer
platform/packages/apps/Protips
platform/packages/apps/SpareParts
platform/packages/apps/Gallery
platform/packages/apps/Music
platform/packages/apps/BasicSmsReceiver
platform/packages/apps/Browser2
platform/packages/apps/HTMLViewer
platform/packages/apps/Tag
platform/packages/apps/Calendar
platform/packages/apps/Camera2
platform/packages/apps/DeskClock
platform/packages/apps/Dialer
platform/packages/apps/DocumentsUI
platform/packages/apps/EmergencyInfo
platform/packages/apps/Messaging
platform/packages/apps/Nfc
platform/packages/apps/OnDeviceAppPrediction
platform/packages/apps/SampleLocationAttribution
platform/packages/apps/SecureElement
platform/packages/apps/SettingsIntelligence
platform/packages/apps/Stk
platform/packages/apps/StorageManager
platform/packages/apps/QuickAccessWallet
platform/packages/apps/SafetyRegulatoryInfo
platform/packages/apps/ManagedProvisioning
platform/packages/apps/CarrierConfig
platform/packages/apps/Contacts
platform/packages/apps/KeyChain
platform/packages/apps/ImsServiceEntitlement
platform/packages/apps/Provision
platform/packages/apps/PhoneCommon
platform/packages/providers
platform/packages/services/AlternativeNetworkAccess
platform/packages/services/BuiltInPrintService
platform/packages/services/Car
platform/packages/services/DeviceAsWebcam
platform/packages/services/Mms
platform/packages/services/Mtp
platform/packages/services/Telecomm
platform/packages/screensavers
platform/packages/wallpapers
platform/packages/inputmethods
platform/tools
"

# 生成exclude.xml
echo '<?xml version="1.0" encoding="UTF-8"?>' > .repo/local_manifests/exclude.xml
echo '<manifest>' >> .repo/local_manifests/exclude.xml

count=0
for proj in $manifest_projects; do
    for pattern in $EXCLUDE_PATTERNS; do
        if echo "$proj" | grep -q "^$pattern"; then
            # 检查是否在KEEP列表中
            keep=false
            for keep_pattern in "platform/tools/ndk" "platform/prebuilts/jdk" "platform/prebuilts/build-tools" "platform/prebuilts/clang" "platform/prebuilts/cmake" "platform/prebuilts/go" "platform/prebuilts/python" "platform/prebuilts/sdk"; do
                if echo "$proj" | grep -q "^$keep_pattern"; then
                    keep=true
                    break
                fi
            done
            if [ "$keep" = "false" ]; then
                echo "  <remove-project name=\"$proj\" />" >> .repo/local_manifests/exclude.xml
                count=$((count+1))
                break
            fi
        fi
    done
done

echo '</manifest>' >> .repo/local_manifests/exclude.xml

echo "排除项目数: $count"
echo "exclude.xml 已生成"
