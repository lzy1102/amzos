#!/bin/bash
# Find all apex modules with min_sdk_version: "29" and change to "30"
cd /root/aosp

echo "=== Searching for apex modules with min_sdk_version 29 ==="

# Use grep to find .bp files with both 'apex {' and 'min_sdk_version: "29"'
# Then use sed to change 29 -> 30 in those files

# Find files that have apex blocks with min_sdk_version 29
# We'll search in frameworks/av/apex and packages/modules
grep -rl 'min_sdk_version: "29"' frameworks/av/apex packages/modules --include='*.bp' 2>/dev/null | while read f; do
    # Check if this file has an apex block
    if grep -q 'apex {' "$f"; then
        echo "FILE: $f"
        # Show the apex blocks with min_sdk_version 29
        grep -B5 -A1 'min_sdk_version: "29"' "$f" | head -20
        echo "---"
    fi
done

echo ""
echo "=== Applying fixes (29 -> 30 in apex blocks) ==="

# More targeted: find files with apex { ... min_sdk_version: "29" ... }
# and change to 30
for f in $(grep -rl 'min_sdk_version: "29"' frameworks/av/apex packages/modules --include='*.bp' 2>/dev/null); do
    if grep -q 'apex {' "$f"; then
        # Change min_sdk_version: "29" to "30" in this file
        sed -i 's/min_sdk_version: "29"/min_sdk_version: "30"/g' "$f"
        echo "Fixed: $f"
    fi
done

echo ""
echo "=== Verify changes ==="
grep -rn 'min_sdk_version: "29"' frameworks/av/apex packages/modules --include='*.bp' 2>/dev/null | head -10
echo "(should be empty if all fixed)"

echo ""
echo "=== Current min_sdk_version: 30 count ==="
grep -rn 'min_sdk_version: "30"' frameworks/av/apex packages/modules --include='*.bp' 2>/dev/null | wc -l
