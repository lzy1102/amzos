#!/bin/bash
# 浅拉取 prebuilts/android-emulator 的 r73 tag 并解出 linux 模拟器
set -e
rm -rf /mnt/ssd/tmp_emu
mkdir -p /mnt/ssd/tmp_emu
cd /mnt/ssd/tmp_emu
git init -q
git remote add origin https://mirrors.tuna.tsinghua.edu.cn/git/AOSP/platform/prebuilts/android-emulator.git
echo "[$(date '+%T')] fetching tag..."
git fetch --depth=1 origin refs/tags/android-14.0.0_r73
git checkout -q FETCH_HEAD
if [ -f linux-x86_64/emulator/emulator ]; then
    echo OK-BINARY-PRESENT
    du -sh /mnt/ssd/tmp_emu
else
    echo MISSING-LINUX-DIR
    ls
fi
