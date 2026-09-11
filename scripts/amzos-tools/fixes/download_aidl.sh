#!/bin/bash
# Download missing AIDL files from Android 13 on GitHub
set -e

RAW="https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android-13.0.0_r1"
DEST="/root/aosp/frameworks/base"

AUDIO_FILES=(
    AudioChannelLayout.aidl AudioConfig.aidl AudioConfigBase.aidl
    AudioContentType.aidl AudioDevice.aidl AudioDeviceAddress.aidl
    AudioDeviceDescription.aidl AudioDeviceType.aidl
    AudioEncapsulationMetadataType.aidl AudioEncapsulationMode.aidl
    AudioEncapsulationType.aidl AudioFormatDescription.aidl
    AudioFormatType.aidl AudioGain.aidl AudioGainConfig.aidl
    AudioGainMode.aidl AudioInputFlags.aidl AudioIoFlags.aidl
    AudioMMapPolicy.aidl AudioMMapPolicyInfo.aidl AudioMMapPolicyType.aidl
    AudioMode.aidl AudioOffloadInfo.aidl AudioOutputFlags.aidl
    AudioPort.aidl AudioPortConfig.aidl AudioPortDeviceExt.aidl
    AudioPortExt.aidl AudioPortMixExt.aidl AudioPortMixExtUseCase.aidl
    AudioProfile.aidl AudioSource.aidl AudioStandard.aidl
    AudioStreamType.aidl AudioUsage.aidl AudioUuid.aidl
    ExtraAudioDescriptor.aidl Int.aidl PcmType.aidl
)

ST_FILES=(
    AudioCapabilities.aidl ConfidenceLevel.aidl ModelParameter.aidl
    ModelParameterRange.aidl Phrase.aidl PhraseRecognitionEvent.aidl
    PhraseRecognitionExtra.aidl PhraseSoundModel.aidl Properties.aidl
    RecognitionConfig.aidl RecognitionEvent.aidl RecognitionMode.aidl
    RecognitionStatus.aidl SoundModel.aidl SoundModelType.aidl
    Status.aidl
)

echo "=== Downloading audio/common AIDL files ==="
mkdir -p "$DEST/media/aidl/android/media/audio/common"
for f in "${AUDIO_FILES[@]}"; do
    url="$RAW/media/aidl/android/media/audio/common/$f"
    out="$DEST/media/aidl/android/media/audio/common/$f"
    if curl -sL --connect-timeout 15 -o "$out" "$url" && [ -s "$out" ]; then
        echo "OK: $f ($(wc -c < "$out") bytes)"
    else
        echo "FAIL: $f"
        rm -f "$out"
    fi
done

echo ""
echo "=== Downloading soundtrigger AIDL files ==="
mkdir -p "$DEST/media/aidl/android/media/soundtrigger"
for f in "${ST_FILES[@]}"; do
    url="$RAW/media/aidl/android/media/soundtrigger/$f"
    out="$DEST/media/aidl/android/media/soundtrigger/$f"
    if curl -sL --connect-timeout 15 -o "$out" "$url" && [ -s "$out" ]; then
        echo "OK: $f ($(wc -c < "$out") bytes)"
    else
        echo "FAIL: $f"
        rm -f "$out"
    fi
done

echo ""
echo "=== Downloading Android 13 media/Android.bp ==="
curl -sL --connect-timeout 15 -o /root/media_Android_bp_android13.txt \
    "$RAW/media/Android.bp"
echo "Saved to /root/media_Android_bp_android13.txt ($(wc -c < /root/media_Android_bp_android13.txt) bytes)"

echo ""
echo "=== Done ==="
ls -la "$DEST/media/aidl/android/media/audio/common/" | wc -l
ls -la "$DEST/media/aidl/android/media/soundtrigger/" | wc -l
