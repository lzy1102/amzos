#!/usr/bin/env python3
"""
自动创建缺失的API文件
运行编译，解析缺失API文件错误，创建空文件，重复直到没有错误
"""
import os
import re
import subprocess

AOSP_ROOT = "/root/aosp"
MAX_ITERATIONS = 10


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


def parse_missing_api_files(output):
    """从编译输出中解析缺失的API文件路径"""
    pattern = r'Current api file "([^"]+)" doesn\'t exist'
    matches = re.findall(pattern, output)
    return set(matches)


def create_api_files(missing_files):
    """创建缺失的API文件"""
    created = 0
    for filepath in missing_files:
        full_path = os.path.join(AOSP_ROOT, filepath)
        if not os.path.exists(full_path):
            os.makedirs(os.path.dirname(full_path), exist_ok=True)
            with open(full_path, "w") as f:
                f.write("")  # 创建空文件
            print(f"  创建: {filepath}")
            created += 1
    return created


def main():
    print("=== 自动创建缺失API文件 ===")

    for iteration in range(MAX_ITERATIONS):
        print(f"\n--- 迭代 {iteration + 1}/{MAX_ITERATIONS} ---")

        # 运行编译
        print("运行编译...")
        output = run_build()

        # 解析缺失API文件
        missing = parse_missing_api_files(output)
        if not missing:
            print("✓ 没有缺失的API文件！")

            # 检查是否有其他错误
            if "soong bootstrap failed" in output:
                print("仍有soong bootstrap错误（非API文件相关）：")
                for line in output.split("\n"):
                    if "error:" in line or "FAILED" in line:
                        print(f"  {line.strip()}")
                continue
            elif "failed to build" in output.lower():
                print("编译失败，但有其他类型的错误：")
                print("\n".join(output.split("\n")[-30:]))
                break
            else:
                print("编译可能成功！")
                print("\n".join(output.split("\n")[-20:]))
                break

        print(f"发现 {len(missing)} 个缺失API文件")
        count = create_api_files(missing)
        print(f"已创建 {count} 个API文件")

    print("\n=== 完成 ===")


if __name__ == "__main__":
    main()
