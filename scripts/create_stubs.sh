#!/bin/bash
# 为缺失的defaults模块创建stub定义
cd /root/aosp

STUB_FILE="build/soong/stub_defaults/Android.bp"

mkdir -p "$(dirname "$STUB_FILE")"

cat > "$STUB_FILE" << 'EOF'
// === STUB DEFAULTS ===
// 这些defaults模块的定义在空检出的仓库中（cts, packages/services/Car, prebuilts/module_sdk/Media等）
// 创建stub以解除编译阻塞
// 当对应仓库完整同步后，这些stub可删除

// === Java defaults (用于java_library, android_test等) ===
java_defaults {
    name: "cts_defaults",
}

java_defaults {
    name: "mts-target-sdk-version-current",
}

java_defaults {
    name: "framework-system-server-module-defaults",
}

java_defaults {
    name: "framework-sources-module-defaults",
}

// === CC defaults (用于cc_library, cc_binary, cc_library_headers等) ===
cc_defaults {
    name: "apex-lowest-min-sdk-version",
}

cc_defaults {
    name: "vhalclient_defaults",
}

cc_defaults {
    name: "deqp_and_deps_defaults",
}

cc_defaults {
    name: "deqp_glslang_defaults",
}

// === Media module SDK defaults (prebuilts/module_sdk/Media 为空) ===
cc_defaults {
    name: "latest_android_media_audio_common_types_cpp_export_shared",
}

cc_defaults {
    name: "latest_android_media_audio_common_types_cpp_shared",
}

cc_defaults {
    name: "latest_android_media_audio_common_types_import_interface",
}
EOF

echo "已创建stub定义: $STUB_FILE"
echo ""
echo "=== 文件内容 ==="
cat "$STUB_FILE"
