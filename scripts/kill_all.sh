#!/bin/bash
# 强制杀死所有相关进程
for pid in $(ps aux | grep -E 'repo|git-remote|git fetch|main.py' | grep -v grep | awk '{print $2}'); do
    kill -9 $pid 2>/dev/null
done
sleep 3
COUNT=$(ps aux | grep -E 'repo|git-remote|git fetch|main.py' | grep -v grep | wc -l)
echo "剩余进程数: $COUNT"
