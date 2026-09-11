#!/usr/bin/env python3
"""Final sync: chromium-webview in parallel with other failed repos."""
import subprocess
import time
import os
import threading
from datetime import datetime

AOSP_ROOT = '/root/aosp'
LOG_FILE = '/root/sync_final.log'

def log(msg):
    ts = datetime.now().strftime('%Y-%m-%d %H:%M:%S')
    line = f"[{ts}] {msg}"
    print(line, flush=True)
    with open(LOG_FILE, 'a') as f:
        f.write(line + '\n')

def run_repo_sync(repo_list, label):
    """Sync a list of repos sequentially."""
    env = os.environ.copy()
    env['PATH'] = '/root/bin:/usr/bin:/bin:/usr/local/bin:' + env.get('PATH', '')
    for repo in repo_list:
        log(f"[{label}] Syncing: {repo}")
        cmd = ['repo', 'sync', '-c', '--no-tags', '--no-clone-bundle', '-j1', repo]
        try:
            result = subprocess.run(cmd, cwd=AOSP_ROOT, env=env,
                                  capture_output=True, text=True, timeout=3600)
            if result.returncode == 0:
                log(f"[{label}] OK: {repo}")
            else:
                err_lines = result.stderr.strip().split('\n')[-3:] if result.stderr else ['unknown']
                log(f"[{label}] FAILED: {repo} - {err_lines[-1] if err_lines else 'unknown'}")
        except subprocess.TimeoutExpired:
            log(f"[{label}] TIMEOUT: {repo}")
        except Exception as e:
            log(f"[{label}] ERROR: {repo} - {e}")
        time.sleep(3)
    log(f"[{label}] All repos in batch done")

def main():
    log("=== Final sync started ===")

    # Batch 1: chromium-webview alone (large repo)
    webview_repos = ['external/chromium-webview']

    # Batch 2: all other failed repos
    other_repos = [
        'external/cronet',
        'external/dagger2',
        'external/glide',
        'external/grpc-grpc',
        'external/horologist',
        'external/linux-kselftest',
        'external/mtpd',
        'external/ppp',
        'external/python/cffi',
        'external/python/cryptography',
        'external/rust/autocxx',
        'external/rust/crates/ini',
        'external/rust/crates/json5',
        'external/rust/crates/openmls',
        'external/rust/crates/openmls_traits',
        'external/rust/crates/ron',
        'external/rust/crates/tls_codec',
        'external/rust/crates/tls_codec_derive',
        'hardware/google/trusty',
        'kernel/prebuilts/5.10/x86_64',
        'kernel/prebuilts/5.15/x86_64',
        'packages/modules/Cronet',
        'packages/modules/NetworkPermissionConfig',
        'packages/modules/TestModule',
        'packages/wallpapers/ImageWallpaper',
        'prebuilts/module_sdk/CrashRecovery',
        'prebuilts/module_sdk/Profiling',
        'prebuilts/module_sdk/art',
        'system/extras',
        'system/iorap',
        'tools/lint_checks',
        'trusty/interfaces',
    ]

    # Also get missing repos
    log("Scanning for missing repos...")
    result = subprocess.run(['python3', '/root/scan_empty.py'],
                          capture_output=True, text=True, timeout=120)
    missing_repos = []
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
               stripped.startswith('trusty/'):
                if stripped not in other_repos and stripped != 'external/chromium-webview':
                    missing_repos.append(stripped)

    if missing_repos:
        log(f"Found {len(missing_repos)} additional missing repos: {missing_repos}")
        other_repos.extend(missing_repos)

    log(f"Total: 1 webview repo + {len(other_repos)} other repos")

    # Run both batches in parallel
    t1 = threading.Thread(target=run_repo_sync, args=(webview_repos, 'webview'))
    t2 = threading.Thread(target=run_repo_sync, args=(other_repos, 'others'))

    t1.start()
    t2.start()

    t1.join()
    t2.join()

    # Final check
    log("=== Final check ===")
    result = subprocess.run(['python3', '/root/scan_empty.py'],
                          capture_output=True, text=True, timeout=120)
    for line in result.stdout.splitlines()[:5]:
        log(f"  {line}")

    log("=== Final sync complete ===")

if __name__ == '__main__':
    main()
