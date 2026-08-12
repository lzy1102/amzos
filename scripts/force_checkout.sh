#!/bin/bash
# 强制重新检出关键仓库
export PATH="/root/bin:$PATH"
cd /root/aosp

echo "=== 强制重新检出关键仓库 ==="

# 需要重新检出的仓库
REPOS=(
    "frameworks/av"
    "cts"
    "external/bouncycastle"
    "packages/services/Car"
    "external/deqp"
    "external/deqp-deps"
    "external/elfutils"
    "external/crosvm"
    "frameworks/ml"
    "system/libbase"
    "frameworks/native/libs/stats"
)

for repo in "${REPOS[@]}"; do
    echo ""
    echo "--- 检出 $repo ---"
    if [ -d "$repo/.git" ] || [ -L "$repo/.git" ]; then
        cd "$repo"
        # 强制从git重新检出
        git checkout -- . 2>&1 | tail -3
        git clean -fd 2>&1 | tail -3
        file_count=$(find . -type f ! -path './.git/*' | wc -l)
        echo "  文件数: $file_count"
        cd /root/aosp
    else
        echo "  ✗ $repo 没有git仓库"
    fi
done

echo ""
echo "=== 检查关键AIDL定义 ==="
echo "frameworks/av/aidl/Android.bp:"
ls -la frameworks/av/aidl/Android.bp 2>/dev/null || echo "  不存在"

echo ""
echo "android.media.audio.common.types AIDL定义:"
grep -rn 'name:.*android.media.audio.common.types' frameworks/av/aidl/ --include='*.bp' 2>/dev/null | head -3

echo ""
echo "cts_defaults定义:"
grep -rn 'name: "cts_defaults"' cts/ --include='*.bp' 2>/dev/null | head -3

echo ""
echo "bouncycastle定义:"
grep -rn 'name: "bouncycastle"' external/bouncycastle/ --include='*.bp' 2>/dev/null | head -3
