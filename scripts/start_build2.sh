#!/bin/bash
# AOSP 编译启动脚本（后台运行）- 修正版
export PATH=/root/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
export USE_NINJA=true
cd /root/aosp

# 清理旧的编译日志
rm -f /root/aosp_build.log

# 启动编译（后台运行，输出到日志）
nohup bash -c '
export PATH=/root/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
cd /root/aosp
source build/envsetup.sh
lunch aosp_x86_64-ap2a-userdebug
echo "=== LUNCH DONE: TARGET_PRODUCT=$TARGET_PRODUCT ==="
echo "=== BUILD START: $(date) ==="
make -j12
echo "=== BUILD END: $(date) EXIT_CODE=$? ==="
' > /root/aosp_build.log 2>&1 &

BUILD_PID=$!
echo "编译已启动，PID=$BUILD_PID"
echo "日志文件: /root/aosp_build.log"
echo "等待30秒检查初始状态..."
sleep 30
echo "=== 日志前50行 ==="
head -50 /root/aosp_build.log
echo "=== 日志最后20行 ==="
tail -20 /root/aosp_build.log
echo "=== 进程状态 ==="
ps -p $BUILD_PID -o pid,stat,etime,cmd 2>/dev/null && echo "编译进行中..." || echo "进程已结束"
