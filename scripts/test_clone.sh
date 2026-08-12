#!/bin/bash
# 后台测试 git clone
pkill -9 -f 'repo.*sync' 2>/dev/null
pkill -9 -f 'git-remote' 2>/dev/null
pkill -9 -f 'git fetch' 2>/dev/null
sleep 2

# 测试克隆小仓库
cd /tmp
rm -rf test_clone
nohup git clone --depth=1 https://mirrors.ustc.edu.cn/aosp/system/sepolicy /tmp/test_clone > /tmp/clone_test.log 2>&1 &
CLONE_PID=$!
echo "Clone PID: $CLONE_PID"

# 等待60秒
sleep 60
echo ""
echo "=== 60秒后 ==="
if ps -p $CLONE_PID > /dev/null; then
    echo "  clone 还在运行"
else
    echo "  clone 已完成/退出"
fi
echo ""
echo "=== 日志 ==="
cat /tmp/clone_test.log
echo ""
echo "=== 目录大小 ==="
du -sh /tmp/test_clone 2>/dev/null
ls /tmp/test_clone 2>/dev/null | head -5
