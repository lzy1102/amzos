#!/usr/bin/env python3
"""生成激进的 exclude.xml：排除所有编译 aosp_x86_64 不需要的仓库"""
import xml.etree.ElementTree as ET

MANIFEST = '/root/aosp/.repo/manifests/default.xml'
EXCLUDE_XML = '/root/aosp/.repo/local_manifests/exclude.xml'

tree = ET.parse(MANIFEST)
root = tree.getroot()

all_projects = []
for p in root.iter('project'):
    all_projects.append(p.get('name', ''))

# 需要排除的路径前缀和名称
EXCLUDE_PREFIXES = [
    # 所有设备相关仓库（x86_64 模拟器不需要真机设备代码）
    'device/google/',  # 所有 Google 设备（Pixel 等）
    'device/amlogic/',
    'device/linaro/',
    'device/ti/',
    'device/samsung/',
    'device/lge/',
    'device/moto/',
    'device/mediatek/',
    'device/nxp/',
    'device/qcom/',
    'device/generic/arm64',  # ARM64 通用设备
    'device/generic/arm',
    'device/generic/mips',
    # 注意：device/generic/x86_64 不排除（模拟器需要）
    'device/generic/uml',
    # vendor 相关
    'vendor/',
    # CTS 和测试
    'platform/cts',
    'platform/test/',
    'kernel/tests',
    # tradefed
    'platform/tools/tradefederation',
    # ARM64 内核预构建
    'kernel/prebuilts/',
    'kernel/prebuilts/common-modules/',
    # OpenCL CTS
    'platform/external/OpenCL-CTS',
]

# 不排除的前缀（即使匹配上面的也要保留）
KEEP_PREFIXES = [
    'kernel/prebuilts/5.15/x86-64',  # x86_64 内核
    'kernel/prebuilts/5.10/x86-64',
    'kernel/prebuilts/6.1/x86-64',
    'kernel/prebuilts/6.6/x86-64',
    'kernel/prebuilts/mainline/x86-64',
    'kernel/prebuilts/common-modules/virtual-device/5.15/x86-64',
    'kernel/prebuilts/common-modules/virtual-device/5.10/x86-64',
    'kernel/prebuilts/common-modules/virtual-device/6.1/x86-64',
    'kernel/prebuilts/common-modules/virtual-device/6.6/x86-64',
    'kernel/prebuilts/common-modules/virtual-device/mainline/x86-64',
    'kernel/configs',  # 内核配置
    'platform/external/kernel-headers',  # 内核头文件
    'platform/prebuilts/qemu-kernel',  # QEMU 内核
]

existing = []
for name in all_projects:
    should_exclude = False
    for prefix in EXCLUDE_PREFIXES:
        if name.startswith(prefix) or prefix in name:
            should_exclude = True
            break
    # 检查是否在保留列表中
    if should_exclude:
        for keep in KEEP_PREFIXES:
            if keep in name:
                should_exclude = False
                break
    if should_exclude:
        existing.append(name)

print(f"=== 共排除 {len(existing)} 个项目 ===")
for n in existing:
    print(f"  {n}")

# 生成 exclude.xml
manifest_xml = '<?xml version="1.0" encoding="UTF-8"?>\n<manifest>\n'
for n in existing:
    manifest_xml += f'  <remove-project name="{n}" />\n'
manifest_xml += '</manifest>\n'

with open(EXCLUDE_XML, 'w') as f:
    f.write(manifest_xml)

print(f"\n=== 已生成 {EXCLUDE_XML} ===")
print(f"排除 {len(existing)} 个项目，保留 {len(all_projects) - len(existing)} 个项目")
