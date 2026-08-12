#!/bin/bash
# Fix SDK version conflicts by setting min_sdk_version to 30 on conflicting apex modules
cd /root/aosp

# 1. Change com.android.media.swcodec min_sdk_version from 29 to 30
sed -i '/name: "com.android.media.swcodec"/,/}/ s/min_sdk_version: "29"/min_sdk_version: "30"/' frameworks/av/apex/Android.bp
echo "=== swcodec min_sdk_version ==="
grep -A3 'name: "com.android.media.swcodec"' frameworks/av/apex/Android.bp | head -5

# 2. Also check com.android.media apex
echo "=== com.android.media apex ==="
grep -n -B2 -A5 'name: "com.android.media"' frameworks/av/apex/Android.bp | head -20
