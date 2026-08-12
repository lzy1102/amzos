#!/bin/bash
echo "=== source tree dirs ==="
ls /root/aosp/ | head -30
echo "=== key dirs ==="
for d in build frameworks bionic system packages libcore hardware; do
    if [ -d "/root/aosp/$d" ]; then
        echo "  $d: $(du -sh /root/aosp/$d 2>/dev/null | cut -f1)"
    else
        echo "  $d: NOT FOUND"
    fi
done
echo "=== fetching now ==="
ps aux | grep 'git-remote-https' | grep -v grep | sed 's|.*aosp/||' | sort -u
echo "=== sync progress ==="
echo "  total projects: $(grep -c '<project' /root/aosp/.repo/manifests/default.xml 2>/dev/null)"
echo "  fetched projects: $(ls /root/aosp/.repo/projects/ 2>/dev/null | wc -l)"
echo "  aosp size: $(du -sh /root/aosp 2>/dev/null | cut -f1)"
echo "  .repo size: $(du -sh /root/aosp/.repo 2>/dev/null | cut -f1)"
