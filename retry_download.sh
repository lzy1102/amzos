#!/bin/bash
# Retry downloading failed AIDL files with retries and delay
RAW="https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android-13.0.0_r1"
DEST="/root/aosp/frameworks/base"

retry_download() {
    local path="$1"
    local fname="$2"
    local out="$DEST/$path/$fname"
    local url="$RAW/$path/$fname"

    # Skip if already exists and non-empty
    if [ -s "$out" ]; then
        echo "SKIP (exists): $fname"
        return 0
    fi

    for attempt in 1 2 3 4 5; do
        if curl -sL --connect-timeout 20 --max-time 30 -o "$out" "$url" && [ -s "$out" ]; then
            echo "OK: $fname ($(wc -c < "$out") bytes) [attempt $attempt]"
            return 0
        fi
        rm -f "$out"
        sleep 2
    done

    echo "FAIL: $fname (after 5 attempts)"
    return 1
}

echo "=== Retrying audio/common files ==="
AUDIO_FAIL=(
    AudioChannelLayout.aidl AudioConfig.aidl AudioConfigBase.aidl
    AudioContentType.aidl AudioDevice.aidl AudioDeviceAddress.aidl
    AudioDeviceDescription.aidl AudioDeviceType.aidl
    AudioEncapsulationMetadataType.aidl AudioEncapsulationMode.aidl
    AudioEncapsulationType.aidl AudioFormatDescription.aidl
    AudioFormatType.aidl AudioGainConfig.aidl AudioIoFlags.aidl
    AudioMMapPolicyType.aidl AudioPortDeviceExt.aidl AudioPortMixExt.aidl
    AudioSource.aidl Int.aidl
)

for f in "${AUDIO_FAIL[@]}"; do
    retry_download "media/aidl/android/media/audio/common" "$f"
done

echo ""
echo "=== Retrying soundtrigger files ==="
ST_FAIL=(
    AudioCapabilities.aidl ModelParameter.aidl
    Phrase.aidl PhraseRecognitionExtra.aidl
)

for f in "${ST_FAIL[@]}"; do
    retry_download "media/aidl/android/media/soundtrigger" "$f"
done

echo ""
echo "=== Final count ==="
echo "audio/common: $(ls $DEST/media/aidl/android/media/audio/common/*.aidl 2>/dev/null | wc -l) files"
echo "soundtrigger: $(ls $DEST/media/aidl/android/media/soundtrigger/*.aidl 2>/dev/null | wc -l) files"

echo ""
echo "=== Missing audio/common files ==="
for f in AudioChannelLayout.aidl AudioConfig.aidl AudioConfigBase.aidl AudioContentType.aidl AudioDevice.aidl AudioDeviceAddress.aidl AudioDeviceDescription.aidl AudioDeviceType.aidl AudioEncapsulationMetadataType.aidl AudioEncapsulationMode.aidl AudioEncapsulationType.aidl AudioFormatDescription.aidl AudioFormatType.aidl AudioGainConfig.aidl AudioIoFlags.aidl AudioMMapPolicyType.aidl AudioPortDeviceExt.aidl AudioPortMixExt.aidl AudioSource.aidl Int.aidl AudioGain.aidl AudioGainMode.aidl AudioInputFlags.aidl AudioMMapPolicy.aidl AudioMMapPolicyInfo.aidl AudioMode.aidl AudioOffloadInfo.aidl AudioOutputFlags.aidl AudioPort.aidl AudioPortConfig.aidl AudioPortExt.aidl AudioPortMixExtUseCase.aidl AudioProfile.aidl AudioStandard.aidl AudioStreamType.aidl AudioUsage.aidl AudioUuid.aidl ExtraAudioDescriptor.aidl PcmType.aidl; do
    [ ! -s "$DEST/media/aidl/android/media/audio/common/$f" ] && echo "  MISSING: $f"
done

echo ""
echo "=== Missing soundtrigger files ==="
for f in AudioCapabilities.aidl ConfidenceLevel.aidl ModelParameter.aidl ModelParameterRange.aidl Phrase.aidl PhraseRecognitionEvent.aidl PhraseRecognitionExtra.aidl PhraseSoundModel.aidl Properties.aidl RecognitionConfig.aidl RecognitionEvent.aidl RecognitionMode.aidl RecognitionStatus.aidl SoundModel.aidl SoundModelType.aidl Status.aidl; do
    [ ! -s "$DEST/media/aidl/android/media/soundtrigger/$f" ] && echo "  MISSING: $f"
done
