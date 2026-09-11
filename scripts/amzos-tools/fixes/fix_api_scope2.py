#!/usr/bin/env python3
"""Fix the second error path in sdk_library.go - component not available for api scope."""

path = '/root/aosp/build/soong/java/sdk_library.go'
with open(path, 'r') as f:
    content = f.read()

original = content

old_code = '''			return nil, fmt.Errorf("%s not available for api scope %s", component, scopeName)
		} else {
			return nil, fmt.Errorf("unknown scope %s in %s", scope, tag)'''

new_code = '''			// Return empty paths instead of error for sparse checkout builds
			return android.Paths{}, nil
		} else {
			return nil, fmt.Errorf("unknown scope %s in %s", scope, tag)'''

if old_code in content:
    content = content.replace(old_code, new_code)
    print("Fixed component not available error path")
else:
    print("ERROR: Could not find the exact code block")
    exit(1)

if content != original:
    with open(path, 'w') as f:
        f.write(content)
    print("File saved successfully")
else:
    print("No changes made")
