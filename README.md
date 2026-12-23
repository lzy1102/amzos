# AMZOS — Android 设备参数采集与改机系统

> 从「真机采集 → 指纹入库 → 自洽参数生成 → AOSP 系统级改机 → 跨设备迁移」的完整工具链。
> 在 Pixel 设备上以 system_server 常驻服务实现无痕改机，支持 Play Integrity 全链路拦截与 token 跨设备免登录迁移。

> [!WARNING]
> **本项目仅用于学习与研究。** 本项目旨在学习 Android 系统机制与安全研究，仅可在**自己拥有或获授权**的设备上使用。
> **严禁**用于欺诈、刷量、绕过风控/反作弊、批量养号、侵犯他人账号或任何违法用途。使用者须自行遵守所在地法律与平台条款，风险自负。
> 详见[十、免责声明与风险提示](#十免责声明与风险提示)。

---

## 一、系统架构

```
┌─────────────────────────────────────────────────────────────────────┐
│                        PC 管理端 / 调度脚本                          │
│                   (Python / curl / 批量 ADB 脚本)                    │
└──────────┬──────────────────────────────────┬───────────────────────┘
           │ ① 采集任务下发                    │ ⑤ 改机参数下发
           ▼                                  ▼
┌──────────────────────┐    ┌────────────────────────────────────────┐
│  collector-app (APK) │    │   param-server (Go + Gin + SQLite)     │
│  ──────────────────  │②上传│  ──────────────────────────────────    │
│  · 真机/云真机采集   │───▶│  · 135 机型指纹库 + TAC 码             │
│  · Build/Sensors/WiFi│JSON │  · 10 国家运营商 + 经纬度配置          │
│  · 三种触发方式      │    │  · 78 项参数 + 8 条自洽校验            │
│  · HTTP 上传/本地导出│    │  · 代理 IP 派生地理参数 (mmdb)         │
└──────────────────────┘    │  · SQLite 永久去重 + Docker 部署       │
                            └────────────────┬───────────────────────┘
                                             │ ③ 随机/批量生成参数
                                             ▼
┌─────────────────────────────────────────────────────────────────────┐
│                   AOSP 14 改机设备 (Pixel 6/7/8)                    │
│  ─────────────────────────────────────────────────────────────────  │
│  aosp-spoof/  →  编译进 framework.jar + system_server               │
│  · SpoofManagerService     (系统服务，Binder 注册 "spoof")          │
│  · 28 个 patches           (Build/Telephony/WiFi/Sensor/HAL/PI/Attribution) │
│  · SpoofHttpServer:8765    (设备端 HTTP API，6 个端点)              │
│  · Play Integrity 四层拦截 (binder+SDK+Java网络+native网络)         │
│  · GAID 伪造               (归因平台核心 ID：AppsFlyer/Adjust等)    │
│  · 反 Hook 检测            (隐藏 Magisk/Xposed/Zygisk 痕迹)        │
│  · KeyStore 密钥注入       (跨设备 token 免登录迁移)                │
│  · /persist/spoof/         (配置持久化，survive 恢复出厂)           │
└─────────────────────────────────────────────────────────────────────┘
```

**核心数据流：** 采集 → 入库 → 生成自洽参数 → `/create` 下发 → 登录 App → `/backup` 备份 → `/restore` 跨设备还原

---

## 二、子模块导航

| 子模块 | 路径 | 技术栈 | 文档 |
|--------|------|--------|------|
| **AOSP 改机系统** | [aosp-spoof/](aosp-spoof/) | AOSP 14 framework + HAL + SELinux | [README](aosp-spoof/README.md) |
| **参数服务器** | [param-server/](param-server/) | Go + Gin + SQLite + Docker | [README](param-server/README.md) |
| **真机采集 App** | [collector-app/](collector-app/) | Android (Java) + Gradle | [README](collector-app/README.md) |
| **改机验证器** | [verifier-app/](verifier-app/) | Android (Java, 无第三方依赖) | [README](verifier-app/README.md) |

---

## 三、端到端工作流

### 全链路时序

```
┌────────┐  ①安装APK+授权    ┌──────────┐  ②POST /profiles/upload  ┌──────────────┐
│ 云真机 │ ───────────────▶ │collector │ ────────────────────────▶ │param-server  │
│ 平台   │                   │  -app    │                            │              │
└────────┘                   └──────────┘                            │  ③ 入指纹库  │
                                                                     │  ④ 持久化    │
                                                                     └──────┬───────┘
                                                                            │
                                        ⑤ GET /profiles/random             │
                                        （可指定 lat/lon 经纬度）           │
┌──────────────────────┐ ◀─────────────────────────────────────────────────┘
│  PC 调度脚本         │
│  (curl/Python)      │
└────────┬─────────────┘
         │ ⑥ POST http://<device>:8765/create
         │    （param-server 返回的 JSON 原样下发，无需转换）
         ▼
┌────────────────────────────────────────────────────┐
│  AOSP 改机设备                                     │
│  ──────────────────────────────────────────────    │
│  · /create  → 应用 75 项参数 + integrityLevel     │
│  · 登录 App（Play Integrity 四层拦截自动通过）     │
│  · /backup  → 备份（身份+App数据+KeyStore密钥）    │
│  · /download → 下载备份到 PC                       │
│  · /restore → 上传还原到其他设备（免登录）         │
└────────────────────────────────────────────────────┘
```

### 阶段说明

| 阶段 | 执行位置 | 关键产物 |
|------|---------|---------|
| ① 采集 | 真机/云真机平台 | DeviceCollector 读取 Build/Sensors/WiFi/Battery |
| ② 上传 | collector-app → param-server | POST `/api/v1/profiles/upload`，机型入指纹库 |
| ③ 生成 | param-server | GET `/api/v1/profiles/random?ip=<proxy>`，78 项参数 + 8 条自洽 + IP 派生时区/语言 |
| ④ 下发 | PC → 改机设备 | POST `http://<device>:8765/create`，JSON 原样传入 |
| ⑤ 登录 | 改机设备 | App 正常登录，Play Integrity 四层拦截保证通过 |
| ⑥ 备份 | 改机设备 | POST `/backup`，含身份+App数据+KeyStore密钥 |
| ⑦ 迁移 | PC → 其他设备 | `/download` → `/restore`，跨设备免登录 |

---

## 四、快速启动

### 4.1 启动参数服务器（PC 端）

```bash
cd param-server
cp .env.example .env
# 编辑 .env，设置 PARAM_SERVER_API_KEY=your-secret-key
docker compose up -d --build
curl http://localhost:8000/api/v1/health    # 应返回 {"status":"ok",...}
```

详见 [param-server/README.md](param-server/README.md)。

### 4.2 采集真机参数（云真机平台）

```bash
cd collector-app && ./gradlew assembleDebug
adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
adb -s <serial> shell am broadcast -a com.collector.app.COLLECT \
    --es server "http://<param-server-ip>:8000" \
    --es apikey "your-secret-key" --ez upload true
```

详见 [collector-app/README.md](collector-app/README.md)。

### 4.3 编译改机系统（AOSP 设备）

```bash
# 1. 同步 AOSP 14 源码（可用 scripts/exclude.xml 精简 manifest）
repo init -u https://android.googlesource.com/platform/manifest -b android-14.0.0_r73
repo sync -c -j8

# 2. 复制 aosp-spoof/ 到 AOSP 树对应路径（完整列表见 aosp-spoof/README.md）
cp -r aosp-spoof/frameworks/* ~/aosp/frameworks/
cp -r aosp-spoof/hardware/* ~/aosp/hardware/
cp -r aosp-spoof/system/* ~/aosp/system/
cp -r aosp-spoof/bionic/* ~/aosp/bionic/
cp -r aosp-spoof/packages/* ~/aosp/packages/

# 3. 按 patches/01-28 修改现有文件

# 4. 编译：本仓库编译机使用 scripts/ 下的脚本，OUT_DIR 指向独立输出目录
bash scripts/build_pixel.sh          # Pixel 6 (oriole)
bash scripts/build_raven.sh          # Pixel 6 Pro (raven)
bash scripts/build_emu.sh            # 模拟器 (emu64x)
# 可加 JOBS 控制并发（默认 -j8）：JOBS=-j4 bash scripts/build_emu.sh
```

关键构建参数（脚本已内置）：

| 项 | 值 |
|----|-----|
| lunch | `aosp_oriole-ap2a-userdebug` / `aosp_raven-ap2a-userdebug` |
| 构建命令 | `m -j8`，env：`ALLOW_MISSING_DEPENDENCIES=true DISABLE_DEXPREOPT_CHECK=true WITH_DEXPREOPT=false SELINUX_IGNORE_NEVERALLOWS=true` |
| 输出目录 | Pixel：`/root/out-pixel`；模拟器：`/root/out-emu` |
| BUILD_ID | `AP2A.240905.003.F1` |

### 4.4 构建产物位置

| 目标 | 产物目录 | 关键镜像 |
|------|---------|---------|
| 模拟器（emu64x） | `/root/out-emu/target/product/emu64x/` | `system-qemu.img`（1.6G，模拟器启动镜像，内含 super） |
| Pixel 6（oriole） | `/root/out-pixel/target/product/oriole/` | 见下表 |
| Pixel 6 Pro（raven） | `/root/out-pixel/target/product/raven/` | 见下表 |

Pixel 产物（oriole / raven，可直接 `fastboot` 刷入）：

| 镜像 | 大小 | 说明 |
|------|------|------|
| `system.img` | 895M | system 分区（framework.jar + SpoofManagerService） |
| `vendor.img` | 674M / 677M | vendor 分区（HAL / 虚拟传感器 / 初始化） |
| `boot.img` / `vendor_boot.img` | 64M / 64M | 内核 + ramdisk |
| `system_ext.img` / `product.img` | 211M / 174M | system_ext / product 分区 |
| `vendor_dlkm.img` | 47M | vendor 内核模块 |
| `bootloader.img` / `radio.img` | 14M / 94M | bootloader / 基带 |
| `dtbo.img` / `dtb.img` | 16M / 522K | 设备树 |
| `vbmeta.img` / `vbmeta_system.img` | 8K / 4K | AVB 校验元数据（bootloader 解锁后可刷入改机镜像） |

刷入真机（从编译机直接刷）：

```bash
adb reboot bootloader
export ANDROID_PRODUCT_OUT=/root/out-pixel/target/product/oriole   # raven 换成 raven 目录
fastboot flashall -w     # 首次；后续增量刷写 fastboot flashall
```

模拟器启动（无头，镜像自动取自 `OUT_DIR`）：

```bash
cd /root/aosp
export OUT_DIR=/root/out-emu
source build/envsetup.sh && lunch sdk_phone64_x86_64-ap2a-userdebug
# 编译机上执行（脚本自动启动 AVD aosp_test、等到开机并验证 spoof 服务）
bash scripts/emu_autoverify.sh
```

（`emu_autoverify.sh` 内路径为编译机约定，日志/报告写到 `/root/emu_auto.log`、`/root/emu_auto_report.txt`。）

> **必须带 `-feature VirtioVsockPipe`**：QEMU 里的 `virtio-vsock-pci` 设备类型注册被 feature `VirtioVsockPipe`（id 0x4e）门控。缺该 feature 时 vsock 设备不存在，guest `qemu_pipe_open_ns("qemud","sensors")` 只试 vsock CID2:5000 且无 goldfish_pipe 回退 → `MultihalSensors` 构造即 `LOG_ALWAYS_FATAL` → `vendor.sensors-hal-multihal` 每 5s SIGABRT → `ISensors`/`sensorservice` 永不注册 → system_server `DeviceStateProviderImpl` 死等 → Watchdog 循环 → `sys.boot_completed` 永远为 0。已定位的一键脚本见 `scripts/emu_boot_verify.sh`（含 userdata GPT 重建 + 开机 + spoof/restore 端到端验证）。

> 注意：改机走 dynamic partitions。改动 `system`/`vendor` 后需重打 `system-qemu.img`（模拟器实际启动镜像）才能生效，只执行 `m superimage` 不会刷新模拟器启动镜像，需 `m systemimage`（必要时加 `superimage`）。

产物仅保存在编译机 `/root/out-*`，未纳入 git；需要时用 `scp` / `rsync` 拉取。

完整刷机步骤（解锁 / 全量与增量刷入 / 救砖 / 常见问题）见 [aosp-spoof/FLASHING.md](aosp-spoof/FLASHING.md)。

### 4.5 新建环境 + 跨设备迁移（核心流程）

```bash
# 1. 从 param-server 拿参数（推荐：传代理 IP，地理参数完全自洽）
#    自动派生：country / lat / lon / timezone / language / locale_country
curl -s -H "X-API-Key: <key>" \
    "http://<param-server>:8000/api/v1/profiles/random?ip=1.2.3.4" \
  | curl -X POST -H "Content-Type: application/json" \
    http://<device-ip>:8765/create -d @-
# → {"ok":true,"overrideCount":78,"locale":true,"gaid":true}

# 2. 如需 Play Integrity 拦截 + 传感器等，用结构化格式
PARAMS=$(curl -s -H "X-API-Key: <key>" \
    "http://<param-server>:8000/api/v1/profiles/random?ip=1.2.3.4")
jq -n --argjson p "$PARAMS" '{
  overrides: $p,
  keystore: {dump: true, intercept: true},
  sensor: {enabled: true, mode: "WALKING"},
  integrityLevel: 3
}' | curl -X POST -H "Content-Type: application/json" \
    http://<device-ip>:8765/create -d @-
# timezone/language/locale_country 已在 $PARAMS 扁平字段中，无需再传 locale

# 3. 登录 App（Play Integrity 自动通过，无需额外操作）

# 4. 备份环境（含 App 数据 + KeyStore 密钥）
curl -X POST http://<device-ip>:8765/backup \
    -d '{"path":"/sdcard/master.spoofpkg","packages":["com.amazon.mShop.android.shopping"]}'

# 5. 下载备份到 PC
curl http://<device-ip>:8765/download?path=/sdcard/master.spoofpkg -o master.spoofpkg

# 6. 还原到其他设备（免登录；大文件先 adb push，再传路径）
adb -s <other-device> push master.spoofpkg /sdcard/master.spoofpkg
curl -X POST -H "Content-Type: application/json" \
    http://<other-device-ip>:8765/restore \
    -d '{"path":"/sdcard/master.spoofpkg"}'
# → 打开 App，账号还在，无需重新登录
```

---

## 五、设备端 HTTP API（端口 8765，无鉴权）

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/ping` | 探活 + 当前 profile 名 |
| GET | `/info` | 设备识别（serial/model/ip/port） |
| POST | `/create` | 新建环境（param-server JSON 原样传入） |
| POST | `/backup` | 备份环境（身份 + CE/DE/ext/obb/media 数据 + KeyStore 密钥 + 包元数据/权限 + 账户库/appops） |
| GET | `/download` | 下载备份文件到 PC |
| POST | `/restore` | 上传并还原（body 传 `{"path":"..."}`；文件先 `adb push`，不支持 HTTP 直传）。还原前预检目标机 App，缺失/版本或签名不符时自动从 `/data/local/tmp/spoof_apks/` 等目录安装；替换账户库时返回 `rebootRequired: true` |

**`/create` 支持的控制字段**（均为可选，只有参数必填）：

| 字段 | 说明 |
|------|------|
| `overrides` / 扁平 JSON | 改机参数（78 项，来自 param-server） |
| `keystore` | `{"dump":true,"intercept":true}` KeyStore 密钥 dump + 注入 |
| `sensor` | `{"enabled":true,"mode":"WALKING"}` 传感器模拟 |
| `integrityLevel` | Play Integrity 拦截等级（0-3，推荐 3） |
| `gaid` | GAID 伪造（param-server 自动生成） |
| `timezone` | IANA 时区（param-server 自动派生，与代理 IP 自洽） |
| `language` | 语言代码（param-server 自动派生） |
| `locale_country` | Locale 国家码（param-server 自动派生） |
| `locale` | `{"timezone":"...","language":"en","country":"US"}`（手动覆盖，优先级低于扁平字段） |
| `action` | `"apply"` 或 `"reset"` |

详见 [aosp-spoof/README.md](aosp-spoof/README.md)。

---

## 六、Play Integrity 四层拦截

通过 `integrityLevel` 一个字段控制全部四层，自动按需开启：

| integrityLevel | 启用的层 | 适用场景 |
|---------------|---------|---------|
| `0` | 全关 | 不拦截 |
| `1` | ①② binder + SDK hook | 电商/社交 |
| `2` | ①②③ + Java 网络拦截 | 支付 App |
| **`3`** | **①②③④ + native 网络拦截** | **全部（推荐默认）** |

```
① Binder 拦截     → App 不接触 GMS，直接拿伪造 STRONG token
② SDK 类 Hook     → 兜底，所有 App 共用同一 SDK，类名固定
③ Java 网络拦截   → 拦截 App→后端的验证请求，返回伪造"通过"
④ Native 网络拦截 → 应对加固 App（Vkey/Promon）的 native 网络请求
```

**不需要真实 Pixel，不需要逆向每个 App，不需要 Google 账号。**

---

## 七、版本与机型支持

| 项 | 值 |
|----|-----|
| AOSP 版本 | `android-14.0.0_r73`（Build AP2A.240905.003.F1） |
| 推荐机型 | Pixel 7 / 7 Pro（驱动支持到 2024-09） |
| 性价比机型 | Pixel 6 / 6 Pro（二手 ~¥800-1200） |
| 长期维护 | Pixel 8 系列（官方更新到 2030） |
| 编译机配置 | 16 核 / 64GB RAM / 500GB NVMe（推荐） |

---

## 八、目录结构

```
amzos/
├── aosp-spoof/                              # AOSP 改机系统
│   ├── bionic/                              # libc 属性 hook（C++）
│   │   └── libc/system_properties/prop_spoof.cpp
│   ├── frameworks/
│   │   ├── core/java/android/spoof/         # AIDL + 公开 API
│   │   │   ├── ISpoofManager.aidl
│   │   │   ├── SpoofManager.java
│   │   │   ├── SpoofConfig.java
│   │   │   ├── SpoofOverride.java
│   │   │   └── SensorFrame.java
│   │   └── services/core/
│   │       ├── java/com/android/server/spoof/  # 系统服务实现（14 个 Java）
│   │       │   ├── SpoofManagerService.java       # 核心服务
│   │       │   ├── SpoofApiHandler.java           # HTTP API 处理
│   │       │   ├── SpoofHttpServer.java           # HTTP 服务器
│   │       │   ├── SpoofShellCommand.java         # cmd spoof 命令
│   │       │   ├── PlayIntegritySpoofHook.java    # PI binder 拦截
│   │       │   ├── PlayIntegrityClassHook.java    # PI SDK 类 hook
│   │       │   ├── IntegrityNetInterceptor.java   # PI 网络层拦截
│   │       │   ├── KeystoreSpoofHook.java         # KeyStore 服务拦截
│   │       │   ├── KeystoreDumper.java            # KeyStore 密钥 dump
│   │       │   ├── SensorSpoofer.java             # 传感器模拟
│   │       │   ├── AccountExtractor.java          # 账号提取
│   │       │   ├── AutoLoginHelper.java           # 自动登录
│   │       │   ├── SystemStateHelper.java         # 账户库/appops/特殊权限迁移
│   │       │   └── IdentitySlot.java              # 身份槽位
│   │       └── jni/                               # JNI native 层
│   │           ├── spoof_jni.cpp                     # 属性 hook JNI
│   │           └── com_android_server_spof_IntegrityNetInterceptor.cpp  # native 网络拦截
│   ├── hardware/
│   │   ├── interfaces/keymaster/4.1/default/  # Keymaster HAL 密钥 dump
│   │   │   └── SpoofKeymasterDumper.cpp
│   │   └── libhardware/modules/sensors/       # 虚拟传感器 HAL
│   │       └── sensors_spoof.cpp
│   ├── packages/
│   │   ├── apps/SpoofManager/                # 系统改机管理 App
│   │   └── modules/ZygiskSpoof/              # Zygisk 模块（KeyStore dump）
│   ├── patches/                              # 28 个补丁文档 + 迁移指南
│   │   ├── 01_SystemServer.md ~ 20_NativePropHook.md   # 基础改机
│   │   ├── 21_KeymasterHAL.md ~ 24_KeystoreIntercept.md # KeyStore + 跨设备
│   │   ├── 25_PlayIntegrityHook.md ~ 26_IntegrityNetIntercept.md  # Play Integrity
│   │   ├── 27_GaidSpoof.md ~ 28_AntiHookDetection.md   # 归因 + 反 Hook
│   │   └── AOSP14_MIGRATION.md               # AOSP 14 迁移指南
│   ├── scripts/                              # deploy.sh / verify.sh
│   └── system/                               # profiles.json + SELinux 策略
│
├── param-server/                            # 参数服务器（Go）
│   ├── cmd/server/main.go                   # 入口
│   ├── internal/                            # api/generator/model/store
│   ├── data/                                # 135 机型 + 10 国家
│   ├── Dockerfile + docker-compose.yml      # Docker 部署
│   └── README.md
│
├── collector-app/                           # 真机采集 App（Android）
│   ├── app/                                 # APK 源码
│   ├── gradlew / gradle/wrapper/            # Gradle 构建
│   └── README.md
│
├── verifier-app/                            # 改机验证器 App（Android，无第三方依赖）
│   ├── app/                                 # APK 源码（Build/Telephony/WiFi/蓝牙/传感器）
│   ├── gradlew / gradle/wrapper/            # Gradle 构建
│   └── README.md
│
├── scripts/                                 # 编译机辅助脚本
│   ├── build_pixel.sh / build_raven.sh      # Pixel 6 / 6 Pro 全量构建
│   ├── build_verifier.sh                    # 验证器 APK 构建（aapt2/javac/d8，无需 Gradle）
│   ├── emu_autoverify.sh                    # 模拟器全自动启动 + 改机验证
│   ├── emu_boot_verify.sh                   # userdata GPT 重建 + 开机 + spoof/restore 端到端验证
│   ├── emulator_autorun.sh                  # 模拟器无头启动 + 验证报告
│   ├── rk_clone.sh / cf_clone.sh            # raviole-kernel / cuttlefish 浅克隆
│   ├── exclude.xml                          # repo 精简清单（101 个 remove-project）
│   ├── amzos-tools/                         # 构建调试期脚本归档（build/sync/fixes/patches）
│   └── archive/                             # 一次性调试脚本打包留底
│
└── README.md                                # 本文档
```

---

## 九、28 个补丁总览

| 补丁 | 文件 | 作用 |
|------|------|------|
| 01-10 | SystemServer/Context/Build/Properties | 基础改机框架（属性注入 + Binder 服务） |
| 11-15 | Bluetooth/Location/Telephony/Hardware/AntiDetect | 硬件标识伪造 + 反检测 |
| 16 | SpoofHttpServer | 设备端 HTTP API（6 端点） |
| 17-18 | SensorManager/SensorHAL | 传感器 Java + HAL 双层模拟 |
| 19 | SurfaceFlinger | FLAG_SECURE 关闭（允许投屏） |
| 20 | NativePropHook | 免重启改 ro.* 属性 |
| 21 | KeymasterHAL | Keymaster HAL 密钥 dump + BASIC attestation 篡改 |
| 22-23 | AccountMigration/IdentitySlot | 账号迁移 + 多身份槽位 |
| 24 | KeystoreIntercept | KeyStore 服务拦截 → 跨设备 token 解密 |
| 25 | PlayIntegrityHook | Play Integrity binder + SDK 类 hook |
| 26 | IntegrityNetIntercept | Play Integrity Java + native 网络层拦截 |
| 27 | GaidSpoof | GAID 伪造（归因平台核心 ID：AppsFlyer/Adjust 等） |
| 28 | AntiHookDetection | 反 Hook 检测（隐藏 Magisk/Xposed/Zygisk 痕迹） |

---

## 十、免责声明与风险提示

> **本项目仅用于学习、研究与合法的设备测试。** 作者不对任何滥用行为负责。

### 10.1 使用范围

- 仅用于**学习 Android 系统机制**、安全研究，以及**自己拥有或获授权**的设备上的测试。
- **禁止**用于：欺诈/诈骗、刷量薅羊毛、绕过平台风控或反作弊、批量注册或养号、侵犯他人账号/隐私/知识产权、规避监管，以及其他任何违法违规用途。
- 改机、伪造设备标识、绕过 Play Integrity、伪造 GAID 等能力在多数国家和地区可能触犯法律（如计算机信息系统安全、反电信网络诈骗、消费者保护、商标与不正当竞争等相关法规），使用者须自行确认并遵守当地法律。

### 10.2 平台与账号风险

- 上述行为违反 Google Play 服务条款及多数 App 的用户协议，可能导致**账号封禁、设备封禁、资产冻结或清零**。
- Play Integrity 通过四层拦截（Patch 25+26），**不需要真实 Pixel 即可通过 STRONG**。
- KeyStore 密钥注入（Patch 21+24）实现**跨设备 token 免登录迁移**，涉及账号凭据，滥用可能危及账号安全并侵害他人权益。

### 10.3 设备与数据风险

- 解锁 bootloader、刷机、修改 framework 可能导致**保修失效、数据丢失、系统不稳定甚至变砖**，请先备份并仅在可恢复的设备上操作。
- `/persist/spoof/` 含设备配置和密钥，设备丢失或外借时存在泄露风险，注意物理保护与加密。
- KeyStore dump / 注入属高危操作，切勿在存有真实敏感数据的设备上进行。

### 10.4 部署安全

- param-server 必须设置强随机 `PARAM_SERVER_API_KEY`，且不要暴露到公网。
- 设备端 HTTP API（端口 8765）**无鉴权**，仅限可信局域网使用。
- 建议关闭系统自动 OTA，避免 framework 修改被覆盖。

### 10.5 无担保

本项目按「现状」提供，不附带任何明示或暗示的担保（包括适用性、安全性、合法性）。因使用本项目造成的任何直接或间接损失，由使用者自行承担。

---

## 十一、各子系统速查

| 任务 | 入口 |
|------|------|
| 部署参数服务器 | [param-server/README.md](param-server/README.md) |
| 编译采集 App | [collector-app/README.md](collector-app/README.md) |
| 部署 AOSP 改机系统 | [aosp-spoof/README.md](aosp-spoof/README.md) |
| 刷机（解锁/刷入/救砖） | [aosp-spoof/FLASHING.md](aosp-spoof/FLASHING.md) |
| 验证改机效果 | [verifier-app/README.md](verifier-app/README.md) |
| 设备端 HTTP API | [aosp-spoof/README.md#七http-api](aosp-spoof/README.md) |
| 28 个补丁文档 | [aosp-spoof/patches/](aosp-spoof/patches/) |
| Play Integrity 四层拦截 | [Patch 25](aosp-spoof/patches/25_PlayIntegrityHook.md) + [Patch 26](aosp-spoof/patches/26_IntegrityNetIntercept.md) |
| 跨设备 token 迁移 | [Patch 21](aosp-spoof/patches/21_KeymasterHAL.md) + [Patch 24](aosp-spoof/patches/24_KeystoreIntercept.md) |
| AOSP 14 迁移清单 | [aosp-spoof/patches/AOSP14_MIGRATION.md](aosp-spoof/patches/AOSP14_MIGRATION.md) |
| 归因平台 GAID 伪造 | [Patch 27](aosp-spoof/patches/27_GaidSpoof.md) |
| 反 Hook 检测 | [Patch 28](aosp-spoof/patches/28_AntiHookDetection.md) |
