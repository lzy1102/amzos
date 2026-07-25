#!/bin/bash
# ============================================================================
# AOSP 改机系统 — 功能验证脚本（Phase F 自动化）
# ============================================================================
# 用途：在已刷机的 Pixel 真机上自动执行功能验证，逐项检查改机系统是否正常工作。
#
# 用法：
#   chmod +x verify.sh
#   ./verify.sh
#
# 前置条件：
#   - 已通过 fastboot flashall 刷入编译好的系统
#   - adb 可连接设备（adb devices 能识别）
#   - 设备已正常启动进入系统
# ============================================================================

PASS=0
FAIL=0
SKIP=0

# 颜色定义
GREEN='\033[0;32m'
RED='\033[0;31m'
YELLOW='\033[1;33m'
NC='\033[0m'

# ---------- 检查设备连接 ----------
check_device() {
    if ! adb devices | grep -q "device$"; then
        echo -e "${RED}错误: 未检测到已连接的 adb 设备${NC}"
        echo "请确认:"
        echo "  1. USB 已连接"
        echo "  2. USB 调试已开启"
        echo "  3. adb devices 能识别设备"
        exit 1
    fi
    echo -e "${GREEN}设备已连接: $(adb get-serialno)${NC}"
    echo ""
}

# ---------- 验证函数 ----------
verify() {
    local name="$1"
    local cmd="$2"
    local expect="$3"

    echo "--- $name ---"
    result=$(eval "$cmd" 2>&1)
    echo "  命令: $cmd"
    echo "  输出: $result"

    if [ -n "$expect" ] && echo "$result" | grep -qiE "$expect"; then
        echo -e "  状态: ${GREEN}✓ 通过${NC}"
        PASS=$((PASS+1))
    elif [ -z "$expect" ]; then
        echo -e "  状态: ${YELLOW}~ 信息（无自动判定）${NC}"
        SKIP=$((SKIP+1))
    else
        echo -e "  状态: ${RED}✗ 失败（预期含: $expect）${NC}"
        FAIL=$((FAIL+1))
    fi
    echo ""
}

# ---------- 主流程 ----------
echo "================================================"
echo " AOSP 改机系统 — 功能验证"
echo " $(date)"
echo "================================================"
echo ""

check_device

echo "================================================"
echo " F.1 基础验证"
echo "================================================"
echo ""

verify "spoof 服务状态" \
    "adb shell cmd spoof status" \
    "applied|profile|spoof"

verify "机型指纹库列表" \
    "adb shell cmd spoof list-profiles" \
    "pixel|samsung|xiaomi|oneplus|huawei|oppo"

echo "================================================"
echo " F.2 改机效果验证（应用前快照）"
echo "================================================"
echo ""

verify "应用前 - ro.product.model" \
    "adb shell getprop ro.product.model" \
    ""

verify "应用前 - ro.build.fingerprint" \
    "adb shell getprop ro.build.fingerprint" \
    ""

verify "应用前 - ro.serialno" \
    "adb shell getprop ro.serialno" \
    ""

verify "应用前 - android_id" \
    "adb shell settings get secure android_id" \
    ""

echo "================================================"
echo " F.3 随机生成 + 应用"
echo "================================================"
echo ""

# 随机生成 pixel_6 配置
echo "--- 随机生成 pixel_6 配置 ---"
adb shell cmd spoof random pixel_6 2>&1
echo ""

# 应用并持久化
echo "--- 应用并持久化 ---"
adb shell cmd spoof apply --persist 2>&1
echo ""

# 查看当前覆盖
echo "--- 当前覆盖 ---"
adb shell cmd spoof get 2>&1
echo ""

verify "应用后 - cmd spoof status" \
    "adb shell cmd spoof status" \
    "applied"

echo "================================================"
echo " F.4 改机效果验证（应用后）"
echo "================================================"
echo ""

echo "注意: ro.* 属性需重启后通过 buildinfo.sh 生效，运行时 getprop 可能仍显示原值"
echo ""

verify "应用后 - ro.product.model" \
    "adb shell getprop ro.product.model" \
    ""

verify "应用后 - ro.build.fingerprint" \
    "adb shell getprop ro.build.fingerprint" \
    ""

verify "应用后 - android_id（应已变化）" \
    "adb shell settings get secure android_id" \
    ""

echo "================================================"
echo " F.5 SELinux 检查"
echo "================================================"
echo ""

echo "--- avc denied 检查（应为空或无 denied）---"
avc_output=$(adb logcat -d -t 200 | grep avc 2>&1)
if [ -z "$avc_output" ]; then
    echo -e "  状态: ${GREEN}✓ 通过（无 avc 日志）${NC}"
    PASS=$((PASS+1))
elif echo "$avc_output" | grep -qi "denied"; then
    echo "  输出: $avc_output"
    echo -e "  状态: ${RED}✗ 失败（存在 avc denied）${NC}"
    FAIL=$((FAIL+1))
else
    echo -e "  状态: ${GREEN}✓ 通过（有 avc 日志但无 denied）${NC}"
    PASS=$((PASS+1))
fi
echo ""

echo "================================================"
echo " F.6 SpoofManager App 检查"
echo "================================================"
echo ""

verify "App 已安装" \
    "adb shell pm list packages | grep spoofmanager" \
    "com.android.spoofmanager"

verify "App 在 priv-app 目录" \
    "adb shell ls /system/priv-app/SpoofManager/" \
    "SpoofManager.apk"

verify "App UID 为 system" \
    "adb shell dumpsys package com.android.spoofmanager | grep userId" \
    "1000"

echo "================================================"
echo " F.7 持久化文件检查"
echo "================================================"
echo ""

verify "spoof 配置目录存在" \
    "adb shell ls /persist/spoof/" \
    ""

verify "spoof_config.json 存在（应用后）" \
    "adb shell ls /persist/spoof/spoof_config.json" \
    "spoof_config.json"

verify "spoof.log 存在" \
    "adb shell ls /persist/spoof/spoof.log" \
    "spoof.log"

echo "================================================"
echo " F.8 日志检查"
echo "================================================"
echo ""

echo "--- 最近 SpoofManagerService 日志 ---"
adb logcat -d -s SpoofManagerService 2>&1 | tail -20
echo ""

echo "--- /persist/spoof/spoof.log 末尾 ---"
adb shell cat /persist/spoof/spoof.log 2>&1 | tail -20
echo ""

# ---------- 汇总 ----------
echo "================================================"
echo " 验证汇总"
echo "================================================"
echo ""
echo -e "  通过: ${GREEN}$PASS${NC}"
echo -e "  失败: ${RED}$FAIL${NC}"
echo -e "  信息: ${YELLOW}$SKIP${NC}"
echo ""

if [ $FAIL -gt 0 ]; then
    echo -e "${RED}存在失败项，请参考计划 Phase G 问题排查表修复${NC}"
    echo "常见问题:"
    echo "  - cmd spoof 不存在 → 检查 patches/01_SystemServer.md 是否应用"
    echo "  - App 闪退 → 确认 certificate: platform + userdebug 编译"
    echo "  - SELinux denied → 检查 file_contexts/property_contexts 追加"
    echo "  - ro.* 不生效 → 需重启手机（buildinfo.sh 在启动期生效）"
    echo "  - ANDROID_ID 未改 → 检查 patches/06_SettingsProvider.md"
    echo "  - IMEI 未改 → 检查 patches/07_PhoneInterfaceManager.md"
    exit 1
else
    echo -e "${GREEN}所有自动验证项通过！${NC}"
    echo ""
    echo "剩余手动验证项："
    echo "  1. 重启后验证 ro.* 改机值是否保持（buildinfo.sh 生效）"
    echo "  2. 备份/还原: adb shell cmd spoof backup -o /sdcard/bak.spoofpkg -p <pkg>"
    echo "  3. App UI: 打开「改机管理」应用，检查 30 项参数显示与 7 项功能"
    exit 0
fi
