#!/usr/bin/env python3
"""Disable api_versions_public module."""
import re

path = '/root/aosp/frameworks/base/api/StubLibraries.bp'
with open(path, 'r') as f:
    content = f.read()

old = 'droidstubs {\n    name: "api_versions_public",'
new = 'droidstubs {\n    name: "api_versions_public",\n    enabled: false,'

if old in content:
    content = content.replace(old, new)
    with open(path, 'w') as f:
        f.write(content)
    print('Disabled api_versions_public')
elif 'api_versions_public' in content and 'enabled: false' in content:
    print('api_versions_public already disabled')
else:
    print('ERROR: Could not find api_versions_public')
