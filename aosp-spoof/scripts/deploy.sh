#!/bin/bash
# ============================================================================
# AOSP 改机系统 — 部署脚本（Phase B 自动化）
# ============================================================================
# 用途：将 aosp-spoof/ 下的新增文件复制到 AOSP 源码树，并合并 SELinux 追加内容。
#       10 个现有文件的补丁修改需按 patches/*.md 手动应用（本脚本不自动处理）。
#
# 用法：
#   chmod +x deploy.sh
#   ./deploy.sh <AOSP源码根路径>
#
# 示例：
#   ./deploy.sh ~/aosp
#
# 前置条件：
#   - 已 repo sync AOSP android-13.0.0_r83
#   - 已下载并解压 Pixel 驱动
# ============================================================================

set -e

# ---------- 参数校验 ----------
AOSP_ROOT="$1"
SCRIPT_DIR="$(cd "$(dirname "$0")/.." && pwd)"

if [ -z "$AOSP_ROOT" ]; then
    echo "用法: $0 <AOSP源码根路径>"
    echo "示例: $0 ~/aosp"
    exit 1
fi

if [ ! -d "$AOSP_ROOT" ]; then
    echo "错误: AOSP 源码路径不存在: $AOSP_ROOT"
    exit 1
fi

if [ ! -f "$AOSP_ROOT/build/envsetup.sh" ]; then
    echo "错误: $AOSP_ROOT 不是有效的 AOSP 源码根（找不到 build/envsetup.sh）"
    exit 1
fi

echo "================================================"
echo " AOSP 改机系统部署脚本"
echo " 源目录:   $SCRIPT_DIR"
echo " AOSP 根:  $AOSP_ROOT"
echo "================================================"
echo ""

# ---------- Step 1: 复制 Framework 层新增文件 ----------
echo "[1/6] 复制 Framework AIDL/Manager/Config/Override..."

mkdir -p "$AOSP_ROOT/frameworks/base/core/java/android/spoof"
cp -v "$SCRIPT_DIR/frameworks/base/core/java/android/spoof/ISpoofManager.aidl" \
      "$AOSP_ROOT/frameworks/base/core/java/android/spoof/"
cp -v "$SCRIPT_DIR/frameworks/base/core/java/android/spoof/SpoofManager.java" \
      "$AOSP_ROOT/frameworks/base/core/java/android/spoof/"
cp -v "$SCRIPT_DIR/frameworks/base/core/java/android/spoof/SpoofConfig.java" \
      "$AOSP_ROOT/frameworks/base/core/java/android/spoof/"
cp -v "$SCRIPT_DIR/frameworks/base/core/java/android/spoof/SpoofOverride.java" \
      "$AOSP_ROOT/frameworks/base/core/java/android/spoof/"

# ---------- Step 2: 复制系统服务 ----------
echo ""
echo "[2/6] 复制 SpoofManagerService + ShellCommand..."

mkdir -p "$AOSP_ROOT/frameworks/base/services/core/java/com/android/server/spoof"
cp -v "$SCRIPT_DIR/frameworks/base/services/core/java/com/android/server/spoof/SpoofManagerService.java" \
      "$AOSP_ROOT/frameworks/base/services/core/java/com/android/server/spoof/"
cp -v "$SCRIPT_DIR/frameworks/base/services/core/java/com/android/server/spoof/SpoofShellCommand.java" \
      "$AOSP_ROOT/frameworks/base/services/core/java/com/android/server/spoof/"

# ---------- Step 3: 复制 JNI ----------
echo ""
echo "[3/6] 复制 spoof_jni.cpp..."

cp -v "$SCRIPT_DIR/frameworks/base/services/core/jni/spoof_jni.cpp" \
      "$AOSP_ROOT/frameworks/base/services/core/jni/"

# ---------- Step 4: 复制机型指纹库 + SELinux 策略 + priv-app 权限 ----------
echo ""
echo "[4/6] 复制 profiles.json + SELinux 策略文件..."

mkdir -p "$AOSP_ROOT/system/etc/spoof"
cp -v "$SCRIPT_DIR/system/etc/spoof/profiles.json" \
      "$AOSP_ROOT/system/etc/spoof/"

cp -v "$SCRIPT_DIR/system/sepolicy/private/spoof_server.te" \
      "$AOSP_ROOT/system/sepolicy/private/"
cp -v "$SCRIPT_DIR/system/sepolicy/private/privapp-permissions-com.android.spoofmanager.xml" \
      "$AOSP_ROOT/system/sepolicy/private/"

# ---------- Step 5: 复制系统 App ----------
echo ""
echo "[5/6] 复制 SpoofManager 系统 App..."

cp -rv "$SCRIPT_DIR/packages/apps/SpoofManager" \
       "$AOSP_ROOT/packages/apps/"

# ---------- Step 6: 合并 SELinux 追加内容 ----------
echo ""
echo "[6/6] 合并 SELinux 追加内容（file_contexts / property_contexts / property.te）..."

echo "" >> "$AOSP_ROOT/system/sepolicy/private/file_contexts"
echo "# === spoof 改机系统 file_contexts 追加 ===" >> "$AOSP_ROOT/system/sepolicy/private/file_contexts"
cat "$SCRIPT_DIR/system/sepolicy/private/spoof_file_contexts" >> "$AOSP_ROOT/system/sepolicy/private/file_contexts"
echo "  ✓ file_contexts 已追加"

echo "" >> "$AOSP_ROOT/system/sepolicy/private/property_contexts"
echo "# === spoof 改机系统 property_contexts 追加 ===" >> "$AOSP_ROOT/system/sepolicy/private/property_contexts"
cat "$SCRIPT_DIR/system/sepolicy/private/spoof_property_contexts" >> "$AOSP_ROOT/system/sepolicy/private/property_contexts"
echo "  ✓ property_contexts 已追加"

echo "" >> "$AOSP_ROOT/system/sepolicy/public/property.te"
echo "# === spoof 改机系统 property.te 追加 ===" >> "$AOSP_ROOT/system/sepolicy/public/property.te"
cat "$SCRIPT_DIR/system/sepolicy/public/spoof_property.te" >> "$AOSP_ROOT/system/sepolicy/public/property.te"
echo "  ✓ property.te 已追加"

# ---------- 完成 ----------
echo ""
echo "================================================"
echo " 文件复制与 SELinux 合并完成！"
echo "================================================"
echo ""
echo "【下一步】需手动应用 19 个补丁（按顺序）："
echo ""
i=1
for patch in SystemServer Context frameworks_base_Android.bp Build SystemProperties \
             SettingsProvider PhoneInterfaceManager WifiInfo buildinfo_sh \
             services_core_Android.bp BluetoothAdapter LocationManager TelephonyManager \
             HardwareFeatures AntiDetect SpoofHttpServer SensorManager SensorHAL \
             SurfaceFlinger_FLAG_SECURE; do
    echo "  $i. 参考 patches/${i}_${patch}.md"
    i=$((i+1))
done
echo ""
echo "建议应用顺序：01 → 02 → 03 → 10 → 04 → 05 → 06 → 07 → 08 → 09 → 11 → 12 → 13 → 14 → 15 → 16 → 17 → 18 → 19"
echo ""
echo "应用补丁前建议先做前置检查："
echo "  find $AOSP_ROOT/build -name '*buildinfo*' -o -name '*.sh' | grep -i buildinfo"
echo "  grep -A5 'aidl {' $AOSP_ROOT/frameworks/base/Android.bp | head -30"
echo ""
echo "补丁应用完成后，执行增量编译验证："
echo "  cd $AOSP_ROOT"
echo "  source build/envsetup.sh"
echo "  lunch aosp_oriole-userdebug"
echo "  make -j\$(nproc) libspoof_jni        # 验证 JNI"
echo "  make -j\$(nproc) SpoofManager        # 验证 App"
echo "  make -j\$(nproc) framework           # 验证 framework"
echo "  make -j\$(nproc)                     # 全量编译"
echo ""
