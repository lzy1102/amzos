#!/bin/bash
# 后台克隆 frameworks/base，使用 nohup 完全脱离 SSH session
TAG="android-14.0.0_r73"
BASE="https://mirrors.ustc.edu.cn/aosp"

# 优化 git 配置
git config --global http.postBuffer 1048576000
git config --global http.version HTTP/1.1
git config --global core.compression 0
git config --global http.lowSpeedLimit 1000
git config --global http.lowSpeedTime 1800

# 清理旧目录
rm -rf /root/aosp/frameworks/base

# 写入日志脚本
cat > /root/run_clone_fb.sh << 'EOF'
#!/bin/bash
TAG="android-14.0.0_r73"
LOG="/root/clone_fb.log"
echo "=== 开始克隆 frameworks/base $(date) ===" > $LOG

# 尝试 USTC
git clone --depth=1 --branch "$TAG" \
    https://mirrors.ustc.edu.cn/aosp/platform/frameworks/base \
    /root/aosp/frameworks/base >> $LOG 2>&1

if [ $? -eq 0 ] && [ -n "$(ls -A /root/aosp/frameworks/base 2>/dev/null)" ]; then
    sz=$(du -sh /root/aosp/frameworks/base | awk '{print $1}')
    files=$(ls /root/aosp/frameworks/base | wc -l)
    echo "" >> $LOG
    echo "✓ USTC 成功! 大小: $sz, 文件数: $files" >> $LOG
    echo "DONE:USTC" >> $LOG
    exit 0
fi

echo "USTC失败，尝试TUNA..." >> $LOG
rm -rf /root/aosp/frameworks/base
git clone --depth=1 --branch "$TAG" \
    https://aosp.tuna.tsinghua.edu.cn/platform/frameworks/base \
    /root/aosp/frameworks/base >> $LOG 2>&1

if [ $? -eq 0 ] && [ -n "$(ls -A /root/aosp/frameworks/base 2>/dev/null)" ]; then
    sz=$(du -sh /root/aosp/frameworks/base | awk '{print $1}')
    files=$(ls /root/aosp/frameworks/base | wc -l)
    echo "" >> $LOG
    echo "✓ TUNA 成功! 大小: $sz, 文件数: $files" >> $LOG
    echo "DONE:TUNA" >> $LOG
    exit 0
fi

echo "TUNA也失败" >> $LOG
echo "DONE:FAILED" >> $LOG
exit 1
EOF
chmod +x /root/run_clone_fb.sh

# 使用 setsid 完全脱离 session
setsid nohup /root/run_clone_fb.sh > /dev/null 2>&1 &
echo "克隆已在后台启动 (PID: $!)"
echo "查看日志: ssh root@192.168.3.70 'tail -f /root/clone_fb.log'"

# 等待10秒确认启动
sleep 10
if [ -f /root/clone_fb.log ]; then
    echo ""
    echo "=== 日志 ==="
    cat /root/clone_fb.log
else
    echo "日志文件还未生成"
fi
