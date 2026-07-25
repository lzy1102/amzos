# 改机参数规格文档（参数服务器开发参考）

> **用途**：本文档供独立开发「参数服务器」使用。参数服务器负责生成、存储、下发合法的改机参数集合。手机端通过 HTTP 从参数服务器拉取参数后应用。
>
> **读者**：参数服务器后端开发者
>
> **目标**：定义 75 项参数的字段名、类型、格式、生成规则、关联约束，确保生成的参数集合**合法且自洽**，能通过 App 风控检测。

---

## 目录

1. [参数总表](#一参数总表75-项)
2. [参数分组与关联约束](#二参数分组与关联约束)
3. [机型指纹库格式](#三机型指纹库格式profilesjson)
4. [参数生成规则](#四参数生成规则)
5. [参数服务器 API 建议](#五参数服务器-api-建议)
6. [校验规则](#六校验规则)
7. [完整参数示例](#七完整参数示例)
8. [数据模型（JSON Schema）](#八数据模型json-schema)

---

## 一、参数总表（75 项）

### 1.1 Build 属性（6 项）

| 字段名 | 类型 | 格式规则 | 生成规则 | 示例 |
|--------|------|---------|---------|------|
| ro.product.model | string | 机型型号，字母数字空格，1-50 字符 | 从机型库选取，与 brand/device 必须配套 | `Pixel 6` |
| ro.product.brand | string | 品牌名，小写字母，1-30 字符 | 从机型库选取 | `google` |
| ro.product.manufacturer | string | 制造商名，首字母大写，1-30 字符 | 从机型库选取 | `Google` |
| ro.product.device | string | 设备代号，小写字母数字下划线，1-30 字符 | 从机型库选取 | `oriole` |
| ro.product.name | string | 产品名，小写字母数字下划线，1-30 字符 | 通常等于 device | `oriole` |
| ro.product.board | string | 主板代号，小写字母数字下划线，1-30 字符 | 从机型库选取 | `oriole` |

### 1.2 构建信息（13 项）

| 字段名 | 类型 | 格式规则 | 生成规则 | 示例 |
|--------|------|---------|---------|------|
| ro.build.fingerprint | string | 格式 `brand/product/device:version/id/incremental:type/tags` | 由其他字段拼接，**不可随机** | `google/oriole/oriole:13/TQ3A.230805.001/10316531:user/release-keys` |
| ro.build.display.id | string | 构建版本号，字母数字点 | 从机型库选取 | `TQ3A.230805.001` |
| ro.build.description | string | 格式 `device-type version id incremental tags` | 由其他字段拼接 | `oriole-user 13 TQ3A.230805.001 10316531 release-keys` |
| ro.build.id | string | 构建 ID，字母数字点 | 同 display.id | `TQ3A.230805.001` |
| ro.build.tags | string | **必须 `release-keys`** | 固定值 | `release-keys` |
| ro.build.type | string | **必须 `user`**（userdebug 会暴露） | 固定值 | `user` |
| ro.build.product | string | 构建产品名 | 等于 device | `oriole` |
| ro.build.user | string | 构建用户名，小写字母数字连字符 | 从机型库选取 | `android-build` |
| ro.build.host | string | 构建主机名 | 从机型库选取 | `abfarm-us-west1-c-0010` |
| ro.build.date.utc | int | UTC 时间戳（秒） | 从机型库选取，与 fingerprint 的 id 配套 | `1691491200` |
| ro.build.version.codename | string | 版本代号 | 固定 `REL`（正式版） | `REL` |
| ro.build.version.incremental | string | 版本增量号，纯数字 | 从机型库选取 | `10316531` |
| ro.build.version.release | string | Android 大版本号 | 从机型库选取 | `13` |
| ro.build.version.sdk | int | SDK 版本号 | release 对应（13→33） | `33` |

### 1.3 bootimage（1 项）

| 字段名 | 类型 | 格式规则 | 生成规则 | 示例 |
|--------|------|---------|---------|------|
| ro.bootimage.build.date.utc | int | UTC 时间戳（秒） | **等于 ro.build.date.utc** | `1691491200` |

### 1.4 硬件信息（4 项）

| 字段名 | 类型 | 格式规则 | 生成规则 | 示例 |
|--------|------|---------|---------|------|
| ro.boot.hardware | string | 硬件名 | 等于 ro.product.device | `oriole` |
| ro.hardware | string | 硬件名 | 等于 ro.product.device | `oriole` |
| ro.bootloader | string | bootloader 版本，字母数字点连字符 | 从机型库选取 | `avr2-0.2-8372156` |
| ro.build.bootloader | string | 构建 bootloader | **等于 ro.bootloader** | `avr2-0.2-8372156` |

### 1.5 CPU 架构（7 项）

| 字段名 | 类型 | 格式规则 | 生成规则 | 示例 |
|--------|------|---------|---------|------|
| ro.product.cpu.abi | string | 主架构 | 从机型库选取（真机 `arm64-v8a`） | `arm64-v8a` |
| ro.product.cpu.abilist | string | 架构列表，逗号分隔 | `arm64-v8a,armeabi-v7a,armeabi` | `arm64-v8a,armeabi-v7a,armeabi` |
| ro.product.cpu.abilist32 | string | 32 位架构列表 | `armeabi-v7a,armeabi` | `armeabi-v7a,armeabi` |
| ro.product.cpu.abilist64 | string | 64 位架构列表 | `arm64-v8a` | `arm64-v8a` |
| arm64_features | string | ARM64 CPU 特性标志 | 从机型库选取 | `fp asimd evtstrm aes pmull sha1 sha2 crc32 atomics fphp asimdhp cpuid asimdrdm jscvt fcma lrcpc dcpop sha3 sm3 sm4 asimddp sha512 sve asimdfhm dit uscat ilrcpc flagm ssbs sb paca pacg dcpodp sve2 sveaes svepmull svebitperm svesha3 svesm4 flagm2 frint svei8mm svebf16 i8mm bf16 dgh` |
| arm64_variant | string | ARM64 变体 | 从机型库选取 | `cortex-a76` |
| arm_features / arm_variant | string | 32 位对应项 | 从机型库选取 | `cortex-a76` |

### 1.6 序列号（2 项）

| 字段名 | 类型 | 格式规则 | 生成规则 | 示例 |
|--------|------|---------|---------|------|
| ro.serialno | string | 序列号，大写字母数字，11-17 字符 | 随机生成，**同设备唯一** | `860170027465285` |
| ro.boot.serialno | string | 启动序列号 | **等于 ro.serialno** | `860170027465285` |

### 1.7 设备 ID（1 项）

| 字段名 | 类型 | 格式规则 | 生成规则 | 示例 |
|--------|------|---------|---------|------|
| device_id | string | Build.getID()，hex 字符串 | 随机生成 16 位 hex | `a1b2c3d4e5f67890` |

### 1.8 屏幕（2 项）

| 字段名 | 类型 | 格式规则 | 生成规则 | 示例 |
|--------|------|---------|---------|------|
| ro.sf.lcd_density | int | 屏幕密度 DPI | 从机型库选取（须与机型匹配） | `420` |
| screen_layout_size | int | 屏幕尺寸等级（1-4） | 从机型库选取 | `3` |

### 1.9 SIM 卡（6 项）— 🔴 关键

| 字段名 | 类型 | 格式规则 | 生成规则 | 示例 |
|--------|------|---------|---------|------|
| simcountryiso | string | ISO 国家码，小写 2 字母 | 按目标国家选取 | `us` |
| simoperator | string | 运营商号 MCC+MNC，5-6 位数字 | 按国家+运营商选取 | `31013` |
| simoperatorname | string | 运营商名 | 按运营商选取 | `Verizon Wireless` |
| simserialnumber | string | ICCID，19-20 位数字 | 随机生成，前缀匹配 simoperator | `8931013506820527942` |
| simstate | int | SIM 状态码 | 固定 `5`（就绪） | `5` |
| subscriberid | string | IMSI，MCC+MNC+MSIN，14-15 位数字 | 前 5-6 位匹配 simoperator，后随机 | `310137355145801` |

### 1.10 网络环境（10 项）— 🔴 关键

| 字段名 | 类型 | 格式规则 | 生成规则 | 示例 |
|--------|------|---------|---------|------|
| networkclass | int | 网络等级 | 4=4G, 5=5G | `4` |
| networkcountryiso | string | 网络国家码 | **等于 simcountryiso** | `us` |
| networkoperator | string | 网络运营商 | **等于 simoperator** | `31013` |
| networkoperatorname | string | 网络运营商名 | **等于 simoperatorname** | `Verizon Wireless` |
| networktype | int | 网络类型码 | 13=LTE, 20=NR_5G | `13` |
| networktypename | string | 网络类型名 | LTE / NR_5G | `LTE` |
| phonetype | int | 电话类型 | 1=GSM, 2=CDMA, 3=SIP | `1` |
| cid | int | 小区 ID，正整数 | 随机 1-65535 | `11427` |
| lac | int | 位置区码，正整数 | 随机 1-65535 | `5063` |
| mcc | string | 移动国家码，3 位数字 | simoperator 前 3 位 | `310` |
| mnc | string | 移动网络码，2-3 位数字 | simoperator 第 4 位起 | `13` |

### 1.11 电话标识（4 项）— 🔴 关键

| 字段名 | 类型 | 格式规则 | 生成规则 | 示例 |
|--------|------|---------|---------|------|
| imei | string | IMEI，15 位数字，Luhn 校验 | 随机生成并通过 Luhn 校验 | `860170027465285` |
| imei2 | string | 第二张 IMEI，15 位数字 | 随机生成（双卡机型） | `860170021859674` |
| meid | string | MEID，14 位 hex | 随机生成 | `86017002185967` |
| line1number | string | 本机号码，E.164 格式 | 按国家区号+随机 | `+15063707799` |

### 1.12 WiFi（3 项）— 🔴 关键

| 字段名 | 类型 | 格式规则 | 生成规则 | 示例 |
|--------|------|---------|---------|------|
| wifi_mac | string | MAC 地址，冒号分隔 | 前缀从机型库（OUI）选取，后随机 | `04:be:1d:45:e3:32` |
| wifi_ssid | string | WiFi 名称，1-32 字符 | 随机生成常见格式 | `B95006` |
| wifi_bssid | string | BSSID（路由器 MAC），冒号分隔 | 随机生成 | `04:be:1d:EF:36:4D` |

### 1.13 蓝牙（2 项）

| 字段名 | 类型 | 格式规则 | 生成规则 | 示例 |
|--------|------|---------|---------|------|
| btmacaddress | string | 蓝牙 MAC，冒号分隔 | **等于 wifi_mac**（真机通常一致）或随机 | `04:be:1d:45:e3:32` |
| btname | string | 蓝牙名称，1-30 字符 | 随机生成 | `Pixel 6` |

### 1.14 位置（2 项）— 🔴 关键

| 字段名 | 类型 | 格式规则 | 生成规则 | 示例 |
|--------|------|---------|---------|------|
| latitude | string | 纬度，小数 6 位 | **按目标国家选取真实坐标** | `40.500511` |
| longitude | string | 经度，小数 6 位 | **按目标国家选取真实坐标** | `-74.211980` |

### 1.15 ANDROID_ID（1 项）

| 字段名 | 类型 | 格式规则 | 生成规则 | 示例 |
|--------|------|---------|---------|------|
| android_id | string | 16 位 hex | 随机生成 | `c5b5541fee4e6669` |

### 1.16 广告标识（2 项）

| 字段名 | 类型 | 格式规则 | 生成规则 | 示例 |
|--------|------|---------|---------|------|
| gaid | string | Google Advertising ID，UUID 格式 | 随机 UUID 或全 0（禁用） | `38400000-8cf0-11bd-b23e-10b96e40000d` |
| adid | string | Amazon Advertising ID | 随机 UUID | `38400000-8cf0-11bd-b23e-10b96e40000d` |

### 1.17 硬件特征（6 项）

| 字段名 | 类型 | 格式规则 | 生成规则 | 示例 |
|--------|------|---------|---------|------|
| batteryInfo | object | 电池信息 JSON | 按机型库选取 | `{"level":85,"temperature":320,"technology":"Li-ion","health":"good"}` |
| memoryInfo | object | 内存信息 JSON | 按机型库选取 | `{"total":8589934592,"available":4294967296}` |
| dataBlockInfo | object | 数据分区信息 JSON | 按机型库选取 | `{"total":128849018880,"available":64424509440}` |
| bootTime | int | 开机时间戳（秒） | 当前时间 - 随机 uptime（1小时-7天） | `1691487600` |
| sensors | array | 传感器列表 JSON | 按机型库选取 | `[{"name":"accel","type":1,"vendor":"Google"},{"name":"gyro","type":4,"vendor":"Google"}]` |
| rotation | int | 屏幕旋转角度 | 0/90/180/270 | `0` |

### 1.18 反检测（4 项）

| 字段名 | 类型 | 格式规则 | 生成规则 | 示例 |
|--------|------|---------|---------|------|
| mock_location | bool | 是否允许模拟位置 | **固定 `false`**（否则被检测） | `false` |
| kernel_qemu | string | 是否 QEMU 内核 | **固定空或 `0`** | `0` |
| vm_native_bridge | string | 是否 Native Bridge | **固定 `0`** | `0` |
| zygote | string | Zygote 信息 | `zygote64_32` | `zygote64_32` |

---

## 二、参数分组与关联约束

参数必须满足以下关联约束，**任一约束不满足都会被风控识别为改机**。

### 2.1 机型一致性组（必检）

以下参数必须**来自同一机型**：

```
ro.product.model
ro.product.brand
ro.product.manufacturer
ro.product.device
ro.product.name
ro.product.board
ro.hardware
ro.boot.hardware
ro.bootloader
ro.build.bootloader
ro.build.product
ro.sf.lcd_density
screen_layout_size
ro.product.cpu.abi
ro.product.cpu.abilist
ro.product.cpu.abilist32
ro.product.cpu.abilist64
arm64_features
arm64_variant
arm_features
arm_variant
batteryInfo
memoryInfo
dataBlockInfo
sensors
```

**规则**：这 25 项必须从机型库（profiles.json）中**同一机型的记录**中选取，不可跨机型混搭。

### 2.2 构建信息一致性组（必检）

```
ro.build.fingerprint          ← 由其他字段拼接
ro.build.display.id
ro.build.description          ← 由其他字段拼接
ro.build.id
ro.build.tags                 ← 必须 release-keys
ro.build.type                 ← 必须 user
ro.build.user
ro.build.host
ro.build.date.utc
ro.build.version.codename     ← 必须 REL
ro.build.version.incremental
ro.build.version.release
ro.build.version.sdk
ro.bootimage.build.date.utc   ← 必须 = ro.build.date.utc
```

**拼接规则**：
- `fingerprint` = `{brand}/{product}/{device}:{version.release}/{id}/{incremental}:{type}/{tags}`
- `description` = `{device}-{type} {version.release} {id} {incremental} {tags}`
- `version.sdk` 必须对应 `version.release`（13→33, 12→31, 11→30）

### 2.3 序列号一致性组

```
ro.serialno = ro.boot.serialno   （必须相等）
```

### 2.4 SIM 卡 + 网络环境一致性组（🔴 最重要的风控点）

```
networkcountryiso = simcountryiso                    （国家码必须一致）
networkoperator = simoperator                        （运营商号必须一致）
networkoperatorname = simoperatorname                （运营商名必须一致）
mcc = simoperator[0:3]                               （MCC = simoperator 前 3 位）
mnc = simoperator[3:]                                （MNC = simoperator 第 4 位起）
subscriberid[0:len(simoperator)] = simoperator       （IMSI 前缀 = simoperator）
simserialnumber 前缀匹配国家                          （ICCID 前缀按国家规范）
```

**国家码一致性**：`simcountryiso` = `networkcountryiso` = `latitude/longitude` 所在国家

### 2.5 WiFi/蓝牙一致性组

```
btmacaddress = wifi_mac     （真机通常一致，或同 OUI 前缀）
```

### 2.6 位置一致性组（🔴 TikTok 重点）

```
latitude/longitude 所在国家 = simcountryiso = networkcountryiso
```

**规则**：经纬度必须是目标国家的真实坐标（从城市坐标库随机选取），不可随机生成。

### 2.7 IMEI 校验

```
imei 必须通过 Luhn 算法校验
imei2 必须通过 Luhn 算法校验
```

**Luhn 算法**：从右起，偶数位 ×2 超过 9 则减 9，所有位相加 mod 10 = 0。

### 2.8 网络类型一致性

```
networkclass = 4 (4G) → networktype = 13 (LTE), networktypename = "LTE"
networkclass = 5 (5G) → networktype = 20 (NR_5G), networktypename = "NR_5G"
```

---

## 三、机型指纹库格式（profiles.json）

参数服务器需内置机型指纹库，每个机型包含完整的 25 项机型一致性组参数。

### 3.1 结构

```json
{
  "profiles": [
    {
      "profileId": "pixel_6",
      "displayName": "Google Pixel 6",
      "build": {
        "model": "Pixel 6",
        "brand": "google",
        "manufacturer": "Google",
        "device": "oriole",
        "name": "oriole",
        "board": "oriole"
      },
      "hardware": {
        "boot_hardware": "oriole",
        "hardware": "oriole",
        "bootloader": "avr2-0.2-8372156",
        "bootloader_build": "avr2-0.2-8372156"
      },
      "cpu": {
        "abi": "arm64-v8a",
        "abilist": "arm64-v8a,armeabi-v7a,armeabi",
        "abilist32": "armeabi-v7a,armeabi",
        "abilist64": "arm64-v8a",
        "arm64_features": "fp asimd evtstrm aes pmull sha1 sha2 crc32 atomics fphp asimdhp cpuid asimdrdm jscvt fcma lrcpc dcpop sha3 sm3 sm4 asimddp sha512 sve asimdfhm dit uscat ilrcpc flagm ssbs sb paca pacg dcpodp sve2 sveaes svepmull svebitperm svesha3 svesm4 flagm2 frint svei8mm svebf16 i8mm bf16 dgh",
        "arm64_variant": "cortex-a76",
        "arm_features": "half thumb fastmult vfp edsp neon vfpv3 tls vfpv4 idiva idivt lpae evtstrm aes pmull sha1 sha2 crc32",
        "arm_variant": "cortex-a76"
      },
      "build_info": {
        "fingerprint": "google/oriole/oriole:13/TQ3A.230805.001/10316531:user/release-keys",
        "display_id": "TQ3A.230805.001",
        "description": "oriole-user 13 TQ3A.230805.001 10316531 release-keys",
        "id": "TQ3A.230805.001",
        "tags": "release-keys",
        "type": "user",
        "product": "oriole",
        "user": "android-build",
        "host": "abfarm-us-west1-c-0010",
        "date_utc": 1691491200,
        "version_codename": "REL",
        "version_incremental": "10316531",
        "version_release": "13",
        "version_sdk": 33
      },
      "screen": {
        "lcd_density": 420,
        "layout_size": 3
      },
      "hardware_features": {
        "battery": {"level": 85, "temperature": 320, "technology": "Li-ion", "health": "good"},
        "memory": {"total": 8589934592, "available": 4294967296},
        "data_block": {"total": 128849018880, "available": 64424509440},
        "sensors": [
          {"name": "accelerometer", "type": 1, "vendor": "Google LLC"},
          {"name": "gyroscope", "type": 4, "vendor": "Google LLC"},
          {"name": "magnetometer", "type": 2, "vendor": "Google LLC"},
          {"name": "light", "type": 5, "vendor": "Google LLC"},
          {"name": "proximity", "type": 8, "vendor": "Google LLC"}
        ]
      },
      "wifi_oui": "04:be:1d"
    }
  ]
}
```

### 3.2 建议内置机型（12+）

| profileId | 机型 | 品牌 |
|-----------|------|------|
| pixel_4a | Pixel 4a | Google |
| pixel_5 | Pixel 5 | Google |
| pixel_6 | Pixel 6 | Google |
| pixel_7 | Pixel 7 | Google |
| pixel_7_pro | Pixel 7 Pro | Google |
| samsung_s22 | Galaxy S22 | Samsung |
| samsung_s23 | Galaxy S23 | Samsung |
| xiaomi_13 | 13 | Xiaomi |
| xiaomi_14 | 14 | Xiaomi |
| oneplus_11 | OnePlus 11 | OnePlus |
| huawei_p60 | P60 | Huawei |
| oppo_find_x6 | Find X6 | Oppo |

---

## 四、参数生成规则

### 4.1 生成流程

```
1. 选取目标国家（如 us）
2. 从机型库随机选取一个 profileId
3. 提取该机型的 25 项机型一致性组参数
4. 提取该机型的 14 项构建信息参数
5. 按国家选取运营商（如 us → Verizon/T-Mobile/AT&T）
6. 生成 SIM 卡 6 项（simoperator 从运营商库，其余按规则）
7. 生成网络环境 10 项（与 SIM 卡一致性约束）
8. 生成 IMEI/IMEI2/MEID（Luhn 校验）
9. 生成 line1number（国家区号 + 随机）
10. 生成 WiFi MAC（机型 OUI 前缀 + 随机后缀）
11. 生成 WiFi SSID/BSSID（随机）
12. 生成蓝牙 MAC（= WiFi MAC 或同 OUI）
13. 按国家选取城市坐标（latitude/longitude）
14. 生成 ANDROID_ID（随机 hex）
15. 生成广告 ID（随机 UUID）
16. 生成硬件特征（从机型库 + 随机电量/bootTime）
17. 设置反检测固定值（mock_location=false 等）
18. 生成设备序列号（随机）
19. 生成 device_id（随机 hex）
20. 全量校验所有关联约束
21. 输出参数集合 JSON
```

### 4.2 运营商库

```json
{
  "us": [
    {"operator": "31013", "name": "Verizon Wireless", "phonetype": 2, "iccid_prefix": "8931013"},
    {"operator": "310260", "name": "T-Mobile", "phonetype": 1, "iccid_prefix": "8901260"},
    {"operator": "310410", "name": "AT&T", "phonetype": 1, "iccid_prefix": "8901410"}
  ],
  "cn": [
    {"operator": "46000", "name": "中国移动", "phonetype": 1, "iccid_prefix": "898600"},
    {"operator": "46001", "name": "中国联通", "phonetype": 1, "iccid_prefix": "898601"},
    {"operator": "46011", "name": "中国电信", "phonetype": 1, "iccid_prefix": "898611"}
  ]
}
```

### 4.3 城市坐标库

```json
{
  "us": [
    {"city": "New York", "lat": "40.712776", "lng": "-74.005974"},
    {"city": "Los Angeles", "lat": "34.052235", "lng": "-118.243683"},
    {"city": "Chicago", "lat": "41.878113", "lng": "-87.629799"},
    {"city": "Houston", "lat": "29.760427", "lng": "-95.369804"},
    {"city": "San Francisco", "lat": "37.774929", "lng": "-122.419418"}
  ]
}
```

### 4.4 IMEI Luhn 校验生成算法

```python
def generate_imei():
    # TAC（前 8 位）：从机型 TAC 库选取，如 86017002
    tac = "86017002"
    # 随机生成 6 位序列号
    serial = "".join([str(random.randint(0, 9)) for _ in range(6)])
    partial = tac + serial  # 14 位
    # 计算校验位（Luhn）
    digits = [int(d) for d in partial]
    for i in range(len(digits) - 1, -1, -2):
        digits[i] *= 2
        if digits[i] > 9:
            digits[i] -= 9
    checksum = (10 - sum(digits) % 10) % 10
    return partial + str(checksum)  # 15 位 IMEI
```

---

## 五、参数服务器 API 建议

参数服务器对外提供以下 API，手机端（或 PC 端批量脚本）调用拉取参数。

### 5.1 获取一套随机参数

```
GET /api/v1/profiles/random?country=us&model=pixel_6
```

**参数**：
- `country`：目标国家码（us/cn/jp...），可选，默认 us
- `model`：指定机型 profileId，可选，不传则随机

**响应**：
```json
{
  "code": 0,
  "data": {
    "profileId": "pixel_6",
    "country": "us",
    "params": {
      "ro.product.model": "Pixel 6",
      "ro.product.brand": "google",
      "ro.serialno": "860170027465285",
      "imei": "860170027465285",
      "android_id": "c5b5541fee4e6669",
      "wifi_mac": "04:be:1d:45:e3:32",
      "latitude": "40.712776",
      "longitude": "-74.005974",
      "simcountryiso": "us",
      "simoperator": "31013",
      "...": "...共 75 项"
    },
    "generatedAt": "2026-07-23T10:00:00Z",
    "checksum": "a1b2c3d4"
  }
}
```

### 5.2 批量获取参数

```
POST /api/v1/profiles/batch
```

**请求**：
```json
{
  "count": 50,
  "country": "us",
  "models": ["pixel_6", "samsung_s23"],
  "uniqueCheck": true
}
```

**响应**：
```json
{
  "code": 0,
  "data": {
    "profiles": [
      {"profileId": "pixel_6", "params": {...}},
      {"profileId": "samsung_s23", "params": {...}}
    ],
    "total": 50
  }
}
```

### 5.3 获取机型列表

```
GET /api/v1/models
```

**响应**：
```json
{
  "code": 0,
  "data": [
    {"profileId": "pixel_6", "displayName": "Google Pixel 6"},
    {"profileId": "samsung_s23", "displayName": "Samsung Galaxy S23"}
  ]
}
```

### 5.4 获取国家/运营商列表

```
GET /api/v1/countries
```

### 5.5 校验参数集合

```
POST /api/v1/validate
```

**请求**：完整的 75 项参数 JSON
**响应**：
```json
{
  "code": 0,
  "data": {
    "valid": true,
    "errors": [],
    "warnings": ["WiFi MAC 与蓝牙 MAC 不一致，部分 App 可能检测"]
  }
}
```

---

## 六、校验规则

参数服务器生成参数后，必须通过以下校验：

### 6.1 必填校验
- 75 项参数全部非空（除 `imei2` 单卡机型可为空）

### 6.2 格式校验
| 字段 | 校验规则 |
|------|---------|
| imei/imei2 | 15 位数字 + Luhn 校验通过 |
| android_id | 16 位 hex |
| wifi_mac/btmacaddress/wifi_bssid | `XX:XX:XX:XX:XX:XX` 格式 |
| latitude | -90 到 90 的小数 |
| longitude | -180 到 180 的小数 |
| simoperator/networkoperator | 5-6 位数字 |
| simcountryiso/networkcountryiso | 2 位小写字母 |

### 6.3 关联校验（见第二章）
- 机型一致性组 25 项来自同一 profile
- 构建信息组 14 项自洽（fingerprint 拼接正确）
- SIM + 网络环境一致性（国家码/运营商号一致）
- 位置国家 = SIM 国家
- ro.serialno = ro.boot.serialno
- ro.bootimage.build.date.utc = ro.build.date.utc

### 6.4 固定值校验
| 字段 | 必须值 |
|------|--------|
| ro.build.tags | `release-keys` |
| ro.build.type | `user` |
| ro.build.version.codename | `REL` |
| mock_location | `false` |
| kernel_qemu | `0` 或空 |
| vm_native_bridge | `0` |
| simstate | `5` |

### 6.5 唯一性校验
- 同一批次生成的参数集合中，`imei`/`android_id`/`ro.serialno`/`wifi_mac` 不可重复
- 建议维护已生成参数的数据库，避免跨批次重复

---

## 七、完整参数示例

以下是一套完整、合法的参数集合（美国 Pixel 6 + Verizon）：

```json
{
  "profileId": "pixel_6",
  "country": "us",
  "params": {
    "ro.product.model": "Pixel 6",
    "ro.product.brand": "google",
    "ro.product.manufacturer": "Google",
    "ro.product.device": "oriole",
    "ro.product.name": "oriole",
    "ro.product.board": "oriole",

    "ro.build.fingerprint": "google/oriole/oriole:13/TQ3A.230805.001/10316531:user/release-keys",
    "ro.build.display.id": "TQ3A.230805.001",
    "ro.build.description": "oriole-user 13 TQ3A.230805.001 10316531 release-keys",
    "ro.build.id": "TQ3A.230805.001",
    "ro.build.tags": "release-keys",
    "ro.build.type": "user",
    "ro.build.product": "oriole",
    "ro.build.user": "android-build",
    "ro.build.host": "abfarm-us-west1-c-0010",
    "ro.build.date.utc": 1691491200,
    "ro.build.version.codename": "REL",
    "ro.build.version.incremental": "10316531",
    "ro.build.version.release": "13",
    "ro.build.version.sdk": 33,

    "ro.bootimage.build.date.utc": 1691491200,

    "ro.boot.hardware": "oriole",
    "ro.hardware": "oriole",
    "ro.bootloader": "avr2-0.2-8372156",
    "ro.build.bootloader": "avr2-0.2-8372156",

    "ro.product.cpu.abi": "arm64-v8a",
    "ro.product.cpu.abilist": "arm64-v8a,armeabi-v7a,armeabi",
    "ro.product.cpu.abilist32": "armeabi-v7a,armeabi",
    "ro.product.cpu.abilist64": "arm64-v8a",
    "arm64_features": "fp asimd evtstrm aes pmull sha1 sha2 crc32 atomics fphp asimdhp cpuid asimdrdm jscvt fcma lrcpc dcpop sha3 sm3 sm4 asimddp sha512 sve asimdfhm dit uscat ilrcpc flagm ssbs sb paca pacg dcpodp sve2 sveaes svepmull svebitperm svesha3 svesm4 flagm2 frint svei8mm svebf16 i8mm bf16 dgh",
    "arm64_variant": "cortex-a76",
    "arm_features": "half thumb fastmult vfp edsp neon vfpv3 tls vfpv4 idiva idivt lpae evtstrm aes pmull sha1 sha2 crc32",
    "arm_variant": "cortex-a76",

    "ro.serialno": "860170027465285",
    "ro.boot.serialno": "860170027465285",
    "device_id": "a1b2c3d4e5f67890",

    "ro.sf.lcd_density": 420,
    "screen_layout_size": 3,

    "simcountryiso": "us",
    "simoperator": "31013",
    "simoperatorname": "Verizon Wireless",
    "simserialnumber": "8931013506820527942",
    "simstate": 5,
    "subscriberid": "310137355145801",

    "networkclass": 4,
    "networkcountryiso": "us",
    "networkoperator": "31013",
    "networkoperatorname": "Verizon Wireless",
    "networktype": 13,
    "networktypename": "LTE",
    "phonetype": 2,
    "cid": 11427,
    "lac": 5063,
    "mcc": "310",
    "mnc": "13",

    "imei": "860170027465285",
    "imei2": "860170021859674",
    "meid": "86017002185967",
    "line1number": "+15063707799",

    "wifi_mac": "04:be:1d:45:e3:32",
    "wifi_ssid": "B95006",
    "wifi_bssid": "04:be:1d:EF:36:4D",

    "btmacaddress": "04:be:1d:45:e3:32",
    "btname": "Pixel 6",

    "latitude": "40.712776",
    "longitude": "-74.005974",

    "android_id": "c5b5541fee4e6669",

    "gaid": "38400000-8cf0-11bd-b23e-10b96e40000d",
    "adid": "38400000-8cf0-11bd-b23e-10b96e40000d",

    "batteryInfo": {"level": 85, "temperature": 320, "technology": "Li-ion", "health": "good"},
    "memoryInfo": {"total": 8589934592, "available": 4294967296},
    "dataBlockInfo": {"total": 128849018880, "available": 64424509440},
    "bootTime": 1691487600,
    "sensors": [
      {"name": "accelerometer", "type": 1, "vendor": "Google LLC"},
      {"name": "gyroscope", "type": 4, "vendor": "Google LLC"},
      {"name": "magnetometer", "type": 2, "vendor": "Google LLC"}
    ],
    "rotation": 0,

    "mock_location": false,
    "kernel_qemu": "0",
    "vm_native_bridge": "0",
    "zygote": "zygote64_32"
  },
  "generatedAt": "2026-07-23T10:00:00Z",
  "checksum": "a1b2c3d4"
}
```

---

## 八、数据模型（JSON Schema）

供参数服务器校验入参/出参使用：

```json
{
  "$schema": "http://json-schema.org/draft-07/schema#",
  "title": "SpoofParams",
  "type": "object",
  "required": [
    "ro.product.model", "ro.product.brand", "ro.product.manufacturer",
    "ro.product.device", "ro.product.name", "ro.product.board",
    "ro.build.fingerprint", "ro.build.tags", "ro.build.type",
    "ro.serialno", "imei", "android_id", "simcountryiso", "simoperator",
    "wifi_mac", "latitude", "longitude"
  ],
  "properties": {
    "ro.product.model": {"type": "string", "minLength": 1, "maxLength": 50},
    "ro.product.brand": {"type": "string", "minLength": 1, "maxLength": 30},
    "ro.build.tags": {"type": "string", "enum": ["release-keys"]},
    "ro.build.type": {"type": "string", "enum": ["user"]},
    "ro.serialno": {"type": "string", "pattern": "^[A-Za-z0-9]{11,17}$"},
    "imei": {"type": "string", "pattern": "^[0-9]{15}$"},
    "android_id": {"type": "string", "pattern": "^[0-9a-f]{16}$"},
    "wifi_mac": {"type": "string", "pattern": "^([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}$"},
    "latitude": {"type": "string", "pattern": "^-?[0-9]{1,2}\\.[0-9]{6}$"},
    "longitude": {"type": "string", "pattern": "^-?[0-9]{1,3}\\.[0-9]{6}$"},
    "simcountryiso": {"type": "string", "pattern": "^[a-z]{2}$"},
    "simoperator": {"type": "string", "pattern": "^[0-9]{5,6}$"},
    "mock_location": {"type": "boolean", "enum": [false]}
  }
}
```

---

## 附录：关键风控点速查

| 风控点 | 参数 | 失败后果 |
|--------|------|---------|
| 机型不自洽 | 25 项机型组混搭 | 立即识别改机 |
| fingerprint 格式错 | fingerprint 拼接不正确 | 立即识别改机 |
| tags 非 release-keys | ro.build.tags | 识别为 root/开发版 |
| SIM/网络不一致 | simoperator ≠ networkoperator | 识别为改机/虚拟机 |
| 位置国家不符 | GPS 与 SIM 国家不同 | TikTok 限流/封号 |
| IMEI 无效 | Luhn 校验失败 | 识别为改机 |
| WiFi MAC 重复 | 多账号同 MAC | 多账号关联封号 |
| 模拟器特征 | kernel_qemu/native_bridge | 识别为模拟器 |
| mock_location 开启 | mock_location=true | 识别为模拟位置 |
