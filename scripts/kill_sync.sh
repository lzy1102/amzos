#!/bin/bash
# 清理所有repo sync和git进程
echo "清理前进程数: $(ps aux | grep -E 'repo|git fetch|git-remote' | grep -v grep | wc -l)"

pkill -9 -f "repo sync" 2>/dev/null
pkill -9 -f "main.py" 2>/dev/null
pkill -9 -f "git fetch" 2>/dev/null
pkill -9 -f "git-remote-https" 2>/dev/null
pkill -9 -f "git-remote-http" 2>/dev/null
pkill -9 -f "git index-pack" 2>/dev/null

sleep 3
echo "清理后进程数: $(ps aux | grep -E 'repo|git fetch|git-remote' | grep -v grep | wc -l)"
echo "清理完成"
