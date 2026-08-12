#!/usr/bin/env python3
"""
自动检测并创建缺失的defaults模块stub定义
运行编译，解析错误，创建stubs，重复直到没有新的缺失模块
"""
import os
import re
import subprocess
import sys

AOSP_ROOT = "/root/aosp"
STUB_FILE = os.path.join(AOSP_ROOT, "build/soong/stub_defaults/Android.bp")
MAX_ITERATIONS = 10

# defaults模块类型映射
# 根据引用的模块类型推断defaults类型
DEFAULTS_TYPE_MAP = {
    # CC类模块 -> cc_defaults
    "cc_library": "cc_defaults",
    "cc_library_shared": "cc_defaults",
    "cc_library_static": "cc_defaults",
    "cc_library_headers": "cc_defaults",
    "cc_binary": "cc_defaults",
    "cc_test": "cc_defaults",
    "cc_fuzz": "cc_defaults",
    "cc_defaults": "cc_defaults",
    "prebuilt_library": "cc_defaults",
    # Java类模块 -> java_defaults
    "java_library": "java_defaults",
    "java_library_static": "java_defaults",
    "java_defaults": "java_defaults",
    "android_test": "java_defaults",
    "android_app": "java_defaults",
    "android_test_app": "java_defaults",
    "java_sdk_library": "java_defaults",
    # APEX模块 -> apex_defaults
    "apex": "apex_defaults",
    "apex_defaults": "apex_defaults",
}

# 已知的defaults类型（用于无法推断时）
GENERIC_CC_DEFAULTS = [
    "apex-lowest-min-sdk-version",
    "vhalclient_defaults",
    "deqp_and_deps_defaults",
    "deqp_glslang_defaults",
    "crosvm_defaults",
    "elfutils_transitive_defaults",
    "neuralnetworks_cl_defaults",
    "neuralnetworks_utils_defaults",
    "libgfxstream_guest_cc_defaults",
    "libnetworkstackutilsjni_deps",
]

GENERIC_JAVA_DEFAULTS = [
    "cts_defaults",
    "cts_support_defaults",
    "mts-target-sdk-version-current",
    "framework-system-server-module-defaults",
    "framework-sources-module-defaults",
    "framework-module-defaults",
    "framework-wifi-test-defaults",
    "non-updatable-framework-module-defaults",
]

GENERIC_APEX_DEFAULTS = [
    "t-launched-apex-module",
    "s-launched-apex-module",
]


def run_build():
    """运行编译并捕获输出"""
    cmd = """
    cd /root/aosp
    export PATH="/root/bin:$PATH"
    source build/envsetup.sh > /dev/null 2>&1
    lunch aosp_x86_64-ap2a-userdebug > /dev/null 2>&1
    m --skip-soong-tests 2>&1
    """
    result = subprocess.run(
        ["bash", "-c", cmd],
        capture_output=True,
        text=True,
        timeout=120
    )
    return result.stdout + result.stderr


def parse_missing_modules(output):
    """从编译输出中解析缺失的模块名"""
    pattern = r'depends on undefined module "([^"]+)"'
    matches = re.findall(pattern, output)
    return set(matches)


def get_existing_stubs():
    """读取已有的stub定义"""
    if not os.path.exists(STUB_FILE):
        return set()
    with open(STUB_FILE, "r") as f:
        content = f.read()
    pattern = r'name:\s*"([^"]+)"'
    return set(re.findall(pattern, content))


def create_stubs(missing_modules, existing_stubs):
    """为缺失的模块创建stub定义"""
    new_modules = missing_modules - existing_stubs
    if not new_modules:
        return 0

    # 确保目录存在
    os.makedirs(os.path.dirname(STUB_FILE), exist_ok=True)

    # 读取已有内容
    if os.path.exists(STUB_FILE):
        with open(STUB_FILE, "r") as f:
            content = f.read()
    else:
        content = """// === STUB DEFAULTS ===
// 这些defaults模块的定义在空检出的仓库中
// 创建stub以解除编译阻塞
// 当对应仓库完整同步后，这些stub可删除

"""

    # 为每个新模块创建stub
    additions = []
    for module in sorted(new_modules):
        # 推断defaults类型
        if module in GENERIC_CC_DEFAULTS:
            defaults_type = "cc_defaults"
        elif module in GENERIC_JAVA_DEFAULTS:
            defaults_type = "java_defaults"
        elif module in GENERIC_APEX_DEFAULTS:
            defaults_type = "apex_defaults"
        elif "apex" in module and "module" in module:
            defaults_type = "apex_defaults"
        elif "framework" in module or "cts" in module or "mts" in module:
            defaults_type = "java_defaults"
        else:
            # 默认使用cc_defaults（最通用）
            defaults_type = "cc_defaults"

        stub = f"""{defaults_type} {{
    name: "{module}",
}}

"""
        additions.append(stub)
        print(f"  + {defaults_type}: {module}")

    # 追加到文件
    with open(STUB_FILE, "a") as f:
        f.write("\n// === 自动生成的stubs ===\n\n")
        for stub in additions:
            f.write(stub)

    return len(new_modules)


def main():
    print("=== 自动创建缺失defaults模块stub ===")

    for iteration in range(MAX_ITERATIONS):
        print(f"\n--- 迭代 {iteration + 1}/{MAX_ITERATIONS} ---")

        # 运行编译
        print("运行编译...")
        output = run_build()

        # 解析缺失模块
        missing = parse_missing_modules(output)
        if not missing:
            print("✓ 没有缺失的模块！编译可能成功或遇到其他错误。")
            # 检查是否是soong bootstrap错误
            if "soong bootstrap failed" in output:
                print("仍有soong bootstrap错误，但不是缺失模块：")
                # 打印错误
                for line in output.split("\n"):
                    if "error:" in line or "FAILED" in line:
                        print(f"  {line.strip()}")
                continue
            else:
                print("编译输出末尾：")
                print("\n".join(output.split("\n")[-20:]))
                break

        print(f"发现 {len(missing)} 个缺失模块: {', '.join(sorted(missing))}")

        # 获取已有stubs
        existing = get_existing_stubs()

        # 创建新stubs
        count = create_stubs(missing, existing)
        if count == 0:
            print("没有新的stubs需要创建（所有缺失模块已有stub）")
            print("可能有其他错误...")
            for line in output.split("\n"):
                if "error:" in line or "FAILED" in line:
                    print(f"  {line.strip()}")
            break

        print(f"已创建 {count} 个新stub")

    print("\n=== 完成 ===")


if __name__ == "__main__":
    main()
