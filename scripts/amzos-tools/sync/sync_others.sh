#!/bin/bash
cd /root/aosp
export PATH=/root/bin:/usr/bin:/bin:/usr/local/bin:$PATH
echo "[$(date '+%Y-%m-%d %H:%M:%S')] Starting sync of non-chromium-webview repos" >> /root/sync_others.log
repo sync -c --no-tags --no-clone-bundle -j1 \
  external/fmtlib \
  external/google-breakpad \
  external/webrtc \
  packages/apps/Dialer \
  packages/apps/TV \
  packages/inputmethods/LatinIME \
  packages/services/Telecomm \
  prebuilts/android-emulator \
  prebuilts/asuite \
  prebuilts/bazel/darwin-x86_64 \
  prebuilts/checkstyle \
  prebuilts/cmdline-tools \
  prebuilts/gradle-plugin \
  prebuilts/ktlint \
  prebuilts/qemu-kernel \
  prebuilts/runtime \
  prebuilts/rust \
  prebuilts/tools \
  >> /root/sync_others.log 2>&1
echo "[$(date '+%Y-%m-%d %H:%M:%S')] Done" >> /root/sync_others.log
