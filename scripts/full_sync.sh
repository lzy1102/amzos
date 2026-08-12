#!/bin/bash
# 全量同步所有缺失仓库（浅克隆）
export PATH=/root/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
cd /root/aosp

# 优化git配置
git config --global http.postBuffer 524288000
git config --global http.version HTTP/1.1
git config --global http.lowSpeedLimit 0
git config --global http.lowSpeedTime 999999

echo "=== 开始全量同步 ==="
echo "时间: $(date)"
echo "镜像: USTC"
echo "并发: j4, 浅克隆 depth=1"

# 启动全量同步
nohup repo sync -c -j4 --no-tags --no-clone-bundle > /root/aosp_sync.log 2>&1 &
SYNC_PID=$!

echo "同步PID: $SYNC_PID"
echo "日志: /root/aosp_sync.log"

# 等待几秒检查是否正常启动
sleep 10
if ps -p $SYNC_PID > /dev/null 2>&1; then
    echo "✓ 同步进程正在运行"
    echo "=== 日志前10行 ==="
    head -10 /root/aosp_sync.log
else
    echo "✗ 同步进程已退出"
    echo "=== 日志 ==="
    cat /root/aosp_sync.log
fi
