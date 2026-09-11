#!/bin/bash
LOG=/root/fix_broken.log
TAG=android-14.0.0_r73
> $LOG
while read d; do
  rel=${d#/root/aosp/}
  url="https://aosp.tuna.tsinghua.edu.cn/platform/$rel"
  echo "$(date +%T) fixing $rel" >> $LOG
  git -C "$d" fetch --depth 1 "$url" "refs/tags/$TAG:refs/tags/$TAG" >>$LOG 2>&1 \
    && git -C "$d" checkout -f "$TAG" >>$LOG 2>&1 \
    && echo "OK $rel" >> $LOG || echo "FAIL $rel" >> $LOG
done < /root/broken_repos.txt
echo "ALL-DONE" >> $LOG
