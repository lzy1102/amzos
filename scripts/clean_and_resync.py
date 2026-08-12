#!/usr/bin/env python3
"""清理所有 git/repo 进程，然后用 USTC 镜像重新启动 repo sync"""
import subprocess, os, signal, time

# 1. 杀死所有 git-remote-https 和 git fetch 进程
ps = subprocess.check_output(['ps', 'aux']).decode()
killed = 0
for line in ps.splitlines():
    if 'grep' in line:
        continue
    if 'git-remote-https' in line or 'git fetch' in line or 'repo sync' in line:
        parts = line.split()
        if len(parts) > 1:
            try:
                pid = int(parts[1])
                os.kill(pid, signal.SIGKILL)
                killed += 1
                print(f"  killed PID {pid}: {' '.join(parts[10:])[:80]}")
            except:
                pass

print(f"共杀死 {killed} 个进程")
time.sleep(3)

# 2. 确认清理
ps = subprocess.check_output(['ps', 'aux']).decode()
remaining = sum(1 for l in ps.splitlines() if 'git-remote-https' in l and 'grep' not in l)
print(f"剩余 git-remote-https 进程: {remaining}")

# 3. 重新设置 git remote URL（将 TUNA 替换为 USTC）
aosp_root = '/root/aosp'
manifest_xml = os.path.join(aosp_root, '.repo/manifests/default.xml')
if os.path.exists(manifest_xml):
    with open(manifest_xml, 'r') as f:
        content = f.read()
    if 'aosp.tuna.tsinghua.edu.cn' in content:
        content = content.replace('aosp.tuna.tsinghua.edu.cn', 'mirrors.ustc.edu.cn/aosp')
        with open(manifest_xml, 'w') as f:
            f.write(content)
        print("manifest URL 已从 TUNA 切换到 USTC")
    else:
        print("manifest URL 已是 USTC（或未知）")

# 4. 重新启动 repo sync（USTC 镜像，j4）
print("\n启动 repo sync (USTC, j4)...")
os.chdir(aosp_root)
os.environ['PATH'] = '/root/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin'
os.environ['REPO_URL'] = 'https://mirrors.ustc.edu.cn/aosp/git-repo/'

# 启动 repo sync
proc = subprocess.Popen(
    ['repo', 'sync', '-c', '-j4', '--no-tags', '--no-clone-bundle'],
    stdout=open('/root/repo_sync3.log', 'w'),
    stderr=subprocess.STDOUT
)
print(f"repo sync 已启动, PID={proc.pid}")
print(f"日志文件: /root/repo_sync3.log")
