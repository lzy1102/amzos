#!/usr/bin/env python3
"""Switch AOSP mirror from TUNA to USTC."""
import os
import subprocess
import re

AOSP_ROOT = '/root/aosp'
OLD_MIRROR = 'aosp.tuna.tsinghua.edu.cn'
NEW_MIRROR = 'mirrors.ustc.edu.cn/aosp'

def run(cmd, cwd=None):
    return subprocess.run(cmd, cwd=cwd, capture_output=True, text=True, shell=True)

def main():
    # 1. Update manifest git config
    print("=== Updating manifest config ===")
    manifest_git = os.path.join(AOSP_ROOT, '.repo/manifests.git')
    r = run(['git', 'config', 'remote.origin.url',
             f'https://{NEW_MIRROR}/platform/manifest'],
            cwd=manifest_git)
    print(f"manifest url: {r.stdout}{r.stderr}")

    # Also update .repo/manifests.git/config directly
    config_path = os.path.join(manifest_git, 'config')
    with open(config_path, 'r') as f:
        content = f.read()
    content = content.replace(f'https://{OLD_MIRROR}/platform/manifest',
                              f'https://{NEW_MIRROR}/platform/manifest')
    with open(config_path, 'w') as f:
        f.write(content)
    print(f"Updated {config_path}")

    # 2. Update all project-objects configs
    print("\n=== Updating project-objects configs ===")
    po_dir = os.path.join(AOSP_ROOT, '.repo/project-objects')
    count = 0
    if os.path.exists(po_dir):
        for proj in os.listdir(po_dir):
            proj_path = os.path.join(po_dir, proj)
            if not os.path.isdir(proj_path):
                continue
            config_file = os.path.join(proj_path, 'config')
            if not os.path.exists(config_file):
                continue
            try:
                with open(config_file, 'r') as f:
                    content = f.read()
                if OLD_MIRROR in content:
                    new_content = content.replace(
                        f'https://{OLD_MIRROR}/',
                        f'https://{NEW_MIRROR}/')
                    with open(config_file, 'w') as f:
                        f.write(new_content)
                    count += 1
            except Exception as e:
                print(f"  Error {proj}: {e}")
    print(f"Updated {count} project-objects configs")

    # 3. Update project configs (worktrees)
    print("\n=== Updating project configs ===")
    p_dir = os.path.join(AOSP_ROOT, '.repo/projects')
    count2 = 0
    if os.path.exists(p_dir):
        for proj in os.listdir(p_dir):
            proj_path = os.path.join(p_dir, proj)
            if not os.path.isdir(proj_path):
                continue
            config_file = os.path.join(proj_path, 'config')
            if not os.path.exists(config_file):
                continue
            try:
                with open(config_file, 'r') as f:
                    content = f.read()
                if OLD_MIRROR in content:
                    new_content = content.replace(
                        f'https://{OLD_MIRROR}/',
                        f'https://{NEW_MIRROR}/')
                    with open(config_file, 'w') as f:
                        f.write(new_content)
                    count2 += 1
            except Exception as e:
                pass
    print(f"Updated {count2} project configs")

    # 4. Verify
    print("\n=== Verify ===")
    r = run(['git', '--git-dir', manifest_git, 'remote', '-v'])
    print(f"Manifest remote: {r.stdout.strip()}")

    # Check a sample project
    sample = os.path.join(po_dir, 'platform/frameworks/base.git/config')
    if os.path.exists(sample):
        r = run(['cat', sample])
        for line in r.stdout.splitlines():
            if 'url' in line.lower():
                print(f"Sample project url: {line.strip()}")

    print("\n=== Mirror switch complete ===")
    print(f"Old: https://{OLD_MIRROR}/")
    print(f"New: https://{NEW_MIRROR}/")

if __name__ == '__main__':
    main()
