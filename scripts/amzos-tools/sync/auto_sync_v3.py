#!/usr/bin/env python3
"""Auto-fix corrupted repos and re-run repo sync until all done.
v3: Python version with reliable corrupted repo detection.

Strategy:
- Use TUNA mirror (avoid USTC 429)
- -j1 (single thread, gentle on mirror)
- Detect 'checkout' failures and remove those repos before next iteration
- 429 detection -> wait 30 min
- No --fail-fast (let it try all repos each pass, collect all checkout errors)
"""
import os
import re
import subprocess
import time
import sys

AOSP_ROOT = '/root/aosp'
TAG = 'refs/tags/android-14.0.0_r73'
TUNA_BASE = 'https://aosp.tuna.tsinghua.edu.cn'
LOG_FILE = '/root/auto_sync_v3.log'
MAX_ITERATIONS = 30

def log(msg):
    line = f"[{time.strftime('%Y-%m-%d %H:%M:%S')}] {msg}"
    print(line, flush=True)
    with open(LOG_FILE, 'a') as f:
        f.write(line + '\n')

def run_cmd(cmd, cwd=AOSP_ROOT, timeout=None):
    """Run command, return (returncode, stdout, stderr)."""
    try:
        result = subprocess.run(cmd, cwd=cwd, capture_output=True, text=True, timeout=timeout)
        return result.returncode, result.stdout, result.stderr
    except subprocess.TimeoutExpired:
        return -1, '', 'Timeout'
    except Exception as e:
        return -2, '', str(e)

def get_remaining_count():
    """Count empty + missing repos."""
    out = subprocess.run(['python3', '/root/scan_empty.py'],
                        capture_output=True, text=True, timeout=120)
    for line in out.stdout.splitlines():
        if 'Total remaining' in line:
            m = re.search(r'Total remaining:\s*(\d+)', line)
            if m:
                return int(m.group(1))
    return -1

def find_checkout_failures(log_content):
    """Extract repo paths from 'Cannot checkout platform/XXX' errors."""
    failures = set()
    # Pattern: error.GitError: Cannot checkout platform/external/libxml2: ...
    for m in re.finditer(r'Cannot checkout platform/([^:\s]+)', log_content):
        failures.add(m.group(1))
    # Pattern: Failing repos (checkout):\n  art\n  bionic\n...
    in_checkout = False
    for line in log_content.splitlines():
        if 'Failing repos (checkout):' in line:
            in_checkout = True
            continue
        if in_checkout:
            stripped = line.strip()
            if not stripped:
                in_checkout = False
                continue
            if stripped.startswith('Try re-running') or stripped.startswith('='):
                in_checkout = False
                continue
            failures.add(stripped)
    return failures

def fix_corrupted_repos(failures):
    """Remove corrupted repos so they can be re-cloned."""
    for repo in failures:
        repo_path = os.path.join(AOSP_ROOT, repo)
        if os.path.exists(repo_path):
            log(f"  Removing corrupted: {repo}")
            subprocess.run(['rm', '-rf', repo_path], timeout=60)

def wait_for_sync_finish():
    """Wait for any running repo sync to finish."""
    while True:
        result = subprocess.run(['pgrep', '-f', 'main.py.*sync'],
                              capture_output=True, text=True)
        if result.returncode != 0:
            break
        time.sleep(30)

def run_repo_sync():
    """Run repo sync -j1 (no --fail-fast, let it try all repos)."""
    log("  Starting repo sync -j1...")
    cmd = ['repo', 'sync', '-c', '--no-tags', '--no-clone-bundle', '-j1']
    env = os.environ.copy()
    env['PATH'] = '/root/bin:/usr/bin:/bin:/usr/local/bin:' + env.get('PATH', '')

    # Collect output
    all_output = []
    try:
        proc = subprocess.Popen(cmd, cwd=AOSP_ROOT, env=env,
                              stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
        # Read output with timeout
        start_time = time.time()
        max_time = 43200  # 12 hours max per sync
        while True:
            line = proc.stdout.readline()
            if not line and proc.poll() is not None:
                break
            if line:
                stripped = line.rstrip()
                all_output.append(stripped)
                # Log important lines
                if any(k in stripped for k in ['error', 'Error', '429', 'fatal', 'Failing', 'checkout']):
                    log(f"    {stripped}")
            if time.time() - start_time > max_time:
                proc.terminate()
                log("  Sync timed out after 2 hours")
                break
    except Exception as e:
        log(f"  Sync exception: {e}")

    output_text = '\n'.join(all_output)
    # Save full output to separate file
    with open('/root/repo_sync_last_output.log', 'w') as f:
        f.write(output_text)
    return output_text

def switch_to_tuna():
    """Switch manifest remote to TUNA."""
    log("Switching manifest remote to TUNA...")
    manifests_dir = os.path.join(AOSP_ROOT, '.repo', 'manifests')
    run_cmd(['git', 'remote', 'set-url', 'origin',
             f'{TUNA_BASE}/platform/manifest'], cwd=manifests_dir)
    run_cmd(['git', 'remote', 'set-url', 'aosp',
             f'{TUNA_BASE}/platform/manifest'], cwd=manifests_dir)
    # Update .repo/manifests.git/config
    config_file = os.path.join(AOSP_ROOT, '.repo', 'manifests.git', 'config')
    if os.path.exists(config_file):
        with open(config_file) as f:
            content = f.read()
        content = content.replace('mirrors.ustc.edu.cn/aosp', 'aosp.tuna.tsinghua.edu.cn')
        with open(config_file, 'w') as f:
            f.write(content)
    log("Remote URLs switched to TUNA")

def main():
    log("=== Auto sync v3 started ===")
    switch_to_tuna()

    for iteration in range(1, MAX_ITERATIONS + 1):
        log(f"--- Iteration {iteration} ---")

        # Wait for any previous sync
        wait_for_sync_finish()

        # Check remaining
        remaining = get_remaining_count()
        log(f"  Remaining repos: {remaining}")
        if remaining == 0:
            log("=== All repos synced! ===")
            return

        # Check last sync output for checkout failures and fix them
        last_output_file = '/root/repo_sync_last_output.log'
        if os.path.exists(last_output_file):
            with open(last_output_file) as f:
                last_output = f.read()
            failures = find_checkout_failures(last_output)
            if failures:
                log(f"  Found {len(failures)} checkout failures, removing...")
                fix_corrupted_repos(failures)

        # Run repo sync
        output = run_repo_sync()

        # Check remaining after sync
        remaining = get_remaining_count()
        log(f"  Remaining after iteration {iteration}: {remaining}")
        if remaining == 0:
            log("=== All repos synced! ===")
            return

        # Check for 429 errors
        if '429' in output:
            log("  429 rate limit detected, waiting 30 minutes...")
            time.sleep(1800)
        else:
            # Short wait between iterations
            time.sleep(60)

    final = get_remaining_count()
    log(f"=== Max iterations reached. Final remaining: {final} ===")

if __name__ == '__main__':
    main()
