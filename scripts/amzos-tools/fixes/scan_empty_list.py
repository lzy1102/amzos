#!/usr/bin/env python3
"""List all empty repos (excluding chromium-webview) for parallel sync."""
import os

aosp = '/root/aosp'
empty = []
for root, dirs, files in os.walk(aosp):
    # Skip .repo directory
    if '/.repo' in root:
        continue
    # Check if .git exists (as file or directory)
    git_path = os.path.join(root, '.git')
    if os.path.exists(git_path):
        # Remove .git from lists
        content_files = [f for f in files if f != '.git']
        content_dirs = [d for d in dirs if d != '.git']
        if not content_files and not content_dirs:
            rel = os.path.relpath(root, aosp)
            if 'chromium-webview' not in rel:
                empty.append(rel)

empty.sort()
for r in empty:
    print(r)
print(f'Total: {len(empty)}')
