#!/bin/bash
# ============================================================================
# AOSP 改机系统 — 全量部署脚本（28个patch）
# ============================================================================
# 用途：将 aosp-spoof/ 下所有新增文件复制到 AOSP 源码树
#       并合并 SELinux 追加内容。
#       现有文件的补丁修改由 apply_patches.py 自动处理。
#
# 用法：
#   chmod +x deploy_full.sh
#   ./deploy_full.sh <AOSP源码根路径>
# ============================================================================

set -e

AOSP_ROOT="$1"
SCRIPT_DIR="$(cd "$(dirname "$0")/.." && pwd)"

if [ -z "$AOSP_ROOT" ]; then
    echo "用法: $0 <AOSP源码根路径>"
    echo "示例: $0 /root/aosp"
    exit 1
fi

if [ ! -f "$AOSP_ROOT/build/envsetup.sh" ]; then
    echo "错误: $AOSP_ROOT 不是有效的 AOSP 源码根（找不到 build/envsetup.sh）"
    exit 1
fi

echo "================================================"
echo " AOSP 改机系统全量部署"
echo " 源目录:   $SCRIPT_DIR"
echo " AOSP 根:  $AOSP_ROOT"
echo "================================================"

# ---------- Step 1: 复制所有新增文件 ----------
echo ""
echo "[1/4] 复制所有新增源文件..."

# Framework core - spoof 包
mkdir -p "$AOSP_ROOT/frameworks/base/core/java/android/spoof"
cp -v "$SCRIPT_DIR/frameworks/base/core/java/android/spoof/"* \
      "$AOSP_ROOT/frameworks/base/core/java/android/spoof/" 2>/dev/null || true

# Framework services - spoof 服务
mkdir -p "$AOSP_ROOT/frameworks/base/services/core/java/com/android/server/spoof"
cp -v "$SCRIPT_DIR/frameworks/base/services/core/java/com/android/server/spoof/"* \
      "$AOSP_ROOT/frameworks/base/services/core/java/com/android/server/spoof/" 2>/dev/null || true

# Framework services - JNI
cp -v "$SCRIPT_DIR/frameworks/base/services/core/jni/spoof_jni.cpp" \
      "$AOSP_ROOT/frameworks/base/services/core/jni/" 2>/dev/null || true
cp -v "$SCRIPT_DIR/frameworks/base/services/core/jni/anti_hook_hider.cpp" \
      "$AOSP_ROOT/frameworks/base/services/core/jni/" 2>/dev/null || true
cp -v "$SCRIPT_DIR/frameworks/base/services/core/jni/com_android_server_spof_IntegrityNetInterceptor.cpp" \
      "$AOSP_ROOT/frameworks/base/services/core/jni/" 2>/dev/null || true

# Bionic - native prop hook
mkdir -p "$AOSP_ROOT/bionic/libc/system_properties"
cp -v "$SCRIPT_DIR/bionic/libc/system_properties/prop_spoof.cpp" \
      "$AOSP_ROOT/bionic/libc/system_properties/" 2>/dev/null || true

# Hardware - keymaster
mkdir -p "$AOSP_ROOT/hardware/interfaces/keymaster/4.1/default"
cp -v "$SCRIPT_DIR/hardware/interfaces/keymaster/4.1/default/SpoofKeymasterDumper.cpp" \
      "$AOSP_ROOT/hardware/interfaces/keymaster/4.1/default/" 2>/dev/null || true

# Hardware - sensors HAL
mkdir -p "$AOSP_ROOT/hardware/libhardware/modules/sensors"
cp -v "$SCRIPT_DIR/hardware/libhardware/modules/sensors/sensors_spoof.cpp" \
      "$AOSP_ROOT/hardware/libhardware/modules/sensors/" 2>/dev/null || true

# Packages - SpoofManager App
cp -rv "$SCRIPT_DIR/packages/apps/SpoofManager" \
       "$AOSP_ROOT/packages/apps/" 2>/dev/null || true

# Packages - ZygiskSpoof module
mkdir -p "$AOSP_ROOT/packages/modules/ZygiskSpoof"
cp -v "$SCRIPT_DIR/packages/modules/ZygiskSpoof/"* \
      "$AOSP_ROOT/packages/modules/ZygiskSpoof/" 2>/dev/null || true

# System - profiles.json
mkdir -p "$AOSP_ROOT/system/etc/spoof"
cp -v "$SCRIPT_DIR/system/etc/spoof/profiles.json" \
      "$AOSP_ROOT/system/etc/spoof/" 2>/dev/null || true

echo "  ✓ 新增文件复制完成"

# ---------- Step 2: SELinux 策略文件 ----------
echo ""
echo "[2/4] 复制 SELinux 策略文件..."

cp -v "$SCRIPT_DIR/system/sepolicy/private/spoof_server.te" \
      "$AOSP_ROOT/system/sepolicy/private/" 2>/dev/null || true
cp -v "$SCRIPT_DIR/system/sepolicy/private/spoof_sensor.te" \
      "$AOSP_ROOT/system/sepolicy/private/" 2>/dev/null || true
cp -v "$SCRIPT_DIR/system/sepolicy/private/privapp-permissions-com.android.spoofmanager.xml" \
      "$AOSP_ROOT/system/sepolicy/private/" 2>/dev/null || true

echo "  ✓ SELinux 策略文件复制完成"

# ---------- Step 3: 合并 SELinux 追加内容 ----------
echo ""
echo "[3/4] 合并 SELinux 追加内容..."

# file_contexts
if [ -f "$SCRIPT_DIR/system/sepolicy/private/spoof_file_contexts" ]; then
    if ! grep -q "spoof 改机系统" "$AOSP_ROOT/system/sepolicy/private/file_contexts" 2>/dev/null; then
        echo "" >> "$AOSP_ROOT/system/sepolicy/private/file_contexts"
        echo "# === spoof 改机系统 file_contexts 追加 ===" >> "$AOSP_ROOT/system/sepolicy/private/file_contexts"
        cat "$SCRIPT_DIR/system/sepolicy/private/spoof_file_contexts" >> "$AOSP_ROOT/system/sepolicy/private/file_contexts"
        echo "  ✓ file_contexts 已追加"
    else
        echo "  - file_contexts 已存在追加内容，跳过"
    fi
fi

# property_contexts
if [ -f "$SCRIPT_DIR/system/sepolicy/private/spoof_property_contexts" ]; then
    if ! grep -q "spoof 改机系统" "$AOSP_ROOT/system/sepolicy/private/property_contexts" 2>/dev/null; then
        echo "" >> "$AOSP_ROOT/system/sepolicy/private/property_contexts"
        echo "# === spoof 改机系统 property_contexts 追加 ===" >> "$AOSP_ROOT/system/sepolicy/private/property_contexts"
        cat "$SCRIPT_DIR/system/sepolicy/private/spoof_property_contexts" >> "$AOSP_ROOT/system/sepolicy/private/property_contexts"
        echo "  ✓ property_contexts 已追加"
    else
        echo "  - property_contexts 已存在追加内容，跳过"
    fi
fi

# property.te
if [ -f "$SCRIPT_DIR/system/sepolicy/public/spoof_property.te" ]; then
    if ! grep -q "spoof 改机系统" "$AOSP_ROOT/system/sepolicy/public/property.te" 2>/dev/null; then
        echo "" >> "$AOSP_ROOT/system/sepolicy/public/property.te"
        echo "# === spoof 改机系统 property.te 追加 ===" >> "$AOSP_ROOT/system/sepolicy/public/property.te"
        cat "$SCRIPT_DIR/system/sepolicy/public/spoof_property.te" >> "$AOSP_ROOT/system/sepolicy/public/property.te"
        echo "  ✓ property.te 已追加"
    else
        echo "  - property.te 已存在追加内容，跳过"
    fi
fi

# ---------- Step 4: 应用 patches 到现有文件 ----------
echo ""
echo "[4/4] 应用 patches 到现有 AOSP 文件..."

if [ -f "$SCRIPT_DIR/scripts/apply_patches.py" ]; then
    python3 "$SCRIPT_DIR/scripts/apply_patches.py" "$AOSP_ROOT"
else
    echo "  ⚠ apply_patches.py 未找到，需手动应用 patches"
    echo "  参考 patches/*.md 文档"
fi

# ---------- 完成 ----------
echo ""
echo "================================================"
echo " 全量部署完成！"
echo "================================================"
echo ""
echo "【下一步】编译验证："
echo "  cd $AOSP_ROOT"
echo "  source build/envsetup.sh"
echo "  lunch aosp_x86_64-userdebug"
echo "  make -j\$(nproc) framework services"
echo "  make -j\$(nproc)  # 全量编译"
echo ""
