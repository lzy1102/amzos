#!/usr/bin/env python3
"""
Fix AOSP build by:
1. Removing 4 incorrect cc_defaults stubs from stub_defaults/Android.bp
   (android.media.audio.common.types_interface, android.media.audio.common.types,
    android.media.soundtrigger.types_interface, android.media.soundtrigger.types)
2. Replacing soundtrigger_middleware-aidl in media/Android.bp with Android 13 style
3. Adding android.media.audio.common.types and android.media.soundtrigger.types
   aidl_interface definitions to media/Android.bp
"""
import re
import sys
import os

STUB_BP = "/root/aosp/build/soong/stub_defaults/Android.bp"
MEDIA_BP = "/root/aosp/frameworks/base/media/Android.bp"

def fix_stub_defaults():
    """Remove the 4 incorrect cc_defaults stubs."""
    with open(STUB_BP, 'r') as f:
        content = f.read()

    stubs_to_remove = [
        "android.media.audio.common.types_interface",
        "android.media.audio.common.types",
        "android.media.soundtrigger.types_interface",
        "android.media.soundtrigger.types",
    ]

    original = content
    for stub_name in stubs_to_remove:
        # Match patterns like:
        # // === Stub: <name> ===
        # cc_defaults {
        #     name: "<name>",
        # }
        pattern = (
            r'// === Stub: ' + re.escape(stub_name) + r' ===\s*\n'
            r'cc_defaults \{\s*\n'
            r'    name: "' + re.escape(stub_name) + r'",\s*\n'
            r'\}\s*\n\s*\n'
        )
        new_content, count = re.subn(pattern, '', content)
        if count == 0:
            print(f"WARNING: stub '{stub_name}' not found in stub_defaults/Android.bp")
        else:
            print(f"OK: removed stub '{stub_name}' ({count} occurrence(s))")
            content = new_content

    if content != original:
        with open(STUB_BP, 'w') as f:
            f.write(content)
        print(f"OK: wrote {STUB_BP}")
    else:
        print("INFO: stub_defaults/Android.bp unchanged")


def fix_media_bp():
    """Replace soundtrigger_middleware-aidl and add two new aidl_interface definitions."""
    with open(MEDIA_BP, 'r') as f:
        content = f.read()

    # The new soundtrigger_middleware-aidl definition (Android 13 style)
    new_soundtrigger = '''aidl_interface {
    name: "soundtrigger_middleware-aidl",
    unstable: true,
    local_include_dir: "aidl",
    backend: {
        java: {
            sdk_version: "module_current",
        },
    },
    srcs: [
        "aidl/android/media/soundtrigger_middleware/*.aidl",
    ],
    imports: [
        "android.media.audio.common.types-V1",
        "android.media.soundtrigger.types-V1",
        "media_permission-aidl",
    ],
}'''

    # Match the existing soundtrigger_middleware-aidl block (Android 14 style with defaults)
    old_pattern = re.compile(
        r'aidl_interface \{\s*\n'
        r'    name: "soundtrigger_middleware-aidl",\s*\n'
        r'.*?'
        r'\}\s*\n',
        re.DOTALL
    )

    match = old_pattern.search(content)
    if not match:
        print("ERROR: could not find soundtrigger_middleware-aidl block in media/Android.bp")
        sys.exit(1)

    old_block = match.group(0)
    print(f"OK: found old soundtrigger_middleware-aidl block ({len(old_block)} chars)")
    content = content.replace(old_block, new_soundtrigger + '\n\n')

    # Check if android.media.audio.common.types already defined
    if 'name: "android.media.audio.common.types"' in content:
        print("INFO: android.media.audio.common.types already defined, skipping add")
    else:
        audio_types_def = '''aidl_interface {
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
    ],
}

'''
        content += audio_types_def
        print("OK: appended android.media.audio.common.types aidl_interface")

    # Check if android.media.soundtrigger.types already defined
    if 'name: "android.media.soundtrigger.types"' in content:
        print("INFO: android.media.soundtrigger.types already defined, skipping add")
    else:
        soundtrigger_types_def = '''aidl_interface {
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
        "android.media.audio.common.types",
    ],
    versions_with_info: [
        {
            version: "1",
            imports: ["android.media.audio.common.types-V1"],
        },
    ],
}
'''
        content += soundtrigger_types_def
        print("OK: appended android.media.soundtrigger.types aidl_interface")

    with open(MEDIA_BP, 'w') as f:
        f.write(content)
    print(f"OK: wrote {MEDIA_BP}")


def verify_files():
    """Verify that all referenced aidl files exist."""
    audio_common_dir = "/root/aosp/frameworks/base/media/aidl/android/media/audio/common"
    soundtrigger_dir = "/root/aosp/frameworks/base/media/aidl/android/media/soundtrigger"

    required_audio = [
        "AudioChannelLayout.aidl", "AudioConfig.aidl", "AudioConfigBase.aidl",
        "AudioContentType.aidl", "AudioDevice.aidl", "AudioDeviceAddress.aidl",
        "AudioDeviceDescription.aidl", "AudioDeviceType.aidl",
        "AudioEncapsulationMetadataType.aidl", "AudioEncapsulationMode.aidl",
        "AudioEncapsulationType.aidl", "AudioFormatDescription.aidl",
        "AudioFormatType.aidl", "AudioGain.aidl", "AudioGainConfig.aidl",
        "AudioGainMode.aidl", "AudioInputFlags.aidl", "AudioIoFlags.aidl",
        "AudioMMapPolicy.aidl", "AudioMMapPolicyInfo.aidl", "AudioMMapPolicyType.aidl",
        "AudioMode.aidl", "AudioOffloadInfo.aidl", "AudioOutputFlags.aidl",
        "AudioPort.aidl", "AudioPortConfig.aidl", "AudioPortDeviceExt.aidl",
        "AudioPortExt.aidl", "AudioPortMixExt.aidl", "AudioPortMixExtUseCase.aidl",
        "AudioProfile.aidl", "AudioSource.aidl", "AudioStandard.aidl",
        "AudioStreamType.aidl", "AudioUsage.aidl", "AudioUuid.aidl",
        "ExtraAudioDescriptor.aidl", "Int.aidl", "PcmType.aidl",
    ]
    required_soundtrigger = [
        "AudioCapabilities.aidl", "ConfidenceLevel.aidl", "ModelParameter.aidl",
        "ModelParameterRange.aidl", "Phrase.aidl", "PhraseRecognitionEvent.aidl",
        "PhraseRecognitionExtra.aidl", "PhraseSoundModel.aidl", "Properties.aidl",
        "RecognitionConfig.aidl", "RecognitionEvent.aidl", "RecognitionMode.aidl",
        "RecognitionStatus.aidl", "SoundModel.aidl", "SoundModelType.aidl",
        "Status.aidl",
    ]

    missing = []
    for f in required_audio:
        p = os.path.join(audio_common_dir, f)
        if not os.path.exists(p) or os.path.getsize(p) == 0:
            missing.append(p)
    for f in required_soundtrigger:
        p = os.path.join(soundtrigger_dir, f)
        if not os.path.exists(p) or os.path.getsize(p) == 0:
            missing.append(p)

    if missing:
        print("ERROR: missing or empty aidl files:")
        for p in missing:
            print(f"  {p}")
        sys.exit(1)
    else:
        print(f"OK: all {len(required_audio) + len(required_soundtrigger)} aidl files present")


if __name__ == "__main__":
    print("=== Step 1: Verify aidl files ===")
    verify_files()
    print("\n=== Step 2: Fix stub_defaults/Android.bp ===")
    fix_stub_defaults()
    print("\n=== Step 3: Fix media/Android.bp ===")
    fix_media_bp()
    print("\n=== DONE ===")
