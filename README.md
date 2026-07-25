# AMZOS — Android 设备参数采集与改机系统

> 一套从「真机采集 → 指纹入库 → 自洽参数生成 → AOSP 系统级改机 → 远程管理」的完整工具链。
> 目标：在 Pixel 设备上以 system_server 常驻服务的方式实现无痕、高性能、可远程批量管理的设备指纹改写。

---

## 一、系统架构

```
┌─────────────────────────────────────────────────────────────────────────┐
│                           PC 管理端 / 调度脚本                           │
│                  (Python / curl / 浏览器访问 HTTP API)                   │
└────────────┬────────────────────────────────────────────┬───────────────┘
             │ ① 采集任务下发                              │ ⑤ 改机配置下发
             ▼                                            ▼
┌────────────────────────┐              ┌────────────────────────────────┐
│  collector-app (APK)   │              │   param-server (Go + Gin)      │
│  ───────────────────   │   ② 上传     │  ──────────────────────────    │
│  · 真机/云真机采集     │ ───────────▶ │  · 135 机型指纹库              │
│  · Build/Sensors/WiFi  │   JSON       │  · 10 国家运营商配置           │
│  · 三种触发方式        │              │  · 75 项参数生成 + 8 条自洽校验│
│  · HTTP 上传 / 本地导出│              │  · SQLite 永久去重             │
└────────────────────────┘              │  · APIKey 鉴权                 │
                                        │  · Docker Compose 一键部署     │
                                        └─────────────┬──────────────────┘
                                                      │ ③ 随机/批量生成参数
                                                      ▼
┌──────────────────────────────────────────────────────────────────────┐
│                    AOSP 14 改机设备 (Pixel 6/7/8)                    │
│  ──────────────────────────────────────────────────────────────────  │
│  aosp-spoof/  →  编译进 framework.jar + system_server                │
│  · SpoofManagerService   (系统服务，Binder 注册为 "spoof")           │
│  · 19 个 patches         (Build / Telephony / WiFi / 传感器 / HAL)   │
│  · SpoofHttpServer:8765  (设备端 RESTful API，PC 可远程下发)         │
│  · /persist/spoof/       (配置持久化，survive 恢复出厂)              │
└──────────────────────────────────────────────────────────────────────┘
```

**数据流：** 真机采集 → ②上传 JSON → ③生成自洽参数 → ⑤下发到改机设备 → 设备运行时拦截 framework API 返回伪造值

---

## 二、子模块导航

| 子模块 | 路径 | 技术栈 | 文档 |
|--------|------|--------|------|
| **AOSP 改机系统** | [aosp-spoof/](aosp-spoof/) | AOSP 14 framework + HAL + SELinux | [aosp-spoof/README.md](aosp-spoof/README.md) |
| **参数服务器** | [param-server/](param-server/) | Go + Gin + SQLite + Docker | [param-server/README.md](param-server/README.md) |
| **真机采集 App** | [collector-app/](collector-app/) | Android (Java) + Gradle | [collector-app/README.md](collector-app/README.md) |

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
                                          ⑤ POST /profiles/random           │
                                          或 /profiles/batch                 │
┌──────────────────────┐ ◀─────────────────────────────────────────────────┘
│  PC 调度脚本         │
│  (Python/批量ADB)    │
└────────┬─────────────┘
         │ ⑥ adb push spoof_<serial>.json
         │    adb shell am broadcast -a com.android.spoofmanager.APPLY
         │    或 HTTP POST /api/spoof (端口 8765)
         ▼
┌────────────────────────────────────────────┐
│  AOSP 改机设备                             │
│  ──────────────────────────────────────    │
│  · SpoofManagerService.apply()             │
│  · ro.* 属性 → boot 阶段注入               │
│  · 动态标识 → Binder 实时查询              │
│  · 传感器 → Java+HAL 双层伪造              │
│  · /persist/spoof/spoof_config.json 持久化 │
└────────────────────────────────────────────┘
         │
         │ ⑦ 验证
         ▼
   adb getprop / settings get / logcat
```

### 阶段说明

| 阶段 | 执行位置 | 关键产物 |
|------|---------|---------|
| ① 采集 | 真机/云真机平台 | DeviceCollector 读取 Build/Sensors/WiFi/Battery |
| ② 上传 | collector-app → param-server | POST `/api/v1/profiles/upload`，机型入指纹库 |
| ③ 入库 | param-server | `gen.AddProfile()` 内存生效 + SQLite `meta` 表持久化 |
| ④ 生成 | param-server | `/api/v1/profiles/random` 或 `/batch`，75 项参数 + 8 条自洽 |
| ⑤ 下发 | PC 调度脚本 | `adb push` JSON 文件 + `am broadcast` 触发应用 |
| ⑥ 应用 | AOSP 改机设备 | `SpoofManagerService.apply()` 写 persist + 注入属性 |
| ⑦ 验证 | PC | `adb getprop` / `settings get` / `logcat -s SpoofManagerService` |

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

详见 [param-server/README.md](param-server/README.md#一部署)。

### 4.2 采集真机参数（云真机平台）

```bash
# 编译 APK
cd collector-app && ./gradlew assembleDebug

# 批量采集（云平台 ADB 通道）
adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
adb -s <serial> shell am broadcast -a com.collector.app.COLLECT \
    --es server "http://<param-server-ip>:8000" \
    --es apikey "your-secret-key" \
    --ez upload true
```

详见 [collector-app/README.md](collector-app/README.md#三使用)。

### 4.3 编译刷入改机系统（AOSP 设备）

```bash
# 1. 同步 AOSP 14 源码
repo init -u https://android.googlesource.com/platform/manifest -b android-14.0.0_r73
repo sync -c -j8

# 2. 复制 aosp-spoof/ 到 AOSP 树对应路径
cp -r aosp-spoof/frameworks/* ~/aosp/frameworks/
cp -r aosp-spoof/system/* ~/aosp/system/
# ...（完整列表见 aosp-spoof/README.md 第二节）

# 3. 按 patches/01-19 修改现有文件

# 4. 编译刷入
cd ~/aosp && source build/envsetup.sh
lunch aosp_oriole-userdebug    # Pixel 6
make -j$(nproc)
fastboot flashall -W
```

详见 [aosp-spoof/README.md](aosp-spoof/README.md#三部署步骤)。

### 4.4 远程下发改机配置（PC → 设备）

改机设备启动后，端口 8765 暴露 HTTP API（设备 IP 可达即可，无需 ADB）：

```bash
# 探活
curl http://<device-ip>:8765/api/health

# 按 profile 随机生成并应用
curl -X POST http://<device-ip>:8765/api/spoof \
    -H "Content-Type: application/json" \
    -H "X-API-Key: <可选，未配置则开放>" \
    -d '{"profileId":"pixel_7"}'

# 验证
adb shell getprop ro.product.model
adb shell settings get secure android_id
```

完整 API 列表见 [aosp-spoof/README.md 第六节 HTTP API 速查](aosp-spoof/README.md#七http-api-速查端口-8765)。

---

## 五、版本与机型支持

| 项 | 值 |
|----|-----|
| AOSP 版本 | `android-14.0.0_r73`（Build AP2A.240905.003.F1） |
| 推荐机型 | Pixel 7 / 7 Pro（驱动支持到 2024-09） |
| 性价比机型 | Pixel 6 / 6 Pro（二手 ~¥800-1200） |
| 长期维护 | Pixel 8 系列（官方更新到 2030） |
| 编译机配置 | 16 核 / 64GB RAM / 500GB NVMe（推荐） |

完整机型支持表见 [aosp-spoof/README.md 第 1.3 节](aosp-spoof/README.md#13-可刷机型支持表aosp-14-android-1400_r73)。

---

## 六、安全与合规

- 本系统**仅用于合法的设备测试 / 开发 / 安全研究场景**。
- 改机后 SafetyNet / Play Integrity **硬件证书证明会失败**（未处理 Keymaster HAL），基础 CTS 属性可通过。
- `/persist/spoof/spoof_config.json` 含真实设备快照，注意物理保护。
- param-server 必须设置强随机 `PARAM_SERVER_API_KEY`，否则任何人可拉取参数。
- 设备端 HTTP API（端口 8765）建议通过 `adb shell setprop persist.spoof.api_key <key>` 设置鉴权，否则开放模式下任何局域网设备可调用。
- 建议关闭系统自动 OTA，避免 framework 修改被覆盖。

---

## 七、目录结构

```
amzos/
├── aosp-spoof/                     # AOSP 改机系统（编译进 framework.jar）
│   ├── frameworks/                 # 新增 Java/AIDL 源码
│   ├── hardware/                   # 虚拟传感器 HAL（C/C++）
│   ├── packages/apps/SpoofManager/ # 系统改机管理 App
│   ├── patches/                    # 19 个补丁文档 + AOSP14 迁移清单
│   ├── scripts/                    # deploy.sh / verify.sh
│   ├── system/                     # profiles.json + SELinux 策略
│   └── README.md
├── param-server/                   # 参数服务器（Go）
│   ├── cmd/server/                 # 入口
│   ├── internal/                   # api/generator/model/store
│   ├── data/                       # 135 机型 + 10 国家
│   ├── Dockerfile + docker-compose.yml
│   └── README.md
├── collector-app/                  # 真机采集 App（Android）
│   ├── app/                        # APK 源码
│   ├── gradlew / wrapper
│   └── README.md
└── README.md                       # 本文档
```

---

## 八、各子系统速查

| 任务 | 入口 |
|------|------|
| 部署参数服务器 | [param-server/README.md#一部署](param-server/README.md#一部署) |
| 编译采集 App | [collector-app/README.md#二构建](collector-app/README.md#二构建) |
| 部署 AOSP 改机系统 | [aosp-spoof/README.md#三部署步骤](aosp-spoof/README.md#三部署步骤) |
| ADB 改机命令 | [aosp-spoof/README.md#六adb-速查](aosp-spoof/README.md#六adb-速查) |
| HTTP API（端口 8765） | [aosp-spoof/README.md#七http-api-速查端口-8765](aosp-spoof/README.md#七http-api-速查端口-8765) |
| 19 个补丁文档 | [aosp-spoof/patches/](aosp-spoof/patches/) |
| 13→14 迁移清单 | [aosp-spoof/patches/AOSP14_MIGRATION.md](aosp-spoof/patches/AOSP14_MIGRATION.md) |
| 常见问题 | [aosp-spoof/README.md#八常见问题](aosp-spoof/README.md#八常见问题) |
