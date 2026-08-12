#!/bin/bash
set -e
export PATH="/root/bin:$PATH"
cd /root/aosp

echo "=== 1. 强制清理 device/generic/arm64 ==="
# 删除有未提交更改的 project 目录
rm -rf /root/aosp/device/generic/arm64
# 删除对应的 bare repo
rm -rf /root/aosp/.repo/projects/device/generic/arm64.git 2>/dev/null
rm -rf /root/aosp/.repo/project-objects/device/generic/arm64.git 2>/dev/null
echo "  ✓ 已清理"

echo ""
echo "=== 2. 清理空的 frameworks/base bare repo ==="
# bare repo 的 objects 为空，需要重新初始化
rm -rf /root/aosp/.repo/projects/frameworks/base.git
rm -rf /root/aosp/.repo/project-objects/platform/frameworks/base.git 2>/dev/null
rm -rf /root/aosp/frameworks/base
echo "  ✓ 已清理"

echo ""
echo "=== 3. 清理其他缺失的 bare repo（objects为空的）==="
for proj in frameworks/native system/sepolicy system/core system/netd hardware/interfaces; do
    bare="/root/aosp/.repo/projects/${proj}.git"
    if [ -d "$bare" ]; then
        obj_size=$(du -s "$bare/objects" 2>/dev/null | awk '{print $1}')
        if [ -z "$obj_size" ] || [ "$obj_size" -lt 100 ]; then
            echo "  清理 $proj (objects: ${obj_size}KB)"
            rm -rf "$bare"
            # 同时清理 project-objects
            name=$(grep "path=\"$proj\"" /root/aosp/.repo/manifests/default.xml | sed 's/.*name="\([^"]*\)".*/\1/' 2>/dev/null)
            if [ -n "$name" ]; then
                rm -rf "/root/aosp/.repo/project-objects/${name}.git" 2>/dev/null
            fi
            rm -rf "/root/aosp/${proj}"
        fi
    fi
done
echo "  ✓ 完成"

echo ""
echo "=== 4. 清理所有 lock 文件 ==="
find /root/aosp/.repo -name "*.lock" -type f -delete 2>/dev/null
echo "  ✓ 完成"

echo ""
echo "=== 5. 启动 repo sync（不带 --no-tags）==="
# 关键修复：移除 --no-tags，因为 manifest 的 revision 是 tag
nohup /root/bin/repo sync -c -j2 --no-clone-bundle \
    build/make build/soong build/bazel build/blueprint \
    bionic \
    frameworks/base frameworks/native \
    frameworks/opt/telephony frameworks/opt/net/wifi \
    system/sepolicy system/core system/netd \
    hardware/interfaces hardware/libhardware \
    libcore art \
    > /tmp/repo_sync_v2.log 2>&1 &

SYNC_PID=$!
echo "  sync PID: $SYNC_PID"

# 等待30秒
sleep 30
echo ""
echo "=== 30秒后状态 ==="
if ps -p $SYNC_PID > /dev/null; then
    echo "  ✓ sync 运行中"
else
    echo "  ✗ sync 已退出"
fi

echo ""
echo "=== 日志 ==="
tail -30 /tmp/repo_sync_v2.log

echo ""
echo "=== .repo 大小 ==="
du -sh /root/aosp/.repo 2>/dev/null
