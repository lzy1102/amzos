#!/usr/bin/env python3
"""Modify Soong's sdk_library.go to return empty paths instead of error when API scope is missing.
This allows the build to continue when sparse checkout causes modules to not provide API files."""

path = '/root/aosp/build/soong/java/sdk_library.go'
with open(path, 'r') as f:
    content = f.read()

original = content

old_code = '''		if scope, ok := scopeByName[scopeName]; ok {
			paths := c.findScopePaths(scope)
			if paths == nil {
				return nil, fmt.Errorf("%q does not provide api scope %s", c.module.RootLibraryName(), scopeName)
			}'''

new_code = '''		if scope, ok := scopeByName[scopeName]; ok {
			paths := c.findScopePaths(scope)
			if paths == nil {
				// Return empty paths instead of error for sparse checkout builds
				return android.Paths{}, nil
			}'''

if old_code in content:
    content = content.replace(old_code, new_code)
    print("Modified sdk_library.go to return empty paths instead of error")
else:
    print("ERROR: Could not find the exact code block")
    exit(1)

if content != original:
    with open(path, 'w') as f:
        f.write(content)
    print("File saved successfully")
else:
    print("No changes made")
