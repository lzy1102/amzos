#!/bin/bash
# 检查soong bootstrap错误的脚本
set +e
cd /root/aosp

LOG_FILE=/tmp/build_check_$(date +%Y%m%d_%H%M%S).log
echo "=== 编译检查开始: $(date) ===" | tee "$LOG_FILE"
echo "日志文件: $LOG_FILE" | tee -a "$LOG_FILE"

# 清理可能的残留
rm -f /tmp/build_err_output.log

# 运行编译，捕获所有输出
{
    source build/envsetup.sh
    lunch aosp_x86_64-ap2a-userdebug
    m --skip-soong-tests 2>&1
} > /tmp/build_err_output.log 2>&1

EXIT_CODE=$?
echo "" | tee -a "$LOG_FILE"
echo "=== 编译退出码: $EXIT_CODE ===" | tee -a "$LOG_FILE"
echo "=== 完整输出已保存到: /tmp/build_err_output.log ===" | tee -a "$LOG_FILE"
echo "=== 输出末尾100行 ===" | tee -a "$LOG_FILE"
tail -100 /tmp/build_err_output.log | tee -a "$LOG_FILE"
echo "" | tee -a "$LOG_FILE"
echo "=== 错误信息 ===" | tee -a "$LOG_FILE"
grep -iE 'error|failed|panic|fatal|undefined|not found|cannot' /tmp/build_err_output.log | tail -30 | tee -a "$LOG_FILE"

echo ""
echo "完成。完整日志: /tmp/build_err_output.log"
