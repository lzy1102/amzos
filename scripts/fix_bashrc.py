#!/usr/bin/env python3
# 修复 .bashrc 中的 PATH 设置
with open('/root/.bashrc', 'r') as f:
    lines = f.readlines()

fixed = False
for i, line in enumerate(lines):
    # 匹配错误的 export PATH=/root/bin: 行（不包含 $PATH）
    if 'export PATH=' in line and '/root/bin' in line and '$PATH' not in line:
        lines[i] = 'export PATH="/root/bin:$PATH"\n'
        print(f"Fixed line {i+1}: {lines[i].strip()}")
        fixed = True
        break

if fixed:
    with open('/root/.bashrc', 'w') as f:
        f.writelines(lines)
    print("PATH 已修复")
else:
    print("未找到需要修复的行")

# 验证
print("\n=== 修复后的相关行 ===")
with open('/root/.bashrc', 'r') as f:
    for i, line in enumerate(f, 1):
        if 'export PATH' in line or '/root/bin' in line:
            print(f"{i}: {line.rstrip()}")
