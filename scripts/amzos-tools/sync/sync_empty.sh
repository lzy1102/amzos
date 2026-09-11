#!/bin/bash
cd /root/aosp
export PATH=/root/bin:/usr/bin:/bin:/usr/local/bin:$PATH

echo "[$(date '+%Y-%m-%d %H:%M:%S')] Waiting for sync_others.sh to finish..." >> /root/sync_empty.log

# Wait for sync_others.sh to finish
while pgrep -f "sync_others.sh" > /dev/null 2>&1; do
    sleep 60
done

echo "[$(date '+%Y-%m-%d %H:%M:%S')] sync_others.sh finished, starting empty repos sync" >> /root/sync_empty.log

repo sync -c --no-tags --no-clone-bundle -j1 \
  external/cronet \
  external/dagger2 \
  external/glide \
  external/grpc-grpc \
  external/horologist \
  external/linux-kselftest \
  external/mtpd \
  external/ppp \
  external/python/cffi \
  external/python/cryptography \
  external/python/google-api-python-client \
  external/rust/autocxx \
  external/rust/crates/ini \
  external/rust/crates/json5 \
  external/rust/crates/openmls \
  external/rust/crates/openmls_traits \
  external/rust/crates/ron \
  external/rust/crates/tls_codec \
  external/rust/crates/tls_codec_derive \
  external/strace \
  external/subsampling-scale-image-view \
  external/toolchain-utils \
  external/trusty/arm-trusted-firmware \
  frameworks/layoutlib \
  hardware/google/trusty \
  kernel/prebuilts/5.10/x86_64 \
  kernel/prebuilts/5.15/x86_64 \
  kernel/prebuilts/6.1/x86_64 \
  kernel/prebuilts/common-modules/virtual-device/5.15/x86-64 \
  kernel/prebuilts/common-modules/virtual-device/6.6/x86-64 \
  packages/apps/Settings \
  packages/modules/AdServices \
  packages/modules/ArtPrebuilt \
  packages/modules/Bluetooth \
  packages/modules/Cronet \
  packages/modules/NetworkPermissionConfig \
  packages/modules/TestModule \
  packages/wallpapers/ImageWallpaper \
  prebuilts/bazel/linux-x86_64 \
  prebuilts/bundletool \
  prebuilts/clang-tools \
  prebuilts/jdk/jdk11 \
  prebuilts/jdk/jdk21 \
  prebuilts/jdk/jdk8 \
  prebuilts/jdk/jdk9 \
  prebuilts/module_sdk/CrashRecovery \
  prebuilts/module_sdk/Profiling \
  prebuilts/module_sdk/art \
  prebuilts/module_sdk/conscrypt \
  system/extras \
  system/iorap \
  system/media \
  system/timezone \
  tools/lint_checks \
  tools/ndkports \
  trusty/interfaces \
  >> /root/sync_empty.log 2>&1

echo "[$(date '+%Y-%m-%d %H:%M:%S')] Done syncing empty repos" >> /root/sync_empty.log
