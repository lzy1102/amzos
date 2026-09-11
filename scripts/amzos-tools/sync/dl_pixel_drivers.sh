#!/bin/bash
cd /mnt/ssd
ORI_SHA=d417c526c6c3b81eaecf67f9d127f39518489012253533152e90c09ab9eb0a0e
RAV_SHA=5e07b26b5168a9144439b9f9a22036faf7e20df17a27d3ee6049ede854bf1cd1
dl() {
  local url=$1 out=$2 want=$3
  for i in $(seq 1 60); do
    curl -sf --retry 3 -C - -o $out $url
    got=$(sha256sum $out 2>/dev/null | awk '{print $1}')
    [ "$got" = "$want" ] && { echo "$out OK"; return 0; }
    echo "$out attempt $i mismatch, retrying"
    sleep 10
  done
  return 1
}
dl https://dl.google.com/dl/android/aosp/google_devices-oriole-ap2a.240905.003.f1-e16f081f.tgz drv_oriole.tgz $ORI_SHA || exit 1
dl https://dl.google.com/dl/android/aosp/google_devices-raven-ap2a.240905.003.f1-434835cb.tgz drv_raven.tgz $RAV_SHA || exit 1
echo ALL-DRIVERS-VERIFIED
