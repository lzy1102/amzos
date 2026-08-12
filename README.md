# AMZOS — Android 设备参数采集与改机系统

> 从「真机采集 → 指纹入库 → 自洽参数生成 → AOSP 系统级改机 → 跨设备迁移」的完整工具链。
> 在 Pixel 设备上以 system_server 常驻服务实现无痕改机，支持 Play Integrity 全链路拦截与 token 跨设备免登录迁移。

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

### 4.3 编译刷入改机系统（AOSP 设备）

```bash
# 1. 同步 AOSP 14 源码
repo init -u https://android.googlesource.com/platform/manifest -b android-14.0.0_r73
repo sync -c -j8

# 2. 复制 aosp-spoof/ 到 AOSP 树对应路径（完整列表见 aosp-spoof/README.md）
cp -r aosp-spoof/frameworks/* ~/aosp/frameworks/
cp -r aosp-spoof/hardware/* ~/aosp/hardware/
cp -r aosp-spoof/system/* ~/aosp/system/
cp -r aosp-spoof/bionic/* ~/aosp/bionic/
cp -r aosp-spoof/packages/* ~/aosp/packages/

# 3. 按 patches/01-28 修改现有文件

# 4. 编译刷入
cd ~/aosp && source build/envsetup.sh
lunch aosp_oriole-userdebug    # Pixel 6
make -j$(nproc)
fastboot flashall -W
```

详见 [aosp-spoof/README.md](aosp-spoof/README.md)。

### 4.4 新建环境 + 跨设备迁移（核心流程）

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

# 6. 还原到其他设备（免登录）
curl -X POST http://<other-device-ip>:8765/restore --data-binary @master.spoofpkg
# → 打开 App，账号还在，无需重新登录
```

---

## 五、设备端 HTTP API（端口 8765，无鉴权）

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/ping` | 探活 + 当前 profile 名 |
| GET | `/info` | 设备识别（serial/model/ip/port） |
| POST | `/create` | 新建环境（param-server JSON 原样传入） |
| POST | `/backup` | 备份环境（身份 + App 数据 + KeyStore 密钥） |
| GET | `/download` | 下载备份文件到 PC |
| POST | `/restore` | 上传并还原（支持直接传 .spoofpkg 文件） |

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
│   │       ├── java/com/android/server/spoof/  # 系统服务实现（13 个 Java）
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
├── scripts/                                 # 编译机辅助脚本（108 个 .sh）
│   ├── build_*.sh                           # AOSP 构建启动
│   ├── check_*.sh                           # 构建环境/仓库健康检查
│   ├── sync_*.sh                            # repo sync 同步管理
│   ├── clone_*.sh                           # 缺失仓库补克隆
│   ├── fix_*.sh / fix_*.py                  # 构建错误修复
│   └── exclude.xml                          # repo 精简清单（剔除测试/未用设备）
│
├── fix_*.py / auto_*.sh                     # 根级构建修复工具（编译机使用）
│   ├── auto_fix_build.py                    # 自动构建 + 循环修复主脚本
│   ├── auto_sync_v*.sh                      # 自动同步
│   ├── fix_aidl_*.py                        # AIDL 接口修复
│   ├── fix_api_*.py                         # API 可见性/版本修复
│   ├── fix_apex_*.py / fix_sdk_*.py         # APEX SDK 版本修复
│   └── ...                                  # 详见各脚本头部注释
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

## 十、安全与合规

- 本系统**仅用于合法的设备测试 / 开发 / 安全研究场景**。
- Play Integrity 通过四层拦截（Patch 25+26），**不需要真实 Pixel 即可通过 STRONG**。
- KeyStore 密钥注入（Patch 21+24）实现**跨设备 token 免登录迁移**。
- `/persist/spoof/` 含设备配置和密钥，注意物理保护。
- param-server 必须设置强随机 `PARAM_SERVER_API_KEY`。
- 设备端 HTTP API（端口 8765）**无鉴权**，仅限可信局域网使用。
- 建议关闭系统自动 OTA，避免 framework 修改被覆盖。

---

## 十一、各子系统速查

| 任务 | 入口 |
|------|------|
| 部署参数服务器 | [param-server/README.md](param-server/README.md) |
| 编译采集 App | [collector-app/README.md](collector-app/README.md) |
| 部署 AOSP 改机系统 | [aosp-spoof/README.md](aosp-spoof/README.md) |
| 设备端 HTTP API | [aosp-spoof/README.md#七http-api](aosp-spoof/README.md) |
| 28 个补丁文档 | [aosp-spoof/patches/](aosp-spoof/patches/) |
| Play Integrity 四层拦截 | [Patch 25](aosp-spoof/patches/25_PlayIntegrityHook.md) + [Patch 26](aosp-spoof/patches/26_IntegrityNetIntercept.md) |
| 跨设备 token 迁移 | [Patch 21](aosp-spoof/patches/21_KeymasterHAL.md) + [Patch 24](aosp-spoof/patches/24_KeystoreIntercept.md) |
| AOSP 14 迁移清单 | [aosp-spoof/patches/AOSP14_MIGRATION.md](aosp-spoof/patches/AOSP14_MIGRATION.md) |
| 归因平台 GAID 伪造 | [Patch 27](aosp-spoof/patches/27_GaidSpoof.md) |
| 反 Hook 检测 | [Patch 28](aosp-spoof/patches/28_AntiHookDetection.md) |
