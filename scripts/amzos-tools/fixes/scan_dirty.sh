®#!/bin/bash
OUT=/root/dirty_repos.txt
: > $OUT
cd /root/aosp || exit 1
find . -maxdepth 5 -name .git -type d -not -path "./out/*" -not -path "./.repo/*" -not -path "./prebuilts/rust/*" 2>/dev/null | while read g; do
  d=${g%/.git}
  n=$(git -C "$d" status --porcelain -uno 2>/dev/null | wc -l)
  [ "$n" -gt 0 ] && printf "%s\t%s\n" "$n" "$d" >> $OUT
done
echo "SCAN_DONE" >> $OUT
