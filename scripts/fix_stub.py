#!/usr/bin/env python3
"""修复stub_defaults中的引号问题并添加缺失的defaults"""
import re

FILE = "/root/aosp/build/soong/stub_defaults/Android.bp"

with open(FILE, "r") as f:
    content = f.read()

# 修复name字段缺失引号的问题
# 匹配 name: xxx, 或 name: xxx} 但不匹配已经有引号的
content = re.sub(r'name:\s*([a-zA-Z_][a-zA-Z0-9_.]*)([,\}])',
                 r'name: "\1"\2', content)

# 检查aconfig_lib_cc_static_link.defaults是否存在
if 'aconfig_lib_cc_static_link' not in content:
    content += '''
// === aconfig defaults stub ===
cc_defaults {
    name: "aconfig_lib_cc_static_link.defaults",
}
'''

with open(FILE, "w") as f:
    f.write(content)

print("修复完成")
print("=== 最后200字符 ===")
print(content[-200:])
