#!/bin/bash
# 更新排除列表，添加大型无用仓库
cd /root/aosp

EXCLUDE_FILE=".repo/local_manifests/exclude.xml"

cat > "$EXCLUDE_FILE" << 'XML'
<?xml version="1.0" encoding="UTF-8"?>
<manifest>
  <!-- === 设备相关（模拟器不需要） === -->
  <remove-project name="device/amlogic/yukawa" />
  <remove-project name="device/amlogic/yukawa-kernel" />
  <remove-project name="device/generic/arm64" />
  <remove-project name="device/generic/armv7-a-neon" />
  <remove-project name="device/generic/uml" />
  <remove-project name="device/google/akita" />
  <remove-project name="device/google/akita-sepolicy" />
  <remove-project name="device/google/akita-kernel" />
  <remove-project name="device/google/bluejay" />
  <remove-project name="device/google/bluejay-sepolicy" />
  <remove-project name="device/google/bluejay-kernel" />
  <remove-project name="device/google/bramble" />
  <remove-project name="device/google/bramble-sepolicy" />
  <remove-project name="device/google/coral" />
  <remove-project name="device/google/coral-kernel" />
  <remove-project name="device/google/coral-sepolicy" />
  <remove-project name="device/google/felix" />
  <remove-project name="device/google/felix-sepolicy" />
  <remove-project name="device/google/felix-kernel" />
  <remove-project name="device/google/lynx" />
  <remove-project name="device/google/lynx-sepolicy" />
  <remove-project name="device/google/lynx-kernel" />
  <remove-project name="device/google/pantah" />
  <remove-project name="device/google/pantah-sepolicy" />
  <remove-project name="device/google/pantah-kernel" />
  <remove-project name="device/google/raviole" />
  <remove-project name="device/google/raviole-kernel" />
  <remove-project name="device/google/redbull" />
  <remove-project name="device/google/redbull-sepolicy" />
  <remove-project name="device/google/redbull-kernel" />
  <remove-project name="device/google/redfin" />
  <remove-project name="device/google/redfin-sepolicy" />
  <remove-project name="device/google/redfin-kernel" />
  <remove-project name="device/google/shusky" />
  <remove-project name="device/google/shusky-kernel" />
  <remove-project name="device/google/shusky-sepolicy" />
  <remove-project name="device/google/tangorpro" />
  <remove-project name="device/google/tangorpro-kernel" />
  <remove-project name="device/google/tangorpro-sepolicy" />
  <remove-project name="device/google/zuma" />
  <remove-project name="device/google/zuma-sepolicy" />
  <remove-project name="device/google/cuttlefish_prebuilts" />
  <remove-project name="device/google/cuttlefish_vmm" />
  <remove-project name="device/google/gs101" />
  <remove-project name="device/google/gs201" />
  <remove-project name="device/google/zuma" />
  <remove-project name="device/linaro/dragonboard" />
  <remove-project name="device/linaro/dragonboard-kernel" />
  <remove-project name="device/linaro/hikey" />
  <remove-project name="device/linaro/hikey-kernel" />
  <remove-project name="device/linaro/poplar" />
  <remove-project name="device/linaro/poplar-kernel" />

  <!-- === CTS 和测试 === -->
  <remove-project name="platform/cts" />
  <remove-project name="platform/test" />
  <remove-project name="platform/test/catbox" />
  <remove-project name="platform/test/cts-root" />
  <remove-project name="platform/test/dittosuite" />
  <remove-project name="platform/test/framework" />
  <remove-project name="platform/test/mlts/benchmark" />
  <remove-project name="platform/test/mlts/models" />
  <remove-project name="platform/test/mts" />
  <remove-project name="platform/test/robolectric-extensions" />
  <remove-project name="platform/test/suite_harness" />
  <remove-project name="platform/test/vts" />
  <remove-project name="platform/test/vts-testcase/hal" />
  <remove-project name="platform/test/vts-testcase/hal-trace" />
  <remove-project name="platform/test/vts-testcase/kernel" />
  <remove-project name="platform/test/vts-testcase/nbu" />
  <remove-project name="platform/test/vts-testcase/performance" />
  <remove-project name="platform/test/vts-testcase/security" />
  <remove-project name="platform/test/vts-testcase/vndk" />
  <remove-project name="platform/kernel/tests" />

  <!-- === Trusty === -->
  <remove-project name="platform/trusty/device/arm/generic-arm64" />
  <remove-project name="platform/trusty/device/arm/vexpress-a15" />
  <remove-project name="platform/trusty/device/nxp/imx7d" />
  <remove-project name="platform/trusty/device/x86/generic-x86_64" />
  <remove-project name="platform/trusty/hardware/nxp" />
  <remove-project name="platform/trusty/host/common" />
  <remove-project name="platform/trusty/interfaces" />
  <remove-project name="platform/trusty/kernel" />
  <remove-project name="platform/trusty/user/app/avb" />
  <remove-project name="platform/trusty/user/app/cast-auth" />
  <remove-project name="platform/trusty/user/app/confirmationui" />
  <remove-project name="platform/trusty/user/app/gatekeeper" />
  <remove-project name="platform/trusty/user/app/keymaster" />
  <remove-project name="platform/trusty/user/app/keymint" />
  <remove-project name="platform/trusty/user/app/sample" />
  <remove-project name="platform/trusty/user/app/secretkeeper" />
  <remove-project name="platform/trusty/user/app/storage" />
  <remove-project name="platform/trusty/user/base" />
  <remove-project name="platform/trusty/vendor/google/aosp" />

  <!-- === SDK 和开发工具（编译不需要） === -->
  <remove-project name="platform/sdk" />
  <remove-project name="platform/pdk" />
  <remove-project name="platform/platform_testing" />

  <!-- === 大型 prebuilts（非必要） === -->
  <remove-project name="platform/prebuilts/abi-dumps/ndk" />
  <remove-project name="platform/prebuilts/abi-dumps/platform" />
  <remove-project name="platform/prebuilts/abi-dumps/vndk" />
  <remove-project name="platform/prebuilts/android-emulator" />
  <remove-project name="platform/prebuilts/asuite" />
  <remove-project name="platform/prebuilts/bazel/darwin-x86_64" />
  <remove-project name="platform/prebuilts/checkcolor" />
  <remove-project name="platform/prebuilts/checkstyle" />
  <remove-project name="platform/prebuilts/clang-tools" />
  <remove-project name="platform/prebuilts/cmdline-tools" />
  <remove-project name="platform/prebuilts/devtools" />
  <remove-project name="platform/prebuilts/gradle-plugin" />
  <remove-project name="platform/prebuilts/ktlint" />
  <remove-project name="platform/prebuilts/manifest-merger" />
  <remove-project name="platform/prebuilts/maven_repo/bumptech" />
  <remove-project name="platform/prebuilts/qemu-kernel" />
  <remove-project name="platform/prebuilts/r8" />
  <remove-project name="platform/prebuilts/runtime" />
  <remove-project name="platform/prebuilts/rust" />
  <remove-project name="platform/prebuilts/tools" />

  <!-- === 不需要的 external 仓库（大型） === -->
  <remove-project name="platform/external/deqp" />
  <remove-project name="platform/external/deqp-deps/SPIRV-Tools" />
  <remove-project name="platform/external/deqp-deps/amber" />
  <remove-project name="platform/external/chromium-webview" />
  <remove-project name="platform/external/clang" />
  <remove-project name="platform/external/compiler-rt" />
  <remove-project name="platform/external/robolectric" />
  <remove-project name="platform/external/tensorflow" />
  <remove-project name="platform/external/skia" />
  <remove-project name="platform/external/webrtc" />
  <remove-project name="platform/external/perfetto" />
  <remove-project name="platform/external/mesa3d" />
  <remove-project name="platform/external/crosvm" />
  <remove-project name="platform/external/exoplayer" />
  <remove-project name="platform/external/angle" />
  <remove-project name="platform/external/AFLplusplus" />
  <remove-project name="platform/external/ImageMagick" />
  <remove-project name="platform/external/ltp" />
  <remove-project name="platform/external/llvm-libc" />
  <remove-project name="platform/external/nist-pkits" />
  <remove-project name="platform/external/google-breakpad" />
  <remove-project name="platform/external/google-fonts/arbutus-slab" />
  <remove-project name="platform/external/google-fonts/arvo" />
  <remove-project name="platform/external/google-fonts/barlow" />
  <remove-project name="platform/external/google-fonts/big-shoulders-text" />
  <remove-project name="platform/external/google-fonts/carrois-gothic-sc" />
  <remove-project name="platform/external/google-fonts/coming-soon" />
  <remove-project name="platform/external/google-fonts/cutive-mono" />
  <remove-project name="platform/external/google-fonts/dancing-script" />
  <remove-project name="platform/external/google-fonts/fraunces" />
  <remove-project name="platform/external/google-fonts/karla" />
  <remove-project name="platform/external/google-fonts/lato" />
  <remove-project name="platform/external/google-fonts/lustria" />
  <remove-project name="platform/external/google-fonts/rubik" />
  <remove-project name="platform/external/google-fonts/source-sans-pro" />
  <remove-project name="platform/external/noto-fonts" />
  <remove-project name="platform/external/naver-fonts" />
  <remove-project name="platform/external/hyphenation-patterns" />
  <remove-project name="platform/external/unicode" />
  <remove-project name="platform/external/timezone-boundary-builder" />

  <!-- === 不需要的 packages/apps === -->
  <remove-project name="platform/packages/apps/Car" />
  <remove-project name="platform/packages/apps/TV" />
  <remove-project name="platform/packages/apps/TvFeedbackConsent" />
  <remove-project name="platform/packages/apps/TvSystemUI" />
  <remove-project name="platform/packages/apps/SystemUIGo" />
  <remove-project name="platform/packages/apps/UniversalMediaPlayer" />
  <remove-project name="platform/packages/apps/Protips" />
  <remove-project name="platform/packages/apps/SpareParts" />
  <remove-project name="platform/packages/apps/Gallery" />
  <remove-project name="platform/packages/apps/Gallery2" />
  <remove-project name="platform/packages/apps/Music" />
  <remove-project name="platform/packages/apps/MusicFX" />
  <remove-project name="platform/packages/apps/BasicSmsReceiver" />
  <remove-project name="platform/packages/apps/Browser2" />
  <remove-project name="platform/packages/apps/HTMLViewer" />
  <remove-project name="platform/packages/apps/Tag" />
  <remove-project name="platform/packages/apps/Calendar" />
  <remove-project name="platform/packages/apps/Camera2" />
  <remove-project name="platform/packages/apps/DeskClock" />
  <remove-project name="platform/packages/apps/Dialer" />
  <remove-project name="platform/packages/apps/DocumentsUI" />
  <remove-project name="platform/packages/apps/EmergencyInfo" />
  <remove-project name="platform/packages/apps/Messaging" />
  <remove-project name="platform/packages/apps/Nfc" />
  <remove-project name="platform/packages/apps/OnDeviceAppPrediction" />
  <remove-project name="platform/packages/apps/SampleLocationAttribution" />
  <remove-project name="platform/packages/apps/SecureElement" />
  <remove-project name="platform/packages/apps/SettingsIntelligence" />
  <remove-project name="platform/packages/apps/Stk" />
  <remove-project name="platform/packages/apps/StorageManager" />
  <remove-project name="platform/packages/apps/QuickAccessWallet" />
  <remove-project name="platform/packages/apps/SafetyRegulatoryInfo" />
  <remove-project name="platform/packages/apps/ManagedProvisioning" />
  <remove-project name="platform/packages/apps/CarrierConfig" />
  <remove-project name="platform/packages/apps/Contacts" />
  <remove-project name="platform/packages/apps/KeyChain" />
  <remove-project name="platform/packages/apps/ImsServiceEntitlement" />
  <remove-project name="platform/packages/apps/Provision" />
  <remove-project name="platform/packages/apps/PhoneCommon" />
  <remove-project name="platform/packages/apps/Test/connectivity" />

  <!-- === 不需要的 packages/providers === -->
  <remove-project name="platform/packages/providers/BlockedNumberProvider" />
  <remove-project name="platform/packages/providers/BookmarkProvider" />
  <remove-project name="platform/packages/providers/CalendarProvider" />
  <remove-project name="platform/packages/providers/CallLogProvider" />
  <remove-project name="platform/packages/providers/ContactsKeysProvider" />
  <remove-project name="platform/packages/providers/ContactsProvider" />
  <remove-project name="platform/packages/providers/DownloadProvider" />
  <remove-project name="platform/packages/providers/MediaProvider" />
  <remove-project name="platform/packages/providers/PartnerBookmarksProvider" />
  <remove-project name="platform/packages/providers/TvProvider" />
  <remove-project name="platform/packages/providers/UserDictionaryProvider" />

  <!-- === 不需要的 packages/services === -->
  <remove-project name="platform/packages/services/AlternativeNetworkAccess" />
  <remove-project name="platform/packages/services/BuiltInPrintService" />
  <remove-project name="platform/packages/services/Car" />
  <remove-project name="platform/packages/services/DeviceAsWebcam" />
  <remove-project name="platform/packages/services/Mms" />
  <remove-project name="platform/packages/services/Mtp" />
  <remove-project name="platform/packages/services/Telecomm" />

  <!-- === 不需要的 packages/screensavers 和 wallpapers === -->
  <remove-project name="platform/packages/screensavers/Basic" />
  <remove-project name="platform/packages/screensavers/PhotoTable" />
  <remove-project name="platform/packages/wallpapers/ImageWallpaper" />
  <remove-project name="platform/packages/wallpapers/LivePicker" />

  <!-- === 不需要的 packages/inputmethods === -->
  <remove-project name="platform/packages/inputmethods/LatinIME" />
  <remove-project name="platform/packages/inputmethods/LeanbackIME" />

  <!-- === 不需要的 tools === -->
  <remove-project name="platform/tools/aadevtools" />
  <remove-project name="platform/tools/acloud" />
  <remove-project name="platform/tools/apifinder" />
  <remove-project name="platform/tools/apksig" />
  <remove-project name="platform/tools/apkzlib" />
  <remove-project name="platform/tools/carrier_settings" />
  <remove-project name="platform/tools/content_addressed_storage/prebuilts" />
  <remove-project name="platform/tools/currysrc" />
  <remove-project name="platform/tools/deviceinfra/prebuilts" />
  <remove-project name="platform/tools/dexter" />
  <remove-project name="platform/tools/doc_generation" />
  <remove-project name="platform/tools/external/fat32lib" />
  <remove-project name="platform/tools/external_updater" />
  <remove-project name="platform/tools/lint_checks" />
  <remove-project name="platform/tools/loganalysis" />
  <remove-project name="platform/tools/metalava" />
  <remove-project name="platform/tools/ndkports" />
  <remove-project name="platform/tools/netsim" />
  <remove-project name="platform/tools/platform-compat" />
  <remove-project name="platform/tools/repohooks" />
  <remove-project name="platform/tools/rr_prebuilt" />
  <remove-project name="platform/tools/security" />
  <remove-project name="platform/tools/test/connectivity" />
  <remove-project name="platform/tools/test/graphicsbenchmark" />
  <remove-project name="platform/tools/test/mobly_extensions" />
  <remove-project name="platform/tools/test/mobly_snippets" />
  <remove-project name="platform/tools/test/openhst" />
  <remove-project name="platform/tools/treble" />
  <remove-project name="platform/tools/trebuchet" />
</manifest>
XML

echo "exclude.xml 已更新"
echo "排除项目数: $(grep 'remove-project' "$EXCLUDE_FILE" | wc -l)"
