#!/usr/bin/env python3
"""收集所有缺失的_interface模块并创建stub"""
import re
import subprocess
import os

AOSP_ROOT = "/root/aosp"
BP_FILE = os.path.join(AOSP_ROOT, "frameworks/base/media/Android.bp")

# 1. 运行编译获取所有错误
print("=== 运行编译获取错误 ===")
result = subprocess.run(
    ["bash", "-c", "cd /root/aosp && source build/envsetup.sh && lunch aosp_x86_64-ap2a-userdebug && m -j12 2>&1 | head -200"],
    capture_output=True, text=True, timeout=120
)
output = result.stdout + result.stderr

# 2. 解析缺失的_interface模块
missing_interfaces = set()
for line in output.split('\n'):
    # 匹配 "depends on undefined module "xxx_interface""
    match = re.search(r'undefined module "([^"]+_interface)"', line)
    if match:
        missing_interfaces.add(match.group(1))
    # 匹配 "depends on undefined module "xxx.types""
    match = re.search(r'undefined module "([^"]+\.types)"', line)
    if match:
        missing_interfaces.add(match.group(1))

print(f"\n=== 缺失的interface模块 ({len(missing_interfaces)}) ===")
for m in sorted(missing_interfaces):
    print(f"  {m}")

# 3. 为每个缺失的interface创建stub
with open(BP_FILE, "r") as f:
    content = f.read()

stubs_added = []
for iface in sorted(missing_interfaces):
    # 检查是否已定义
    pattern = f'name: "{iface}"'
    if pattern in content:
        print(f"  已存在: {iface}")
        continue

    # 从模块名推导aidl路径
    # android.media.audio.common.types -> android/media/audio/common
    # android.media.soundtrigger.types -> android/media/soundtrigger
    aidl_path = iface.replace(".", "/")
    # 移除最后的 .types 或 _interface
    if aidl_path.endswith(".types"):
        aidl_path = aidl_path[:-6]
    elif aidl_path.endswith("_interface"):
        aidl_path = aidl_path[:-10]

    # 创建aidl目录和占位文件
    aidl_dir = os.path.join(AOSP_ROOT, "frameworks/base/media/aidl", aidl_path)
    os.makedirs(aidl_dir, exist_ok=True)

    # 创建一个占位aidl文件
    parcelable_name = "StubType"
    aidl_file = os.path.join(aidl_dir, f"{parcelable_name}.aidl")
    if not os.path.exists(aidl_file):
        package = iface.replace("_interface", "").replace(".types", "")
        aidl_content = f'''// Stub AIDL for {iface}
package {package};

parcelable {parcelable_name} {{
    int stubField;
}}
'''
        with open(aidl_file, "w") as f:
            f.write(aidl_content)

    # 添加aidl_interface定义
    stub_def = f'''
// === Stub: {iface} aidl_interface ===
aidl_interface {{
    name: "{iface}",
    host_supported: true,
    vendor_available: true,
    double_loadable: true,
    local_include_dir: "aidl",
    srcs: [
        "aidl/{aidl_path}/*.aidl",
    ],
    backend: {{
        cpp: {{
            enabled: false,
        }},
        java: {{
            sdk_version: "module_current",
        }},
        ndk: {{
            enabled: true,
        }},
    }},
}}
'''
    content += stub_def
    stubs_added.append(iface)

if stubs_added:
    with open(BP_FILE, "w") as f:
        f.write(content)
    print(f"\n=== 已添加 {len(stubs_added)} 个stub ===")
    for s in stubs_added:
        print(f"  {s}")
else:
    print("\n无需添加新stub")

print("\n完成")
