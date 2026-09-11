#!/usr/bin/env python3
"""Sync remaining repos (skip chromium-webview, handled by GitHub script)."""
import subprocess
import time
import os
import re
from datetime import datetime

AOSP_ROOT = '/root/aosp'
LOG_FILE = '/root/sync_final2.log'
MAX_RETRIES = 3
TIMEOUT = 14400  # 4 hours per repo

def log(msg):
    ts = datetime.now().strftime('%Y-%m-%d %H:%M:%S')
    line = f"[{ts}] {msg}"
    print(line, flush=True)
    with open(LOG_FILE, 'a') as f:
        f.write(line + '\n')

def get_remaining_repos():
    """Get list of empty + missing repos (excluding chromium-webview)."""
    result = subprocess.run(['python3', '/root/scan_empty.py'],
                          capture_output=True, text=True, timeout=120)
    repos = []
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
            if stripped.startswith('external/') or stripped.startswith('packages/') or \
               stripped.startswith('prebuilts/') or stripped.startswith('kernel/') or \
               stripped.startswith('frameworks/') or stripped.startswith('hardware/') or \
               stripped.startswith('system/') or stripped.startswith('tools/') or \
               stripped.startswith('trusty/') or stripped.startswith('art/') or \
               stripped.startswith('bionic/') or stripped.startswith('dalvik/'):
                if stripped != 'external/chromium-webview':
                    repos.append(stripped)

    # Also get empty repos
    result2 = subprocess.run(['python3', '/root/scan_empty_list.py'],
                           capture_output=True, text=True, timeout=120)
    if result2.returncode == 0:
        for line in result2.stdout.splitlines():
            stripped = line.strip()
            if stripped and stripped != 'external/chromium-webview' and stripped not in repos:
                repos.append(stripped)

    return repos

def run_repo_sync(repo, attempt):
    """Sync a single repo with retry."""
    env = os.environ.copy()
    env['PATH'] = '/root/bin:/usr/bin:/bin:/usr/local/bin:' + env.get('PATH', '')
    cmd = ['repo', 'sync', '-c', '--no-tags', '--no-clone-bundle', '-j1', repo]
    try:
        result = subprocess.run(cmd, cwd=AOSP_ROOT, env=env,
                              capture_output=True, text=True, timeout=TIMEOUT)
        if result.returncode == 0:
            log(f"  OK: {repo}")
            return True
        else:
            err = result.stderr.strip().splitlines()[-1] if result.stderr else 'unknown'
            out = result.stdout.strip().splitlines()[-1] if result.stdout else ''
            log(f"  FAILED (attempt {attempt}): {repo} - {err}")
            if out:
                log(f"    stdout: {out}")
            return False
    except subprocess.TimeoutExpired:
        log(f"  TIMEOUT (attempt {attempt}): {repo} after {TIMEOUT}s")
        return False
    except Exception as e:
        log(f"  ERROR (attempt {attempt}): {repo} - {e}")
        return False

def main():
    log("=== sync_final2 started (skip chromium-webview) ===")

    iteration = 0
    while True:
        iteration += 1
        repos = get_remaining_repos()
        # Filter out chromium-webview
        repos = [r for r in repos if 'chromium-webview' not in r]

        if not repos:
            log(f"Iteration {iteration}: No repos remaining (excluding chromium-webview)!")
            break

        log(f"Iteration {iteration}: {len(repos)} repos to sync")
        for i, repo in enumerate(repos, 1):
            log(f"[{i}/{len(repos)}] Syncing: {repo}")
            for attempt in range(1, MAX_RETRIES + 1):
                if run_repo_sync(repo, attempt):
                    break
                if attempt < MAX_RETRIES:
                    wait = 30 * attempt
                    log(f"  Waiting {wait}s before retry...")
                    time.sleep(wait)
            time.sleep(3)

        # Check again
        repos = get_remaining_repos()
        repos = [r for r in repos if 'chromium-webview' not in r]
        if not repos:
            log("All repos synced (except chromium-webview)!")
            break
        else:
            log(f"Still {len(repos)} repos remaining, starting iteration {iteration + 1}")
            time.sleep(60)  # Wait before next iteration

    # Final check
    log("=== Final check ===")
    result = subprocess.run(['python3', '/root/scan_empty.py'],
                          capture_output=True, text=True, timeout=120)
    for line in result.stdout.splitlines()[:5]:
        log(f"  {line}")

    log("=== sync_final2 complete ===")

if __name__ == '__main__':
    main()
