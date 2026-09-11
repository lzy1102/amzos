#!/bin/bash
cd /root/aosp
export PATH=/root/bin:/usr/bin:/bin:/usr/local/bin:$PATH

echo "[$(date '+%Y-%m-%d %H:%M:%S')] Waiting for sync_webview.sh to finish..." >> /root/sync_retry.log

# Wait for sync_webview.sh to finish
while pgrep -f "sync_webview.sh" > /dev/null 2>&1; do
    sleep 60
done

echo "[$(date '+%Y-%m-%d %H:%M:%S)] sync_webview.sh finished, starting retry of failed repos" >> /root/sync_retry.log

# Retry failed empty repos one by one (slower but more reliable)
REPOS=(
  external/cronet
  external/dagger2
  external/glide
  external/grpc-grpc
  external/horologist
  external/linux-kselftest
  external/mtpd
  external/ppp
  external/python/cffi
  external/python/cryptography
  external/rust/autocxx
  external/rust/crates/ini
  external/rust/crates/json5
  external/rust/crates/openmls
  external/rust/crates/openmls_traits
  external/rust/crates/ron
  external/rust/crates/tls_codec
  external/rust/crates/tls_codec_derive
  hardware/google/trusty
  kernel/prebuilts/5.10/x86_64
  kernel/prebuilts/5.15/x86_64
  packages/modules/Cronet
  packages/modules/NetworkPermissionConfig
  packages/modules/TestModule
  packages/wallpapers/ImageWallpaper
  prebuilts/module_sdk/CrashRecovery
  prebuilts/module_sdk/Profiling
  prebuilts/module_sdk/art
  system/extras
  system/iorap
  tools/lint_checks
  trusty/interfaces
)

for repo in "${REPOS[@]}"; do
  echo "[$(date '+%Y-%m-%d %H:%M:%S')] Syncing: $repo" >> /root/sync_retry.log
  repo sync -c --no-tags --no-clone-bundle -j1 "$repo" >> /root/sync_retry.log 2>&1
  if [ $? -eq 0 ]; then
    echo "[$(date '+%Y-%m-%d %H:%M:%S)] OK: $repo" >> /root/sync_retry.log
  else
    echo "[$(date '+%Y-%m-%d %H:%M:%S)] FAILED: $repo" >> /root/sync_retry.log
  fi
  # Small delay between repos to avoid rate limiting
  sleep 5
done

echo "[$(date '+%Y-%m-%d %H:%M:%S')] Retry complete" >> /root/sync_retry.log

# Final check
REMAINING=$(python3 /root/scan_empty.py 2>&1 | grep "Total remaining" | grep -o '[0-9]*')
echo "[$(date '+%Y-%m-%d %H:%M:%S')] Final remaining: $REMAINING" >> /root/sync_retry.log
