#
# Copyright 2020 The Android Open-Source Project
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#      http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.
#

$(call inherit-product, device/google/gs101/aosp_common.mk)
$(call inherit-product, device/google/raviole/device-raven.mk)

PRODUCT_NAME := aosp_raven
PRODUCT_NAME_FOR_ATTESTATION := raven
PRODUCT_DEVICE := raven
PRODUCT_MODEL := AOSP on Raven
PRODUCT_MODEL_FOR_ATTESTATION := Pixel 6 Pro
PRODUCT_BRAND := Android
PRODUCT_BRAND_FOR_ATTESTATION := google
PRODUCT_MANUFACTURER := Google

PRODUCT_PACKAGES += com.android.vndk.current.on_vendor
PRODUCT_PACKAGES += libspoof_jni
PRODUCT_PACKAGES += spoof_backupd

# AMZOS: system_server 改机 JNI（允许安装到 system 分区）
PRODUCT_ARTIFACT_PATH_REQUIREMENT_ALLOWED_LIST += \
    system/lib/libspoof_jni.so \
    system/lib64/libspoof_jni.so \
    system/bin/spoof_backupd \
    system/etc/init/spoof_backupd.rc
