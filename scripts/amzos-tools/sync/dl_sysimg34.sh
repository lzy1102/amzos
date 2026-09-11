#!/bin/bash
cd /mnt/ssd
for i in $(seq 1 60); do
  curl -s -C - -o sysimg34.zip https://dl.google.com/android/repository/sys-img/android/x86_64-34_r01.zip && break
  sleep 10
done
echo done $(date '+%T') size=$(stat -c%s sysimg34.zip)
