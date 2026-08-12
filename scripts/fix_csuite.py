#!/usr/bin/env python3
# 注释掉 csuite_test 块
import re

files = [
    '/root/aosp/art/test/Android.bp',
    '/root/aosp/frameworks/base/libs/WindowManager/Shell/tests/flicker/pip/Android.bp',
]

for filepath in files:
    with open(filepath, 'r') as f:
        content = f.read()

    # 恢复之前注释的第一行
    content = content.replace('// csuite_test {', 'csuite_test {')

    # 用正则匹配整个 csuite_test { ... } 块（含嵌套大括号）
    def replace_csuite_block(match):
        block = match.group(0)
        # 注释每一行
        lines = block.split('\n')
        commented = '\n'.join('// ' + line if line.strip() else line for line in lines)
        return commented

    # 匹配 csuite_test { 开头到对应的 } 结尾（处理嵌套）
    pattern = r'csuite_test\s*\{[^{}]*(?:\{[^{}]*\}[^{}]*)*\}'
    new_content = re.sub(pattern, replace_csuite_block, content, flags=re.DOTALL)

    if new_content != content:
        with open(filepath, 'w') as f:
            f.write(new_content)
        print(f"已注释 {filepath} 中的 csuite_test 块")
    else:
        print(f"{filepath} 未找到 csuite_test 块或已处理")
