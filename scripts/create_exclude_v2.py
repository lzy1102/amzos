#!/usr/bin/env python3
"""生成精确的排除清单 - 只排除大型内核预构建和不需要的设备仓库"""
import os
import xml.etree.ElementTree as ET

REPO_DIR = '/root/aosp/.repo'
MANIFEST_XML = os.path.join(REPO_DIR, 'manifest.xml')
LOCAL_MANIFEST_DIR = os.path.join(REPO_DIR, 'local_manifests')
EXCLUDE_XML = os.path.join(LOCAL_MANIFEST_DIR, 'exclude.xml')

# 解析 manifest 获取所有项目列表
# manifest.xml include 了 default.xml
default_xml = os.path.join(REPO_DIR, 'manifests/default.xml')
tree = ET.parse(default_xml)
root = tree.getroot()

all_projects = []
for proj in root.findall('.//project'):
    name = proj.get('name', '')
    path = proj.get('path', name)
    all_projects.append((name, path))

# 只排除以下大型仓库（内核预构建和不需要的设备/测试仓库）
# 这些仓库对 x86_64 模拟器编译不是必需的
EXCLUDE_PATTERNS = [
    # 内核预构建（最大的仓库，每个几GB）
    'kernel/prebuilts/',
    # ARM64 内核预构建
    'kernel/prebuilts/common-modules/',
    # tradefed 测试框架
    'platform/tools/tradefederation',
    # OpenCL CTS 测试
    'platform/external/OpenCL-CTS',
]

# 不排除任何设备仓库和vendor仓库，因为编译可能需要

# 查找匹配的项目
exclude_projects = []
for name, path in all_projects:
    for pattern in EXCLUDE_PATTERNS:
        if name.startswith(pattern) or path.startswith(pattern):
            exclude_projects.append((name, path))
            break

print(f"总项目数: {len(all_projects)}")
print(f"排除项目数: {len(exclude_projects)}")
print(f"保留项目数: {len(all_projects) - len(exclude_projects)}")
print("\n排除的项目:")
for name, path in exclude_projects:
    print(f"  {name} -> {path}")

# 生成排除清单
os.makedirs(LOCAL_MANIFEST_DIR, exist_ok=True)
with open(EXCLUDE_XML, 'w') as f:
    f.write('<?xml version="1.0" encoding="UTF-8"?>\n')
    f.write('<manifest>\n')
    for name, path in exclude_projects:
        f.write(f'  <remove-project name="{name}" />\n')
    f.write('</manifest>\n')

print(f"\n排除清单已生成: {EXCLUDE_XML}")
