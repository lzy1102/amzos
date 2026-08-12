#!/bin/bash
# 为缺失的API文件创建空文件
cd /root/aosp

echo "=== 创建缺失的API文件 ==="

# 所有缺失的API文件
API_FILES=(
    # AppSearch
    "packages/modules/AppSearch/framework/api/test-current.txt"
    "packages/modules/AppSearch/framework/api/test-removed.txt"
    # ART
    "art/libartservice/service/api/system-current.txt"
    "art/libartservice/service/api/system-removed.txt"
    "art/libartservice/service/api/test-current.txt"
    "art/libartservice/service/api/test-removed.txt"
    # Uwb
    "packages/modules/Uwb/framework/api/test-current.txt"
    "packages/modules/Uwb/framework/api/test-removed.txt"
    # Media framework
    "packages/modules/Media/apex/framework/api/test-current.txt"
    "packages/modules/Media/apex/framework/api/test-removed.txt"
    # Media service
    "packages/modules/Media/apex/service/api/system-current.txt"
    "packages/modules/Media/apex/service/api/system-removed.txt"
    "packages/modules/Media/apex/service/api/test-current.txt"
    "packages/modules/Media/apex/service/api/test-removed.txt"
    # Connectivity
    "packages/modules/Connectivity/framework-t/api/test-current.txt"
    "packages/modules/Connectivity/framework-t/api/test-removed.txt"
    "packages/modules/Connectivity/Tethering/common/TetheringLib/api/test-current.txt"
    "packages/modules/Connectivity/Tethering/common/TetheringLib/api/test-removed.txt"
    # Permission framework
    "packages/modules/Permission/framework/api/test-current.txt"
    "packages/modules/Permission/framework/api/test-removed.txt"
    # Permission service
    "packages/modules/Permission/service/api/system-current.txt"
    "packages/modules/Permission/service/api/system-removed.txt"
    "packages/modules/Permission/service/api/test-current.txt"
    "packages/modules/Permission/service/api/test-removed.txt"
    # RemoteKeyProvisioning
    "packages/modules/RemoteKeyProvisioning/system-server/api/system-current.txt"
    "packages/modules/RemoteKeyProvisioning/system-server/api/system-removed.txt"
    "packages/modules/RemoteKeyProvisioning/system-server/api/test-current.txt"
    "packages/modules/RemoteKeyProvisioning/system-server/api/test-removed.txt"
    # apexd test
    "system/apex/apexd/apexd_testdata/apis_for_tests/test-current.txt"
    "system/apex/apexd/apexd_testdata/apis_for_tests/test-removed.txt"
    # hwui
    "frameworks/base/libs/hwui/api/test-current.txt"
    "frameworks/base/libs/hwui/api/test-removed.txt"
)

created=0
for file in "${API_FILES[@]}"; do
    if [ ! -f "$file" ]; then
        mkdir -p "$(dirname "$file")"
        touch "$file"
        echo "  创建: $file"
        created=$((created + 1))
    fi
done

echo ""
echo "已创建 $created 个API文件"
