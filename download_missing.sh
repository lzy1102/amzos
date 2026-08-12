#!/bin/bash
# Download remaining missing AIDL files using jsdelivr CDN
CDN="https://cdn.jsdelivr.net/gh/aosp-mirror/platform_frameworks_base@android-13.0.0_r1"
DEST="/root/aosp/frameworks/base"

MISSING_AUDIO=(
    AudioDeviceAddress.aidl AudioDeviceDescription.aidl AudioDeviceType.aidl
    AudioEncapsulationMetadataType.aidl AudioEncapsulationMode.aidl
    AudioEncapsulationType.aidl AudioFormatDescription.aidl
    AudioPortMixExt.aidl AudioSource.aidl Int.aidl
)

MISSING_ST=(
    AudioCapabilities.aidl ModelParameter.aidl
    Phrase.aidl PhraseRecognitionExtra.aidl
)

echo "=== Downloading missing audio/common files via jsdelivr ==="
for f in "${MISSING_AUDIO[@]}"; do
    out="$DEST/media/aidl/android/media/audio/common/$f"
    url="$CDN/media/aidl/android/media/audio/common/$f"
    for attempt in 1 2 3; do
        if curl -sL --connect-timeout 20 --max-time 30 -o "$out" "$url" && [ -s "$out" ]; then
            echo "OK: $f ($(wc -c < "$out") bytes) [attempt $attempt]"
            break
        fi
        rm -f "$out"
        sleep 1
    done
    [ ! -s "$out" ] && echo "FAIL: $f"
done

echo ""
echo "=== Downloading missing soundtrigger files via jsdelivr ==="
for f in "${MISSING_ST[@]}"; do
    out="$DEST/media/aidl/android/media/soundtrigger/$f"
    url="$CDN/media/aidl/android/media/soundtrigger/$f"
    for attempt in 1 2 3; do
        if curl -sL --connect-timeout 20 --max-time 30 -o "$out" "$url" && [ -s "$out" ]; then
            echo "OK: $f ($(wc -c < "$out") bytes) [attempt $attempt]"
            break
        fi
        rm -f "$out"
        sleep 1
    done
    [ ! -s "$out" ] && echo "FAIL: $f"
done

echo ""
echo "=== Final count ==="
echo "audio/common: $(ls $DEST/media/aidl/android/media/audio/common/*.aidl 2>/dev/null | wc -l) / 39 files"
echo "soundtrigger: $(ls $DEST/media/aidl/android/media/soundtrigger/*.aidl 2>/dev/null | wc -l) / 16 files"

echo ""
echo "=== Still missing ==="
for f in AudioDeviceAddress.aidl AudioDeviceDescription.aidl AudioDeviceType.aidl AudioEncapsulationMetadataType.aidl AudioEncapsulationMode.aidl AudioEncapsulationType.aidl AudioFormatDescription.aidl AudioPortMixExt.aidl AudioSource.aidl Int.aidl; do
    [ ! -s "$DEST/media/aidl/android/media/audio/common/$f" ] && echo "  MISSING: audio/common/$f"
done
for f in AudioCapabilities.aidl ModelParameter.aidl Phrase.aidl PhraseRecognitionExtra.aidl; do
    [ ! -s "$DEST/media/aidl/android/media/soundtrigger/$f" ] && echo "  MISSING: soundtrigger/$f"
done
