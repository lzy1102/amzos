# Param Server

参数服务器：为 AOSP 改机系统提供自洽的设备参数下发，保证全局唯一性。

## 特性

- **135 机型指纹库**：来自 AOSP 源码 + MongoDB 真机采集数据集
- **78 项参数生成**：Build / 硬件 / CPU / SIM / 网络 / WiFi / 蓝牙 / 位置 / ANDROID_ID / GAID / 时区 / 语言
- **8 条自洽约束**：SIM 国家=网络国家、serialno=boot.serialno、fingerprint 含 brand/device 等
- **代理 IP 派生地理参数**：传入 `?ip=1.2.3.4`，自动通过 GeoLite2-City.mmdb 派生国家/坐标/时区/语言
- **全局唯一性**：SQLite 永久记录已下发的 serialno/IMEI/android_id/wifi_mac/gaid
- **APIKey 认证**：所有接口需 `X-API-Key` 头
- **采集 App 上传**：支持真机采集 App 通过 HTTP 推送新机型，运行时即时生效
- **单二进制部署**：Go 编译，无运行时依赖，Docker Compose 一键部署

---

## 一、部署

### 1.1 Docker Compose 部署（推荐生产环境）

`docker-compose.yml` 已内置持久化卷、健康检查、自动重启、mmdb 挂载。

```bash
# 1. 进入项目目录
cd param-server

# 2. 复制环境变量模板并修改 APIKey
cp .env.example .env
# 编辑 .env，将 change-me-in-production 改成强随机字符串
# 例如：PARAM_SERVER_API_KEY=sk-9f3c2a8b7e1d4c5f

# 3. （可选）下载 GeoLite2-City.mmdb 启用 IP 派生
#    注册免费 MaxMind 账号：https://www.maxmind.com/en/geolite2/signup
#    下载 GeoLite2-City 二进制格式（.mmdb），放到 data/ 目录
cp /path/to/GeoLite2-City.mmdb data/

# 4. 启动服务
docker compose up -d --build

# 5. 查看状态
docker compose ps
docker compose logs -f param-server

# 6. 健康检查（应返回 {"status":"ok",...}）
curl http://localhost:8000/api/v1/health
```

**未挂载 mmdb 时**：`-mmdb` 路径不存在的文件被忽略，`?ip=` 参数自动回退到 `country`，不影响其他功能。

**持久化说明：**
- Docker 卷 `param-data` 挂载到 `/app/data`
- SQLite 数据库 `issued.db` 永久保留所有已下发参数记录
- 上传的真机机型也会持久化到该卷的 SQLite `meta` 表
- 升级镜像时数据不丢失：`docker compose down && docker compose up -d --build`

**修改端口/APIKey：**
```bash
# 编辑 .env
PARAM_SERVER_API_KEY=your-new-key

# 或直接编辑 docker-compose.yml 的 ports 与 environment
# 然后重启
docker compose up -d
```

### 1.2 纯 Docker 部署

```bash
docker build -t param-server .

docker run -d \
  --name param-server \
  -p 8000:8000 \
  -e PARAM_SERVER_API_KEY="your-secret-key" \
  -v param-data:/app/data \
  param-server
```

### 1.3 二进制直接部署（无 Docker 环境）

```bash
# 编译（跨平台：Linux/Windows/macOS）
CGO_ENABLED=0 GOOS=linux GOARCH=amd64 go build -ldflags="-s -w" -o param-server ./cmd/server

# 运行（mmdb 可选，未指定则禁用 IP 派生）
./param-server \
  -addr=:8000 \
  -api-key="your-secret-key" \
  -profiles=data/profiles-database.json \
  -countries=data/countries.json \
  -db=data/issued.db \
  -mmdb=data/GeoLite2-City.mmdb
```

### 1.4 本地开发

```bash
go mod tidy
go run ./cmd/server -api-key="dev-key" -mmdb=data/GeoLite2-City.mmdb
```

### 1.5 配置参数

| 参数 | 环境变量 | 默认值 | 说明 |
|------|---------|--------|------|
| `-addr` | - | `:8000` | 监听地址 |
| `-api-key` | `PARAM_SERVER_API_KEY` | 必填 | API Key |
| `-profiles` | - | `data/profiles-database.json` | 机型库路径 |
| `-countries` | - | `data/countries.json` | 国家库路径 |
| `-db` | - | `data/issued.db` | SQLite 路径 |
| `-mmdb` | `GEOLITE2_PATH` | 空 | GeoLite2-City.mmdb 路径，启用 IP 派生 |

---

## 二、API 端点

所有接口需 `X-API-Key` 头（健康检查除外）。也兼容 `Authorization: Bearer <key>`。

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/v1/health` | 健康检查 |
| GET | `/api/v1/models` | 列出 135 机型 |
| GET | `/api/v1/countries` | 列出支持的国家 |
| GET | `/api/v1/profiles/random?ip=1.2.3.4` | 生成一套参数（支持 ip/lat/lon/country 4 种地理来源） |
| POST | `/api/v1/profiles/batch` | 批量生成（最多 100 套） |
| POST | `/api/v1/profiles/upload` | **采集 App 上传新机型** |
| POST | `/api/v1/validate` | 校验参数集合自洽性 |
| GET | `/api/v1/issued?profileId=pixel_6` | 查询已下发记录 |

### 2.1 生成一套参数

**地理参数 4 种来源（优先级 `ip` > `lat/lon` > `country`）：**

```bash
# 方式 A：传代理 IP（推荐，参数与代理出口完全自洽）
# 自动通过 mmdb 派生：country / lat / lon / timezone / language / locale_country
curl -H "X-API-Key: your-secret-key" \
     "http://localhost:8000/api/v1/profiles/random?ip=1.2.3.4"

# 方式 B：指定经纬度（旧金山）
curl -H "X-API-Key: your-secret-key" \
     "http://localhost:8000/api/v1/profiles/random?country=us&lat=37.7749&lon=-122.4194"

# 方式 C：仅指定国家（坐标在国家范围内随机）
curl -H "X-API-Key: your-secret-key" \
     "http://localhost:8000/api/v1/profiles/random?country=us"

# 方式 D：指定机型 + 国家
curl -H "X-API-Key: your-secret-key" \
     "http://localhost:8000/api/v1/profiles/random?country=us&profileId=pixel_6"
```

**响应新增字段（与代理 IP 自洽，调用方零配置）：**

```json
{
  "ro.product.model": "Pixel 7",
  "imei": "...",
  "gaid": "550e8400-...",
  "latitude": 37.7749,
  "longitude": -122.4194,
  "timezone": "America/Los_Angeles",
  "language": "en",
  "locale_country": "US",
  "simcountryiso": "us",
  "networkcountryiso": "us",
  ...
}
```

### 2.2 批量生成 10 套

```bash
# 同时代理 IP（10 台都用同一出口 IP）
curl -X POST -H "X-API-Key: your-secret-key" \
     -H "Content-Type: application/json" \
     -d '{"count": 10, "ip": "1.2.3.4", "profileId": "pixel_6"}' \
     http://localhost:8000/api/v1/profiles/batch

# 或指定经纬度
curl -X POST -H "X-API-Key: your-secret-key" \
     -H "Content-Type: application/json" \
     -d '{"count": 10, "country": "us", "profileId": "pixel_6", "lat": 37.7749, "lon": -122.4194}' \
     http://localhost:8000/api/v1/profiles/batch
```

### 2.3 采集 App 上传新机型

接收真机采集 App 推送的完整 Profile，自动加入运行时指纹库并持久化。

```bash
curl -X POST -H "X-API-Key: your-secret-key" \
     -H "Content-Type: application/json" \
     -d '{
       "profileId": "samsung_s24_ultra_real",
       "profile": {
         "profileId": "samsung_s24_ultra_real",
         "displayName": "Samsung Galaxy S24 Ultra",
         "source": "real_device_uploaded",
         "build": {
           "model": "SM-S928B",
           "brand": "samsung",
           "manufacturer": "samsung",
           "device": "e3q",
           "name": "e3xxx",
           "board": "e3q"
         },
         "build_info": {
           "fingerprint": "samsung/e3qxxx/e3q:14/UP1A.231005.007/S928BXXU3AXJB/release-keys",
           "tags": "release-keys",
           "type": "user"
         }
       }
     }' \
     http://localhost:8000/api/v1/profiles/upload
```

**响应：**
```json
{
  "profileId": "samsung_s24_ultra_real",
  "added": true,
  "total_profiles": 136,
  "status": "ok"
}
```

- `added=true`：新增机型，立即参与随机生成
- `added=false`：已存在同 profileId，数据被覆盖更新

---

## 三、对接指南

### 3.1 与 AOSP 改机系统对接

改机系统通过 `/api/v1/profiles/random` 拉取一套参数，写入 `/system/etc/spoof/profiles.json` 后由 `SpoofManagerService` 应用：

```python
# Python 示例：批量为 100 台设备初始化
import requests

SERVER = "http://192.168.5.10:8000"
API_KEY = "your-secret-key"

def init_device(serial: str, country: str = "us"):
    r = requests.get(
        f"{SERVER}/api/v1/profiles/random",
        headers={"X-API-Key": API_KEY},
        params={"country": country, "issuedTo": serial},
        timeout=10,
    )
    r.raise_for_status()
    return r.json()

# 批量
resp = requests.post(
    f"{SERVER}/api/v1/profiles/batch",
    headers={"X-API-Key": API_KEY},
    json={"count": 100, "country": "us", "issuedTo": "batch-init"},
)
params_list = resp.json()["params"]

# 通过 adb 推送到每台设备
for p in params_list:
    serial = p["ro.serialno"]
    with open(f"/tmp/spoof_{serial}.json", "w") as f:
        import json
        json.dump(p, f)
    # adb push /tmp/spoof_<serial>.json /sdcard/spoof/profiles.json
    # adb shell am broadcast -a com.android.spoofmanager.APPLY
```

### 3.2 与真机采集 App 对接

采集 App 在真机/云真机上运行，读取 Build、Sensors、WiFi、蓝牙等信息，构造符合 `Profile` 结构的 JSON，POST 到 `/api/v1/profiles/upload`。

**关键约束：**
1. `profileId` 必须与 `profile.profileId` 一致
2. 必填字段：`build.brand` / `build.model` / `build_info.fingerprint`
3. 推荐命名规则：`<brand>_<model>_real`（如 `samsung_SM-S928B_real`）
4. `source` 字段建议设为 `real_device_uploaded`
5. 上传后立即可用于参数生成（无需重启服务）

**采集 App 完整实现：** 参见 `collector-app/` 目录下的 Android 工程。

### 3.3 与云真机平台对接

云真机平台（如 WeTest、Testin、AWS Device Farm）通常提供 ADB 通道。对接流程：

1. **预装采集 App**：将 `collector-app` 编译为 APK，通过云平台批量安装到目标真机
2. **触发采集**：通过 ADB 启动 App 或广播 Intent
   ```bash
   adb shell am start -n com.collector.app/.MainActivity --es server "http://your-server:8000" --es apikey "your-key"
   # 或无界面广播
   adb shell am broadcast -a com.collector.app.COLLECT --es server "http://your-server:8000" --es apikey "your-key"
   ```
3. **批量回收**：用平台提供的批量 ADB 接口遍历所有真机执行上述命令
4. **校验结果**：调用 `/api/v1/models` 查看新增机型数量

**典型 Python 调度脚本：**
```python
import subprocess

DEVICE_SERIALS = ["device1", "device2", ...]  # 云平台返回的设备列表
SERVER = "http://your-server:8000"
API_KEY = "your-secret-key"
APK_PATH = "./collector-app-release.apk"

for serial in DEVICE_SERIALS:
    # 1. 安装采集 App
    subprocess.run(["adb", "-s", serial, "install", "-r", APK_PATH], check=True)
    # 2. 启动并自动采集上传
    subprocess.run([
        "adb", "-s", serial, "shell", "am", "start", "-n",
        "com.collector.app/.MainActivity",
        "--es", "server", SERVER,
        "--es", "apikey", API_KEY,
    ], check=True)
    # 3. 等待完成（App 内部会显示进度，也可监听 logcat）
    subprocess.run(["adb", "-s", serial, "logcat", "-d", "|", "grep", "Collector:"])
```

---

## 四、项目结构

```
param-server/
├── cmd/server/main.go              # 入口
├── internal/
│   ├── api/handler.go              # HTTP 端点 + APIKey 中间件 + 上传接口
│   ├── generator/
│   │   ├── generator.go            # 参数生成核心 + 8 条自洽校验 + IP 派生 + 运行时 AddProfile
│   │   └── id_gen.go               # IMEI/MAC/AndroidID/GAID 生成
│   ├── geoip/geoip.go              # GeoLite2 mmdb 加载 + IP 查询（可选模块）
│   ├── model/                      # 数据结构
│   └── store/sqlite.go             # SQLite 持久化 + 上传机型 meta 表
├── data/
│   ├── profiles-database.json      # 135 机型指纹库
│   ├── countries.json              # 10 个国家/运营商 + 时区/语言
│   └── GeoLite2-City.mmdb          # MaxMind IP 地理位置库（不入 git，自行下载）
├── Dockerfile                      # 多阶段构建
├── docker-compose.yml              # 一键部署（含 mmdb 挂载）
├── .env.example                    # 环境变量模板
└── README.md                       # 本文档
```

## 五、运维与排障

```bash
# 查看健康状态
curl http://localhost:8000/api/v1/health

# 查看已下发记录
curl -H "X-API-Key: $KEY" "http://localhost:8000/api/v1/issued?profileId=pixel_6"

# 查看当前机型总数
curl -H "X-API-Key: $KEY" http://localhost:8000/api/v1/models | jq '.total'

# 备份数据
docker exec param-server cp /app/data/issued.db /backup/issued-$(date +%Y%m%d).db
docker run --rm -v param-data:/data -v $(pwd):/backup alpine cp /data/issued.db /backup/

# 升级
git pull
docker compose up -d --build
```
