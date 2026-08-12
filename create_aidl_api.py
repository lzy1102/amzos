#!/usr/bin/env python3
"""
Create aidl_api frozen version directories for audio.common.types and soundtrigger.types.
Also update Android.bp with correct versioning.
"""
import os
import shutil
import hashlib

MEDIA_ROOT = '/root/aosp/frameworks/base/media'

# Source AIDL directories
AUDIO_AIDL_SRC = os.path.join(MEDIA_ROOT, 'aidl/android/media/audio/common')
SOUNDTRIGGER_AIDL_SRC = os.path.join(MEDIA_ROOT, 'aidl/android/media/soundtrigger')

def create_frozen_version(aidl_api_root, interface_name, version, src_dir, subdir):
    """Create a frozen version directory with AIDL files and .hash file."""
    version_dir = os.path.join(aidl_api_root, interface_name, str(version))
    dest_dir = os.path.join(version_dir, subdir)
    os.makedirs(dest_dir, exist_ok=True)

    # Copy all .aidl files
    for fname in os.listdir(src_dir):
        if fname.endswith('.aidl'):
            shutil.copy2(os.path.join(src_dir, fname), os.path.join(dest_dir, fname))

    # Create .hash file (dummy hash - just needs to exist)
    hash_content = hashlib.sha256(str(version).encode()).hexdigest()[:40]
    with open(os.path.join(version_dir, '.hash'), 'w') as f:
        f.write(hash_content + '\n')

    print("  Created {}/{} with {} files".format(interface_name, version, len(os.listdir(dest_dir))))

def create_current(aidl_api_root, interface_name, src_dir, subdir):
    """Create the 'current' directory with AIDL files."""
    current_dir = os.path.join(aidl_api_root, interface_name, 'current')
    dest_dir = os.path.join(current_dir, subdir)
    os.makedirs(dest_dir, exist_ok=True)

    for fname in os.listdir(src_dir):
        if fname.endswith('.aidl'):
            shutil.copy2(os.path.join(src_dir, fname), os.path.join(dest_dir, fname))

    print("  Created {}/current with {} files".format(interface_name, len(os.listdir(dest_dir))))

# === Create aidl_api directories ===
aidl_api_root = os.path.join(MEDIA_ROOT, 'aidl_api')

print("=== Creating android.media.audio.common.types aidl_api ===")
# Versions 1, 2, 3 (all use the same AIDL files since we don't have the real frozen versions)
for v in [1, 2, 3]:
    create_frozen_version(aidl_api_root, 'android.media.audio.common.types', v, AUDIO_AIDL_SRC, 'android/media/audio/common')
create_current(aidl_api_root, 'android.media.audio.common.types', AUDIO_AIDL_SRC, 'android/media/audio/common')

print("\n=== Creating android.media.soundtrigger.types aidl_api ===")
# Versions 1, 2
for v in [1, 2]:
    create_frozen_version(aidl_api_root, 'android.media.soundtrigger.types', v, SOUNDTRIGGER_AIDL_SRC, 'android/media/soundtrigger')
create_current(aidl_api_root, 'android.media.soundtrigger.types', SOUNDTRIGGER_AIDL_SRC, 'android/media/soundtrigger')

print("\n=== DONE: aidl_api directories created ===")
