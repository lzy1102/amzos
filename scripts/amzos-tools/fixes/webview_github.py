#!/usr/bin/env python3
"""Download chromium-webview from GitHub aosp-mirror."""
import subprocess
import os
import time
from datetime import datetime

AOSP_ROOT = '/root/aosp'
PO_DIR = os.path.join(AOSP_ROOT, '.repo/project-objects/platform/external/chromium-webview.git')
WT_DIR = os.path.join(AOSP_ROOT, 'external/chromium-webview')
GITHUB_URL = 'https://github.com/aosp-mirror/platform_external_chromium-webview.git'
TAG = 'android-14.0.0_r73'
LOG_FILE = '/root/webview_github.log'

def log(msg):
    ts = datetime.now().strftime('%Y-%m-%d %H:%M:%S')
    line = f"[{ts}] {msg}"
    print(line, flush=True)
    with open(LOG_FILE, 'a') as f:
        f.write(line + '\n')

def run(cmd, cwd=None, timeout=None):
    log(f"  CMD: {' '.join(cmd) if isinstance(cmd, list) else cmd}")
    try:
        result = subprocess.run(cmd, cwd=cwd, capture_output=True, text=True, timeout=timeout)
        if result.stdout:
            for line in result.stdout.strip().splitlines()[-5:]:
                log(f"  OUT: {line}")
        if result.stderr:
            for line in result.stderr.strip().splitlines()[-5:]:
                log(f"  ERR: {line}")
        return result.returncode
    except subprocess.TimeoutExpired:
        log(f"  TIMEOUT after {timeout}s")
        return -1
    except Exception as e:
        log(f"  ERROR: {e}")
        return -1

def main():
    log("=== chromium-webview GitHub download started ===")
    os.makedirs(PO_DIR, exist_ok=True)

    # Step 1: Add GitHub remote to bare repo
    log("Step 1: Adding GitHub remote")
    run(['git', 'remote', 'remove', 'github'], cwd=PO_DIR)
    run(['git', 'remote', 'add', 'github', GITHUB_URL], cwd=PO_DIR)

    # Step 2: Fetch from GitHub (with retries, no timeout limit)
    log("Step 2: Fetching from GitHub (this may take a while)...")
    max_retries = 5
    for attempt in range(1, max_retries + 1):
        log(f"  Attempt {attempt}/{max_retries}")
        rc = run(['git', 'fetch', 'github', '--no-tags', '--depth=1',
                  f'refs/tags/{TAG}:refs/tags/{TAG}'],
                 cwd=PO_DIR, timeout=14400)  # 4 hours max
        if rc == 0:
            log("  Fetch OK!")
            break
        else:
            log(f"  Fetch failed (rc={rc}), retrying in 60s...")
            time.sleep(60)
    else:
        log("FATAL: All fetch attempts failed")
        return

    # Step 3: Create worktree directory
    log("Step 3: Setting up worktree")
    os.makedirs(WT_DIR, exist_ok=True)

    # Initialize the worktree as a git repo linked to project-objects
    # repo uses .repo/projects for worktree admin
    projects_dir = os.path.join(AOSP_ROOT, '.repo/projects/external/chromium-webview.git')
    os.makedirs(projects_dir, exist_ok=True)

    # Init worktree repo
    run(['git', 'init'], cwd=WT_DIR)
    run(['git', 'remote', 'add', 'aosp', GITHUB_URL], cwd=WT_DIR)
    run(['git', 'config', 'core.bare', 'false'], cwd=WT_DIR)

    # Fetch the tag into worktree
    log("Step 4: Fetching tag into worktree")
    rc = run(['git', 'fetch', 'aosp', '--depth=1',
              f'refs/tags/{TAG}:refs/tags/{TAG}'],
             cwd=WT_DIR, timeout=14400)
    if rc != 0:
        log("Worktree fetch failed, trying clone approach...")
        # Fallback: direct clone
        import shutil
        shutil.rmtree(WT_DIR, ignore_errors=True)
        rc = run(['git', 'clone', '--depth=1', '--branch', TAG, GITHUB_URL, WT_DIR],
                 timeout=14400)
        if rc != 0:
            log("FATAL: Clone also failed")
            return

    # Checkout
    log("Step 5: Checkout")
    rc = run(['git', 'checkout', TAG], cwd=WT_DIR)
    if rc == 0:
        log("Checkout OK!")
    else:
        log("Checkout failed, trying reset")
        run(['git', 'reset', '--hard', TAG], cwd=WT_DIR)

    # Verify
    log("Step 6: Verify")
    result = subprocess.run(['ls', WT_DIR], capture_output=True, text=True)
    files = result.stdout.strip().splitlines()
    log(f"  Files in worktree: {len(files)}")
    if files:
        for f in files[:5]:
            log(f"    {f}")

    result = subprocess.run(['du', '-sh', WT_DIR], capture_output=True, text=True)
    log(f"  Size: {result.stdout.strip()}")

    log("=== chromium-webview download complete ===")

if __name__ == '__main__':
    main()
