# 补丁 09：buildinfo.sh 生成期写入改机值

## 目标文件
`build/make/tools/buildinfo.sh`

## 定位
脚本开头，`echo` 各 `ro.*` 属性之前。

## 修改

在脚本最开头插入改机配置读取逻辑。若 `/persist/spoof/spoof_config.json` 存在，提取其中的 overrides 并覆盖默认属性值。

```bash
#!/bin/bash

# === 改机：从 persist 读取配置，覆盖 build.prop 默认值 ===
SPOOF_CFG="/persist/spoof/spoof_config.json"
SPOOF_OVERRIDES=""
if [ -f "$SPOOF_CFG" ]; then
    # 简易提取 overrides 中的 ro.* key=value（不依赖 jq）
    SPOOF_OVERRIDES=$(sed -n '/"overrides"/,/}/p' "$SPOOF_CFG" \
        | grep -o '"ro\.[^"]*": "[^"]*"' \
        | sed 's/"//g')
fi

# 辅助函数：若 overrides 含某 key 则输出改机值，否则输出默认值
spoof_or_default() {
    local key="$1"
    local default="$2"
    local line=$(echo "$SPOOF_OVERRIDES" | grep "^${key}=")
    if [ -n "$line" ]; then
        echo "${line#*=}"
    else
        echo "$default"
    fi
}
# === 改机段结束 ===

# 之后原有的 echo 语句改为使用 spoof_or_default，例如：
# echo "ro.product.model=$(spoof_or_default ro.product.model \"$device_model\")"
```

### 实际应用方式
由于 buildinfo.sh 用变量（如 `$PRODUCT_MODEL`）echo 属性，最简改法是在赋值变量后、echo 前覆盖：
```bash
# 在原有变量赋值后插入（示例）
if [ -n "$SPOOF_OVERRIDES" ]; then
    PRODUCT_MODEL=$(echo "$SPOOF_OVERRIDES" | grep "^ro.product.model=" | cut -d= -f2-)
    [ -n "$PRODUCT_MODEL" ] && echo "ro.product.model=$PRODUCT_MODEL" && continue
    # ... 对每个 ro.* 重复
fi
```

> 注：buildinfo.sh 在编译期生成 `build.prop`，此时 `/persist/` 可能无配置（首次编译）。此补丁主要服务于「OTA 后首次 boot 读 persist 配置写入 build.prop」的场景。实际运行时 ro.* 的更新主要由 `SpoofManagerService` 的 native `__system_property_update` 完成。buildinfo.sh 是补充手段，确保 build.prop 默认值即带改机值。

## 原因
让首次 boot 的 `build.prop` 即带改机值，减少运行时重写只读 `ro.*` 属性的压力。配合 native update 双保险。
