#!/usr/bin/env python3
"""Clone remaining repos directly with git clone --depth=1, alternating mirrors."""
import subprocess
import time
import os
import json
from datetime import datetime

AOSP_ROOT = '/root/aosp'
TAG = 'android-14.0.0_r73'
LOG_FILE = '/root/sync_aggressive.log'

MIRRORS = [
    'https://mirrors.ustc.edu.cn/aosp',
    'https://aosp.tuna.tsinghua.edu.cn',
]

def log(msg):
    ts = datetime.now().strftime('%Y-%m-%d %H:%M:%S')
    line = f"[{ts}] {msg}"
    print(line, flush=True)
    with open(LOG_FILE, 'a') as f:
        f.write(line + '\n')

def get_empty_repos():
    """Find all empty + missing repos in AOSP tree (excluding chromium-webview)."""
    repos = set()

    # 1. Get missing repos from scan_empty.py
    result = subprocess.run(['python3', '/root/scan_empty.py'],
                          capture_output=True, text=True, timeout=120)
    in_missing = False
    for line in result.stdout.splitlines():
        if 'Missing repos' in line:
            in_missing = True
            continue
        if in_missing:
            stripped = line.strip()
            if not stripped or stripped.startswith('Empty') or stripped.startswith('Total'):
                in_missing = False
                continue
            if '/' in stripped:
                repos.add(stripped)

    # 2. Scan for empty repos (with .git but no files) using Python
    for root, dirs, files in os.walk(AOSP_ROOT):
        # Skip .repo directory
        if '.repo' in root:
            continue
        # Check if this dir has a .git subdirectory
        if '.git' in dirs:
            # Check if directory has any files/dirs other than .git
            other_items = [d for d in dirs if d != '.git'] + files
            if len(other_items) == 0:
                rel_path = os.path.relpath(root, AOSP_ROOT)
                if rel_path != '.' and '/' in rel_path:
                    repos.add(rel_path)
        # Limit depth to avoid scanning too deep
        depth = root[len(AOSP_ROOT):].count(os.sep)
        if depth >= 5:
            dirs[:] = []  # Don't recurse deeper

    # Remove chromium-webview
    repos = {r for r in repos if 'chromium-webview' not in r}
    return sorted(repos)

def clone_repo(repo, mirror_idx):
    """Clone a single repo with git clone --depth=1."""
    mirror = MIRRORS[mirror_idx % len(MIRRORS)]
    url = f"{mirror}/platform/{repo}"
    target = os.path.join(AOSP_ROOT, repo)

    # Remove empty dir if exists
    if os.path.exists(target):
        import shutil
        shutil.rmtree(target, ignore_errors=True)

    os.makedirs(os.path.dirname(target), exist_ok=True)

    cmd = ['git', 'clone', '--depth=1', '-b', TAG, url, target]
    log(f"  Cloning from {mirror.split('//')[1].split('/')[0]}: {repo}")

    env = os.environ.copy()
    env['GIT_TERMINAL_PROMPT'] = '0'

    try:
        result = subprocess.run(cmd, capture_output=True, text=True, timeout=7200, env=env)
        if result.returncode == 0:
            # Remove .git to save space and avoid repo conflicts
            shutil_path = os.path.join(target, '.git')
            import shutil
            shutil.rmtree(shutil_path, ignore_errors=True)
            log(f"  OK: {repo}")
            return True
        else:
            err = result.stderr.strip().splitlines()[-1] if result.stderr else 'unknown'
            if '429' in err:
                log(f"  429 RATE LIMITED: {repo}")
                return '429'
            else:
                log(f"  FAILED: {repo} - {err}")
                return False
    except subprocess.TimeoutExpired:
        log(f"  TIMEOUT: {repo}")
        return False
    except Exception as e:
        log(f"  ERROR: {repo} - {e}")
        return False

def main():
    log("=== sync_aggressive started ===")

    iteration = 0
    while True:
        iteration += 1
        repos = get_empty_repos()
        if not repos:
            log(f"Iteration {iteration}: All repos synced!")
            break

        log(f"Iteration {iteration}: {len(repos)} repos to sync")
        log(f"  Repos: {', '.join(repos[:10])}{'...' if len(repos) > 10 else ''}")

        mirror_idx = 0
        ok_count = 0
        fail_count = 0

        for i, repo in enumerate(repos, 1):
            log(f"[{i}/{len(repos)}] {repo}")
            result = clone_repo(repo, mirror_idx)
            mirror_idx += 1  # Alternate mirrors

            if result == True:
                ok_count += 1
                time.sleep(30)  # Wait between repos
            elif result == '429':
                fail_count += 1
                log(f"  429 detected, waiting 10 minutes...")
                time.sleep(600)  # 10 min wait on 429
            else:
                fail_count += 1
                time.sleep(60)  # Wait 1 min on other failures

        log(f"Iteration {iteration} complete: {ok_count} OK, {fail_count} failed")

        # Check if we're making progress
        if ok_count == 0:
            log("No progress this iteration, waiting 30 minutes before retry...")
            time.sleep(1800)

    # Final check
    log("=== Final check ===")
    result = subprocess.run(['python3', '/root/scan_empty.py'],
                          capture_output=True, text=True, timeout=120)
    for line in result.stdout.splitlines()[:5]:
        log(f"  {line}")
    log("=== sync_aggressive complete ===")

if __name__ == '__main__':
    main()
