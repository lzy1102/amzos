#!/bin/bash
export HOME=/root
cd /root/aosp
PATH=/root/bin:$PATH repo sync -c --no-tags --no-clone-bundle -j4 device/google/raviole device/google/raviole-kernel device/google/gs101 device/google/gs101-sepolicy device/google/gs-common 2>&1
echo SYNC-EXIT=$?
