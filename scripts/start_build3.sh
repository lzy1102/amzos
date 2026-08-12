#!/bin/bash
# 强制杀死所有进程并开始编译
for pid in $(ps aux | grep -E 'repo|git-remote|git fetch|main.py|sync_deps' | grep -v grep | awk '{print $2}'); do
    kill -9 $pid 2>/dev/null
done
sleep 3

export PATH=/root/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
cd /root/aosp

# 清理旧的编译产物
rm -rf out 2>/dev/null

# 启动编译
nohup bash -c '
export PATH=/root/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
cd /root/aosp
source build/envsetup.sh
lunch aosp_x86_64-ap2a-userdebug
echo "=== BUILD START: $(date) ==="
make -j12 2>&1
echo "=== BUILD END: $(date) EXIT=$? ==="
' > /root/aosp_build.log 2>&1 &

echo "编译已启动 PID=$!"
sleep 120
echo "=== 编译日志前50行 ==="
head -50 /root/aosp_build.log
echo "=== 编译日志最后30行 ==="
tail -30 /root/aosp_build.log
