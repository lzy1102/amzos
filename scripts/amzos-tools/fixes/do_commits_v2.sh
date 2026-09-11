#!/bin/bash
mkdir /root/.commits2.lock 2>/dev/null || exit 0
trap "rmdir /root/.commits2.lock" EXIT
LOG=/root/commit_results2.txt; : > "$LOG"
AOSP=/root/aosp
CANDS="./frameworks/base ./packages/modules/Connectivity ./external/bouncycastle ./system/core ./system/gsi ./system/memory/libdmabufinfo ./system/sepolicy ./hardware/interfaces ./art ./libcore ./build/soong ./system/vold"
for d in $CANDS; do
  P="$AOSP/${d#./}"
  [ -d "$P/.git" ] || { printf "SKIP\t%s\n" "$d" >> "$LOG"; continue; }
  BR=$(git -C "$P" symbolic-ref --short -q HEAD)
  git -C "$P" add -u 2>>"$LOG.err"
  [ "$d" = "./packages/modules/Connectivity" ] && git -C "$P" add -A 2>>"$LOG.err"
  if ! git -C "$P" diff --cached --quiet 2>/dev/null; then
    if git -C "$P" -c user.name=aosp-spoof -c user.email=aosp-spoof@local commit -q -m "aosp-spoof: local build adaptations for low-API target" -m "min_sdk_version relax (30->29); disable Next/experimental variants; fix framework-connectivity API-level conflict (revert spurious core_platform sdk_version); visibility widening" 2>>"$LOG.err"; then
      SHA=$(git -C "$P" rev-parse --short HEAD)
      printf "OK\t%s\t%s\t%s\n" "$d" "${BR:-detached}" "$SHA" >> "$LOG"
      [ -z "$BR" ] && printf "%s\t%s\n" "$d" "$SHA" >> $AOSP/.local_patches.log
    else
      printf "COMMIT_FAIL\t%s\n" "$d" >> "$LOG"
    fi
  else
    printf "CLEAN\t%s\n" "$d" >> "$LOG"
  fi
done
echo ALL_DONE >> "$LOG"
