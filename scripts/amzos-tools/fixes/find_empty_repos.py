#!/usr/bin/env python3
"""Find and sync all empty git repositories in the AOSP source tree."""
import os
import subprocess
import sys
import time
import threading
from concurrent.futures import ThreadPoolExecutor, as_completed

AOSP_ROOT = '/root/aosp'
TAG = 'refs/tags/android-14.0.0_r73'
MAX_WORKERS = 4
MAX_RETRIES = 2
RETRY_DELAY = 10  # seconds

print_lock = threading.Lock()

def find_empty_repos(root_dir):
    """Find all directories with .git but no other files."""
    empty_repos = []
    for dirpath, dirnames, filenames in os.walk(root_dir, topdown=True):
        # Check if this directory has a .git entry (file or dir)
        has_git = '.git' in dirnames or '.git' in filenames
        if has_git:
            items = os.listdir(dirpath)
            non_git = [i for i in items if i != '.git']
            if len(non_git) == 0:
                empty_repos.append(dirpath)
            # Don't recurse into git repositories
            dirnames.clear()
    return empty_repos

def sync_repo(repo_path):
    """Fetch and checkout the correct tag for a repository.
    Returns (rel_path, status_str, error_msg_or_None).
    Retries on failure with backoff. Handles both empty repos (with .git)
    and missing repos (directory doesn't exist)."""
    rel_path = os.path.relpath(repo_path, AOSP_ROOT)

    # If directory doesn't exist, create it and init git
    if not os.path.exists(repo_path):
        os.makedirs(repo_path, exist_ok=True)
        try:
            subprocess.run(['git', 'init'], cwd=repo_path, capture_output=True, timeout=30)
            remote_url = f'https://mirrors.ustc.edu.cn/aosp/platform/{rel_path}'
            subprocess.run(['git', 'remote', 'add', 'aosp', remote_url],
                          cwd=repo_path, capture_output=True, timeout=30)
        except Exception as e:
            return (rel_path, 'fail', f'Init: {str(e)[:100]}')

    # Check if remote exists
    try:
        result = subprocess.run(
            ['git', 'remote'],
            cwd=repo_path,
            capture_output=True,
            text=True,
            timeout=30
        )
        if 'aosp' not in result.stdout:
            # Try to add remote
            remote_url = f'https://mirrors.ustc.edu.cn/aosp/platform/{rel_path}'
            subprocess.run(['git', 'remote', 'add', 'aosp', remote_url],
                          cwd=repo_path, capture_output=True, timeout=30)
    except Exception:
        return (rel_path, 'fail', 'remote check error')

    last_err = None
    for attempt in range(MAX_RETRIES + 1):
        try:
            if attempt > 0:
                time.sleep(RETRY_DELAY * attempt)
            # Fetch the tag
            result = subprocess.run(
                ['git', 'fetch', 'aosp', TAG],
                cwd=repo_path,
                capture_output=True,
                text=True,
                timeout=300
            )
            if result.returncode != 0:
                last_err = f"Fetch: {result.stderr[:150]}"
                # If 429 rate limit, wait longer before retry
                if '429' in result.stderr and attempt < MAX_RETRIES:
                    time.sleep(RETRY_DELAY * 3)
                    continue
                if attempt < MAX_RETRIES:
                    continue
                return (rel_path, 'fail', last_err)

            # Checkout
            result = subprocess.run(
                ['git', 'checkout', 'FETCH_HEAD'],
                cwd=repo_path,
                capture_output=True,
                text=True,
                timeout=60
            )
            if result.returncode != 0:
                last_err = f"Checkout: {result.stderr[:150]}"
                if attempt < MAX_RETRIES:
                    continue
                return (rel_path, 'fail', last_err)

            return (rel_path, 'ok', None)
        except subprocess.TimeoutExpired:
            last_err = 'Timeout'
            if attempt < MAX_RETRIES:
                continue
            return (rel_path, 'fail', last_err)
        except Exception as e:
            last_err = str(e)[:150]
            if attempt < MAX_RETRIES:
                continue
            return (rel_path, 'fail', last_err)

    return (rel_path, 'fail', last_err or 'Unknown error')

# Search for empty repos in ALL top-level directories
all_empty = []
for entry in os.listdir(AOSP_ROOT):
    if entry.startswith('.') or entry == 'out':
        continue
    search_dir = os.path.join(AOSP_ROOT, entry)
    if os.path.isdir(search_dir):
        empty = find_empty_repos(search_dir)
        all_empty.extend(empty)

# Also check .repo/projects for repos that have .git but no working directory
repo_projects = os.path.join(AOSP_ROOT, '.repo', 'project.list')
if os.path.exists(repo_projects):
    with open(repo_projects) as f:
        for line in f:
            proj_path = line.strip()
            if proj_path:
                full_path = os.path.join(AOSP_ROOT, proj_path)
                if not os.path.exists(full_path):
                    # Directory doesn't exist at all - need to create and clone
                    all_empty.append(full_path)

if not all_empty:
    print("No empty repositories found!")
    sys.exit(0)

print(f"Found {len(all_empty)} empty repositories:")
for repo in all_empty:
    print(f"  {repo}")

print(f"\nSyncing {len(all_empty)} repositories with {MAX_WORKERS} parallel workers...", flush=True)
success = 0
failed = 0
skipped = 0
done = 0
failed_repos = []

with ThreadPoolExecutor(max_workers=MAX_WORKERS) as executor:
    futures = {executor.submit(sync_repo, repo): repo for repo in all_empty}
    for future in as_completed(futures):
        rel_path, status, err = future.result()
        done += 1
        with print_lock:
            if status == 'ok':
                success += 1
                print(f"[{done}/{len(all_empty)}] OK    {rel_path}", flush=True)
            elif status == 'skip':
                skipped += 1
                print(f"[{done}/{len(all_empty)}] SKIP  {rel_path} ({err})", flush=True)
            else:
                failed += 1
                failed_repos.append(os.path.join(AOSP_ROOT, rel_path))
                print(f"[{done}/{len(all_empty)}] FAIL  {rel_path} ({err})", flush=True)

print(f"\nPass 1 done: {success} synced, {skipped} skipped, {failed} failed", flush=True)

# Retry pass for failed repos (sequential, slower but avoids rate limiting)
if failed_repos:
    print(f"\nRetrying {len(failed_repos)} failed repos sequentially...", flush=True)
    retry_success = 0
    retry_failed = 0
    for i, repo in enumerate(failed_repos):
        rel_path = os.path.relpath(repo, AOSP_ROOT)
        # Wait between retries to avoid rate limiting
        time.sleep(3)
        rp, status, err = sync_repo(repo)
        if status == 'ok':
            retry_success += 1
            print(f"[{i+1}/{len(failed_repos)}] OK    {rel_path}", flush=True)
        elif status == 'skip':
            skipped += 1
            print(f"[{i+1}/{len(failed_repos)}] SKIP  {rel_path} ({err})", flush=True)
        else:
            retry_failed += 1
            print(f"[{i+1}/{len(failed_repos)}] FAIL  {rel_path} ({err})", flush=True)
    success += retry_success
    failed = retry_failed
    print(f"\nRetry pass done: {retry_success} synced, {retry_failed} still failed", flush=True)

print(f"\nFinal: {success} synced, {skipped} skipped, {failed} failed", flush=True)
