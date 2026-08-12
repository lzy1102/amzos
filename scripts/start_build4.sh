#!/bin/bash
# 增量编译 - 不清理out目录
# 先杀死残留的编译/同步进程
for pid in $(ps aux | grep -E 'repo|git-remote|git fetch|main.py|sync_deps|soong_build|ninja' | grep -v grep | awk '{print $2}'); do
    kill -9 $pid 2>/dev/null
done
sleep 2

export PATH=/root/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
cd /root/aosp

# 只清理soong构建缓存，保留编译产物
rm -f out/soong/build.aosp_x86_64.ninja out/soong/globs-aosp_x86_64.ninja out/build_error 2>/dev/null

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
' > /root/aosp_build4.log 2>&1 &

echo "编译已启动 PID=$!"
sleep 5
echo "=== 检查进程 ==="
ps aux | grep -E 'make|soong|ninja' | grep -v grep | head -5
