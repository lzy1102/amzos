#!/usr/bin/env python3
"""Check Android.bp brace and comment balance."""
import sys

bp_file = sys.argv[1] if len(sys.argv) > 1 else '/root/aosp/packages/modules/Virtualization/microdroid/Android.bp'

with open(bp_file, 'r') as f:
    content = f.read()

opens = content.count('{')
closes = content.count('}')
print(f'Open braces: {opens}')
print(f'Close braces: {closes}')
print(f'Braces balanced: {opens == closes}')

comment_opens = content.count('/*')
comment_closes = content.count('*/')
print(f'Comment opens: {comment_opens}')
print(f'Comment closes: {comment_closes}')
print(f'Comments balanced: {comment_opens == comment_closes}')
