#!/usr/bin/env python3
"""检查并排除所有 device/*/kernel 仓库"""
import os
import xml.etree.ElementTree as ET

REPO_DIR = '/root/aosp/.repo'
default_xml = os.path.join(REPO_DIR, 'manifests/default.xml')
LOCAL_MANIFEST_DIR = os.path.join(REPO_DIR, 'local_manifests')
EXCLUDE_XML = os.path.join(LOCAL_MANIFEST_DIR, 'exclude.xml')

tree = ET.parse(default_xml)
root = tree.getroot()

# 收集所有项目
all_projects = []
for proj in root.findall('.//project'):
    name = proj.get('name', '')
    path = proj.get('path', name)
    all_projects.append((name, path))

# 排除模式
EXCLUDE_PATTERNS = [
    # 内核预构建
    'kernel/prebuilts/',
    # tradefed
    'platform/tools/tradefederation',
    # OpenCL CTS
    'platform/external/OpenCL-CTS',
    # 所有 device/*/kernel 仓库（ARM设备内核，x86_64不需要）
    'device/amlogic/',
    'device/google/akita-kernel',
    'device/google/akita',
    'device/google/caimito-kernel',
    'device/google/caimito',
    'device/google/comet-kernel',
    'device/google/comet',
    'device/google/felix-kernel',
    'device/google/felix',
    'device/google/lynx-kernel',
    'device/google/lynx',
    'device/google/pantah-kernel',
    'device/google/pantah',
    'device/google/raviole-kernel',
    'device/google/raviole',
    'device/google/redfin-kernel',
    'device/google/redfin',
    'device/google/bluejay-kernel',
    'device/google/bluejay',
    'device/google/oriole-kernel',
    'device/google/oriole',
    'device/google/bramble-kernel',
    'device/google/bramble',
    'device/google/sunfish-kernel',
    'device/google/sunfish',
    'device/google/coral-kernel',
    'device/google/coral',
    'device/google/redbull-kernel',
    'device/google/redbull',
    # ARM64 通用设备
    'device/generic/arm64',
    'device/generic/arm',
    'device/generic/mips',
    'device/generic/uml',
    # vendor 相关
    'vendor/',
]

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

# 检查哪些已排除的项目有未跟踪文件（会阻塞repo sync）
# 只打印排除的项目
print("\n排除的项目:")
for name, path in sorted(exclude_projects):
    # 检查项目目录是否存在
    proj_path = os.path.join('/root/aosp', path)
    exists = os.path.exists(proj_path)
    print(f"  {name} -> {path} {'(已存在)' if exists else ''}")

# 生成排除清单
os.makedirs(LOCAL_MANIFEST_DIR, exist_ok=True)
with open(EXCLUDE_XML, 'w') as f:
    f.write('<?xml version="1.0" encoding="UTF-8"?>\n')
    f.write('<manifest>\n')
    for name, path in exclude_projects:
        f.write(f'  <remove-project name="{name}" />\n')
    f.write('</manifest>\n')

print(f"\n排除清单已生成: {EXCLUDE_XML}")
