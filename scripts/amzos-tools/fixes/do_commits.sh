#!/bin/bash
mkdir /root/.commits.lock 2>/dev/null || exit 0
trap "rmdir /root/.commits.lock" EXIT
while ! grep -q SCAN_DONE /root/dirty_repos.txt 2>/dev/null; do sleep 20; done
LOG=/root/commit_results.txt; : > "$LOG"
TAB=$(printf "\t")
sort -rn /root/dirty_repos.txt | grep -v SCAN_DONE | while IFS="$TAB" read n d; do
  case "$d" in *prebuilts/rust*) continue;; esac
  BR=$(git -C "$d" symbolic-ref --short -q HEAD)
  git -C "$d" add -u
  [ "$d" = "./packages/modules/Connectivity" ] && git -C "$d" add -A
  if ! git -C "$d" diff --cached --quiet; then
    if git -C "$d" -c user.name=aosp-spoof -c user.email=aosp-spoof@local commit -q -m "aosp-spoof: local build adaptations for low-API target" -m "min_sdk_version relax (30->29); disable Next/experimental variants; fix framework-connectivity API-level conflict (revert spurious core_platform sdk_version); visibility widening"; then
      SHA=$(git -C "$d" rev-parse --short HEAD)
      printf "OK\t%s\t%s\t%s\n" "$d" "${BR:-detached}" "$SHA" >> "$LOG"
      [ -z "$BR" ] && printf "%s\t%s\n" "$d" "$SHA" >> /root/aosp/.local_patches.log
    else
      printf "COMMIT_FAIL\t%s\n" "$d" >> "$LOG"
    fi
  else
    printf "EMPTY\t%s\n" "$d" >> "$LOG"
  fi
done
echo ALL_DONE >> "$LOG"
