#!/bin/bash
cd /root/aosp

echo "=== Find com.android.cellbroadcast apex ==="
grep -rn 'name: "com.android.cellbroadcast"' --include='*.bp' . 2>/dev/null | head -5

echo ""
echo "=== Find com.android.media apex ==="
grep -rn 'name: "com.android.media"' --include='*.bp' . 2>/dev/null | head -5

echo ""
echo "=== Find all apex modules with min_sdk_version 29 ==="
# Use awk to find apex blocks with min_sdk_version: "29"
find . -name '*.bp' -exec grep -l 'min_sdk_version: "29"' {} \; 2>/dev/null | while read f; do
    # Check if this file has an apex block with min_sdk_version 29
    # Use awk to parse apex blocks
    awk '
    /^apex[ \t]*\{/ { in_apex=1; depth=1; block=""; next }
    in_apex {
        block = block $0 "\n"
        if (/\{/) depth++
        if (/\}/) {
            depth--
            if (depth == 0) {
                if (block ~ /min_sdk_version: "29"/) {
                    print FILENAME
                }
                in_apex=0
            }
        }
    }
    ' "$f" 2>/dev/null
done | sort -u | head -20
