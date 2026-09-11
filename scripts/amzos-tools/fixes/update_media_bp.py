#!/usr/bin/env python3
"""
Update frameworks/base/media/Android.bp with correct AIDL versioning.
This is run AFTER create_aidl_api.py which creates the aidl_api directories.
"""
import re

fp = '/root/aosp/frameworks/base/media/Android.bp'
with open(fp) as f:
    content = f.read()

def find_and_replace_block(content, module_name, new_block_text):
    """Replace an entire aidl_interface block for the given module name."""
    name_pattern = 'name: "' + module_name + '"'
    idx = content.find(name_pattern)
    if idx == -1:
        print("Module {} not found".format(module_name))
        return content

    # Find the start of aidl_interface {
    block_start = content.rfind('aidl_interface {', 0, idx)
    if block_start == -1:
        print("aidl_interface block not found for {}".format(module_name))
        return content

    # Find the end of the block
    brace_start = content.find('{', block_start)
    depth = 1
    pos = brace_start + 1
    while pos < len(content) and depth > 0:
        if content[pos] == '{':
            depth += 1
        elif content[pos] == '}':
            depth -= 1
        pos += 1
    block_end = pos  # position after closing }

    # Replace the block
    content = content[:block_start] + new_block_text + content[block_end:]
    return content

# New block for android.media.audio.common.types
audio_common_types_block = '''aidl_interface {
    name: "android.media.audio.common.types",
    vendor_available: true,
    host_supported: true,
    double_loadable: true,
    flags: [
        "-Werror",
        "-Weverything",
    ],
    local_include_dir: "aidl",
    srcs: [
        "aidl/android/media/audio/common/AudioChannelLayout.aidl",
        "aidl/android/media/audio/common/AudioConfig.aidl",
        "aidl/android/media/audio/common/AudioConfigBase.aidl",
        "aidl/android/media/audio/common/AudioContentType.aidl",
        "aidl/android/media/audio/common/AudioDevice.aidl",
        "aidl/android/media/audio/common/AudioDeviceAddress.aidl",
        "aidl/android/media/audio/common/AudioDeviceDescription.aidl",
        "aidl/android/media/audio/common/AudioDeviceType.aidl",
        "aidl/android/media/audio/common/AudioEncapsulationMetadataType.aidl",
        "aidl/android/media/audio/common/AudioEncapsulationMode.aidl",
        "aidl/android/media/audio/common/AudioEncapsulationType.aidl",
        "aidl/android/media/audio/common/AudioFormatDescription.aidl",
        "aidl/android/media/audio/common/AudioFormatType.aidl",
        "aidl/android/media/audio/common/AudioGain.aidl",
        "aidl/android/media/audio/common/AudioGainConfig.aidl",
        "aidl/android/media/audio/common/AudioGainMode.aidl",
        "aidl/android/media/audio/common/AudioInputFlags.aidl",
        "aidl/android/media/audio/common/AudioIoFlags.aidl",
        "aidl/android/media/audio/common/AudioMMapPolicy.aidl",
        "aidl/android/media/audio/common/AudioMMapPolicyInfo.aidl",
        "aidl/android/media/audio/common/AudioMMapPolicyType.aidl",
        "aidl/android/media/audio/common/AudioMode.aidl",
        "aidl/android/media/audio/common/AudioOffloadInfo.aidl",
        "aidl/android/media/audio/common/AudioOutputFlags.aidl",
        "aidl/android/media/audio/common/AudioPort.aidl",
        "aidl/android/media/audio/common/AudioPortConfig.aidl",
        "aidl/android/media/audio/common/AudioPortDeviceExt.aidl",
        "aidl/android/media/audio/common/AudioPortExt.aidl",
        "aidl/android/media/audio/common/AudioPortMixExt.aidl",
        "aidl/android/media/audio/common/AudioPortMixExtUseCase.aidl",
        "aidl/android/media/audio/common/AudioProfile.aidl",
        "aidl/android/media/audio/common/AudioSource.aidl",
        "aidl/android/media/audio/common/AudioStandard.aidl",
        "aidl/android/media/audio/common/AudioStreamType.aidl",
        "aidl/android/media/audio/common/AudioUsage.aidl",
        "aidl/android/media/audio/common/AudioUuid.aidl",
        "aidl/android/media/audio/common/ExtraAudioDescriptor.aidl",
        "aidl/android/media/audio/common/Int.aidl",
        "aidl/android/media/audio/common/PcmType.aidl",
    ],
    stability: "vintf",
    frozen: false,
    backend: {
        cpp: {
            min_sdk_version: "29",
            apex_available: [
                "//apex_available:platform",
                "com.android.media",
            ],
        },
        java: {
            sdk_version: "module_current",
            min_sdk_version: "29",
            apex_available: [
                "//apex_available:platform",
                "com.android.car.framework",
            ],
        },
        ndk: {
            vndk: {
                enabled: true,
            },
            min_sdk_version: "29",
            apex_available: [
                "//apex_available:platform",
                "com.android.bluetooth",
            ],
        },
    },
    versions_with_info: [
        {
            version: "1",
            imports: [],
        },
        {
            version: "2",
            imports: [],
        },
        {
            version: "3",
            imports: [],
        },
    ],
}'''

# New block for android.media.soundtrigger.types
soundtrigger_types_block = '''aidl_interface {
    name: "android.media.soundtrigger.types",
    vendor_available: true,
    host_supported: true,
    flags: [
        "-Werror",
        "-Weverything",
    ],
    local_include_dir: "aidl",
    srcs: [
        "aidl/android/media/soundtrigger/AudioCapabilities.aidl",
        "aidl/android/media/soundtrigger/ConfidenceLevel.aidl",
        "aidl/android/media/soundtrigger/ModelParameter.aidl",
        "aidl/android/media/soundtrigger/ModelParameterRange.aidl",
        "aidl/android/media/soundtrigger/Phrase.aidl",
        "aidl/android/media/soundtrigger/PhraseRecognitionEvent.aidl",
        "aidl/android/media/soundtrigger/PhraseRecognitionExtra.aidl",
        "aidl/android/media/soundtrigger/PhraseSoundModel.aidl",
        "aidl/android/media/soundtrigger/Properties.aidl",
        "aidl/android/media/soundtrigger/RecognitionConfig.aidl",
        "aidl/android/media/soundtrigger/RecognitionEvent.aidl",
        "aidl/android/media/soundtrigger/RecognitionMode.aidl",
        "aidl/android/media/soundtrigger/RecognitionStatus.aidl",
        "aidl/android/media/soundtrigger/SoundModel.aidl",
        "aidl/android/media/soundtrigger/SoundModelType.aidl",
        "aidl/android/media/soundtrigger/Status.aidl",
    ],
    stability: "vintf",
    frozen: false,
    backend: {
        cpp: {
            enabled: true,
        },
        java: {
            sdk_version: "module_current",
        },
        ndk: {
            vndk: {
                enabled: true,
            },
        },
    },
    imports: [
        "android.media.audio.common.types-V3",
    ],
    versions_with_info: [
        {
            version: "1",
            imports: ["android.media.audio.common.types-V1"],
        },
        {
            version: "2",
            imports: ["android.media.audio.common.types-V2"],
        },
    ],
}'''

print("=== Replacing android.media.audio.common.types block ===")
content = find_and_replace_block(content, "android.media.audio.common.types", audio_common_types_block)

print("=== Replacing android.media.soundtrigger.types block ===")
content = find_and_replace_block(content, "android.media.soundtrigger.types", soundtrigger_types_block)

with open(fp, 'w') as f:
    f.write(content)

# Verify balance
brace_count = 0
bracket_count = 0
for char in content:
    if char == '{':
        brace_count += 1
    elif char == '}':
        brace_count -= 1
    elif char == '[':
        bracket_count += 1
    elif char == ']':
        bracket_count -= 1
print("\nBrace balance: {} (should be 0)".format(brace_count))
print("Bracket balance: {} (should be 0)".format(bracket_count))
print("\n=== DONE ===")
