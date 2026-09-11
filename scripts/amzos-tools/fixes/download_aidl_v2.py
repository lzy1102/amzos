#!/usr/bin/env python3
"""Download missing AIDL files from Android 13 raw.githubusercontent.com.

Uses hardcoded file lists derived from VNDK v33 prebuilt headers since
the server cannot access api.github.com but can access raw.githubusercontent.com.
"""
import os
import urllib.request

RAW_BASE = "https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android-13.0.0_r1"
DEST = "/root/aosp/frameworks/base"

AUDIO_COMMON_FILES = [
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

SOUNDTRIGGER_FILES = [
    "AudioCapabilities.aidl", "ConfidenceLevel.aidl", "ModelParameter.aidl",
    "ModelParameterRange.aidl", "Phrase.aidl", "PhraseRecognitionEvent.aidl",
    "PhraseRecognitionExtra.aidl", "PhraseSoundModel.aidl", "Properties.aidl",
    "RecognitionConfig.aidl", "RecognitionEvent.aidl", "RecognitionMode.aidl",
    "RecognitionStatus.aidl", "SoundModel.aidl", "SoundModelType.aidl",
    "Status.aidl",
]


def download_file(remote_path: str, local_path: str) -> bool:
    url = f"{RAW_BASE}/{remote_path}"
    req = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0"})
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            content = resp.read()
        os.makedirs(os.path.dirname(local_path), exist_ok=True)
        with open(local_path, "wb") as f:
            f.write(content)
        print(f"OK: {remote_path} ({len(content)} bytes)")
        return True
    except Exception as e:
        print(f"FAIL: {remote_path} -> {e}")
        return False


def main():
    total = 0

    # Download audio common AIDL files
    print("=== audio/common AIDL files ===")
    for fname in AUDIO_COMMON_FILES:
        remote = f"media/aidl/android/media/audio/common/{fname}"
        local = os.path.join(DEST, remote)
        if download_file(remote, local):
            total += 1

    # Download soundtrigger AIDL files
    print("\n=== soundtrigger AIDL files ===")
    for fname in SOUNDTRIGGER_FILES:
        remote = f"media/aidl/android/media/soundtrigger/{fname}"
        local = os.path.join(DEST, remote)
        if download_file(remote, local):
            total += 1

    # Download Android 13 media/Android.bp for aidl_interface defs
    print("\n=== media/Android.bp (Android 13) ===")
    bp_remote = "media/Android.bp"
    bp_local = "/root/media_Android_bp_android13.txt"
    if download_file(bp_remote, bp_local):
        total += 1

    print(f"\nTotal: {total} files downloaded")


if __name__ == "__main__":
    main()
