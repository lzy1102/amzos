#!/usr/bin/env python3
"""Scan for empty and missing repos. No syncing, just reporting."""
import os

AOSP_ROOT = '/root/aosp'

def find_empty_repos(root_dir):
    empty_repos = []
    for dirpath, dirnames, filenames in os.walk(root_dir, topdown=True):
        has_git = '.git' in dirnames or '.git' in filenames
        if has_git:
            items = os.listdir(dirpath)
            non_git = [i for i in items if i != '.git']
            if len(non_git) == 0:
                empty_repos.append(dirpath)
            dirnames.clear()
    return empty_repos

# Check all top-level dirs
all_empty = []
for entry in os.listdir(AOSP_ROOT):
    if entry.startswith('.') or entry == 'out':
        continue
    search_dir = os.path.join(AOSP_ROOT, entry)
    if os.path.isdir(search_dir):
        empty = find_empty_repos(search_dir)
        all_empty.extend(empty)

# Check project.list for missing dirs
missing = []
project_list = os.path.join(AOSP_ROOT, '.repo', 'project.list')
if os.path.exists(project_list):
    with open(project_list) as f:
        for line in f:
            proj = line.strip()
            if proj:
                full = os.path.join(AOSP_ROOT, proj)
                if not os.path.exists(full):
                    missing.append(full)

print(f'Empty repos (with .git but no files): {len(all_empty)}')
print(f'Missing repos (directory does not exist): {len(missing)}')
print(f'Total remaining: {len(all_empty) + len(missing)}')

if missing:
    print('\nMissing repos (need to create + clone):')
    for m in missing:
        print(f'  {os.path.relpath(m, AOSP_ROOT)}')

# Group empty repos by top-level directory
if all_empty:
    by_top = {}
    for repo in all_empty:
        rel = os.path.relpath(repo, AOSP_ROOT)
        top = rel.split('/')[0]
        by_top.setdefault(top, []).append(rel)
    print('\nEmpty repos by top-level directory:')
    for top, repos in sorted(by_top.items()):
        print(f'  {top}: {len(repos)}')
