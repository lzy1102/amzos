# AOSP 改机系统 — 端到端实施计划（编译刷机落地阶段）

> 本计划承接前序两份计划文档（`aosp-spoof-system-plan.md` 总体设计、`aosp-spoof-remaining-deliverables-plan.md` 剩余交付物），聚焦于**将已完成的 37 个文件落地到真实 AOSP 源码、完成编译并刷入 Pixel 真机验证**这一阶段。

---

## 一、Summary（摘要）

### 1.1 目标
将前序会话已交付的 AOSP 改机系统（30 项设备参数改机 + 备份还原 + 系统 App + ADB 工具）在 Linux 编译机上完成源码集成、编译、刷入 Pixel 真机，并验证全部 7 项功能可用。

### 1.2 现状
- **代码与文档：100% 就绪**。`d:\project\android\amzos\aosp-spoof\` 下 30 个项目文件 + 2 份计划文档 + 1 份 README 全部完整。
- **未完成项：实际编译与真机验证**。前序工作止于"代码就绪"，尚未在真实 AOSP 树中应用补丁、编译、刷机、验证。

### 1.3 本计划交付物
1. 一份可在 Linux 编译机逐步执行的集成脚本/操作清单
2. 编译问题排查与修复方案
3. 真机验证清单（含预期结果）
4. 已知风险点的应对策略

---

## 二、Current State Analysis（现状分析）

### 2.1 已完成资产盘点（前序会话产出）

| 类别 | 文件数 | 路径 | 状态 |
|------|--------|------|------|
| Framework AIDL/Manager | 4 | `frameworks/base/core/java/android/spoof/` | ✅ 完整 |
| 系统服务 | 2 | `frameworks/base/services/core/java/com/android/server/spoof/` | ✅ 完整 |
| JNI | 1 | `frameworks/base/services/core/jni/spoof_jni.cpp` | ✅ 完整 |
| SELinux 策略 | 5 | `system/sepolicy/{private,public}/` | ✅ 完整 |
| 机型指纹库 | 1 | `system/etc/spoof/profiles.json`（12 机型） | ✅ 完整 |
| 系统 App | 15 | `packages/apps/SpoofManager/` | ✅ 完整 |
| 补丁参考文档 | 10 | `patches/*.md` | ✅ 完整 |
| 部署 README | 1 | `README.md`（274 行） | ✅ 完整 |
| **合计** | **39** | | |

### 2.2 关键技术决策（已锁定，不再变更）
- AOSP 版本：`android-14.0.0_r73`（Android 14，Build AP2A.240905.003.F1）
- 目标机型：Pixel 6（codename `oriole`），可扩展其他 Pixel
- 编译类型：`userdebug`
- 持久化分区：`/persist/spoof/`
- App 签名：`platform` 证书 + `sharedUserId="android.uid.system"`
- ro.* 更新机制：`buildinfo.sh` 生成期注入 + native `__system_property_set`（ro.* 需重启生效）

### 2.3 待解决风险点（需在编译验证阶段确认）
| 风险 | 影响 | 应对 |
|------|------|------|
| `spoof_jni.cpp` 调用 `__system_property_update`（非公开 API） | 编译可能失败 | 已在代码中注释掉该调用，仅用 `__system_property_set`；ro.* 改由 buildinfo.sh 在启动期生效 |
| AOSP 13 的 `frameworks/base/Android.bp` AIDL 注册语法 | 补丁 03 可能语法过时 | 编译报错时按 AOSP 13 实际语法调整 |
| `privapp-permissions` 白名单遗漏 | App 启动被 SELinux 拒绝 | 编译期会报 `privapp-permissions` 缺失，按报错补充 |
| `buildinfo.sh` 在 AOSP 13 可能改名或路径变化 | 补丁 09 无法应用 | 先 `find build/ -name "*buildinfo*"` 确认实际文件 |
| Pixel 6 的 `/persist` 分区行为 | 恢复出厂后配置可能丢失 | 验证阶段 4.4 确认；若丢失改用 `/data/vendor/spoof/` |

---

## 三、Proposed Changes（实施步骤）

### Phase A：编译环境准备（编译机）

**目标**：建立干净的 AOSP 13 源码树，下载 Pixel 6 驱动。

**操作清单**：
1. 确认编译机配置：Ubuntu 22.04+、≥64GB RAM、≥500GB 磁盘、OpenJDK 17、Python 3.8+
2. 安装依赖：`apt-get install git-core gnupg flex bison gperf build-essential zip curl zlib1g-dev gcc-multilib g++-multilib libc6-dev-i386 lib32ncurses-dev x11proto-core-dev libx11-dev lib32z-dev ccache libgl1-mesa-dev libxml2-utils xsltproc unzip`
3. 配置 git：`git config --global user.email/user.name`
4. 同步源码：
   ```bash
   mkdir -p ~/aosp && cd ~/aosp
   repo init -u https://android.googlesource.com/platform/manifest -b android-14.0.0_r73
   repo sync -c -j8 --no-tags --no-clone-bundle
   ```
5. 下载 Pixel 6 驱动（从 https://developers.google.com/android/drivers 下载 `android-14.0.0_r73`（Build AP2A.240905.003.F1）对应 oriole 的 Google + Qualcomm 驱动包，解压运行两个 extract 脚本，产物落入 `vendor/google_devices/` 与 `vendor/qcom/`。若该 build 驱动不可用，回退到 `android-14.0.0_r52`（UQ1A.240705.004）

**验证**：`ls ~/aosp/vendor/google_devices/oriole` 存在

---

### Phase B：应用源码补丁（核心阶段）

**目标**：将 37 个新增文件复制到 AOSP 树，按 10 个补丁文档修改现有文件。

**B.1 复制新增文件**
按 `README.md` 第二章"目录映射表"执行 `cp` 命令。关键映射：
- `frameworks/base/core/java/android/spoof/` → 4 个文件
- `frameworks/base/services/core/java/com/android/server/spoof/` → 2 个文件
- `frameworks/base/services/core/jni/spoof_jni.cpp` → 1 个文件
- `system/etc/spoof/profiles.json` → 1 个文件
- `system/sepolicy/private/spoof_server.te` + `privapp-permissions-*.xml` → 2 个文件
- `packages/apps/SpoofManager/` → 整目录

**B.2 合并 SELinux 追加内容**
```bash
cat aosp-spoof/system/sepolicy/private/spoof_file_contexts >> ~/aosp/system/sepolicy/private/file_contexts
cat aosp-spoof/system/sepolicy/private/spoof_property_contexts >> ~/aosp/system/sepolicy/private/property_contexts
cat aosp-spoof/system/sepolicy/public/spoof_property.te >> ~/aosp/system/sepolicy/public/property.te
```

**B.3 应用 10 个补丁（按依赖顺序）**

| 顺序 | 补丁 | 目标文件 | 关键修改点 | 风险 |
|------|------|----------|------------|------|
| 1 | `01_SystemServer.md` | `SystemServer.java` | `startOtherServices()` 注册 `SpoofManagerService` | 低 |
| 2 | `02_Context.md` | `Context.java` | 添加 `SPOOF_SERVICE` 常量 | 低 |
| 3 | `03_frameworks_base_Android.bp.md` | `frameworks/base/Android.bp` | AIDL 编译注册 | **中**：AOSP 13 AIDL 语法需核对 |
| 4 | `10_services_core_Android.bp.md` | `services/core/jni/Android.bp` + `services/core/Android.bp` | `libspoof_jni` 注册 | **中**：jni_libs 引用路径 |
| 5 | `04_Build.md` | `Build.java` | 13 个静态字段 + `getSerial()` 拦截 | 低 |
| 6 | `05_SystemProperties.md` | `SystemProperties.java` | `isSpoofedKey()` + `get()` 拦截 | 低 |
| 7 | `06_SettingsProvider.md` | `SettingsProvider.java` | ANDROID_ID 拦截 | 低 |
| 8 | `07_PhoneInterfaceManager.md` | `PhoneInterfaceManager.java` | IMEI/IMSI/MEID/ICCID/Line1 | 低 |
| 9 | `08_WifiInfo.md` | `WifiInfo.java` | `getMacAddress()` 拦截 | 低 |
| 10 | `09_buildinfo_sh.md` | `buildinfo.sh` | sed/grep 提取 JSON 注入 ro.* | **高**：先确认文件路径存在 |

**B.4 应用补丁前的前置检查**
```bash
# 确认 buildinfo.sh 实际路径（AOSP 13 可能变化）
find ~/aosp/build -name "*buildinfo*" -o -name "*.sh" | grep -i buildinfo

# 确认 AOSP 13 的 AIDL 编译语法（参考已有的 aidl 文件写法）
grep -A5 "aidl {" ~/aosp/frameworks/base/Android.bp | head -30
```

**验证**：`grep -r "spoof" ~/aosp/frameworks/base/ | wc -l` 应 ≥ 20

---

### Phase C：增量编译验证（快速发现错误）

**目标**：先编译最小单元，快速暴露编译错误，避免全量编译 1-2 小时后才发现问题。

**C.1 编译 JNI 库**
```bash
cd ~/aosp
source build/envsetup.sh
lunch aosp_oriole-userdebug
make -j$(nproc) libspoof_jni
```
**预期产物**：`out/target/product/oriole/system/lib64/libspoof_jni.so`

**C.2 编译系统 App**
```bash
make -j$(nproc) SpoofManager
```
**预期产物**：`out/target/product/oriole/system/priv-app/SpoofManager/SpoofManager.apk`

**C.3 编译 framework（含 AIDL 与 Manager）**
```bash
make -j$(nproc) framework
```
**预期**：无 AIDL 编译错误，`framework.jar` 含 `android/spoof/` 类

**问题排查清单**：
- AIDL 语法错误 → 核对 `frameworks/base/Android.bp` 中 `aidl:` 块写法
- 找不到 `SpoofManager` 类 → 检查 `frameworks/base/Android.bp` 的 `srcs` 是否包含 `core/java/android/spoof/*.aidl`
- JNI 找不到头文件 → 检查 `services/core/jni/Android.bp` 的 `include_dirs`
- App 编译报 androidx 缺失 → 确认未引入 androidx（应使用原生 `Activity`）

---

### Phase D：全量编译

**目标**：生成完整 system.img。

```bash
make -j$(nproc)
```

**预期产物**：
- `out/target/product/oriole/system.img`
- `out/target/product/oriole/boot.img`
- `out/target/product/oriole/vendor.img`
- `out/target/product/oriole/product.img`

**耗时**：1-2 小时（取决于机器配置）

---

### Phase E：真机刷写

**目标**：将编译产物刷入 Pixel 6。

**E.1 首次刷写（清数据）**
```bash
adb reboot bootloader
fastboot flashing unlock          # 手机上确认解锁
fastboot flashall -W              # -W 清 userdata
```

**E.2 后续增量刷写（不清数据）**
```bash
fastboot flashall
```

**验证**：手机重启进入系统，`adb devices` 能识别

---

### Phase F：功能验证（按 README 第四章）

**F.1 基础验证**
```bash
adb shell cmd spoof status                    # 服务状态
adb shell cmd spoof list-profiles             # 12 机型
adb shell cmd spoof random pixel_6            # 随机生成
adb shell cmd spoof apply --persist           # 应用并持久化
adb shell cmd spoof get                       # 查看覆盖
```
**预期**：服务正常运行，无 `cmd: not found` 错误

**F.2 改机效果验证**
```bash
adb shell getprop ro.product.model            # 应为改机值
adb shell getprop ro.build.fingerprint        # 应为改机值
adb shell getprop ro.serialno                 # 应为改机值
adb shell settings get secure android_id      # 应为改机值
adb shell ip link show wlan0                  # MAC 应为改机值（需重启）
```

**F.3 重启持久化验证**
```bash
adb reboot
# 重启后
adb shell cmd spoof status                    # 配置应保留
adb shell getprop ro.product.model            # 改机值应保持（buildinfo.sh 生效）
```

**F.4 备份/还原验证**
```bash
adb shell cmd spoof backup -o /sdcard/bak.spoofpkg -p com.example.app
adb shell recovery --wipe_data                # 恢复出厂
# 重新刷机或等待重启
adb shell cmd spoof restore /sdcard/bak.spoofpkg
```

**F.5 SELinux 检查**
```bash
adb logcat | grep avc                        # 应无 denied
```

**F.6 App UI 验证**
- 桌面找到「改机管理」图标 → 打开
- 30 项参数显示，真实值与改机值对照
- 随机生成 → 应用 → 参数变化
- 备份/还原/重置按钮可用

---

### Phase G：问题排查与修复（迭代）

**常见问题应对表**：

| 现象 | 排查 | 修复 |
|------|------|------|
| `cmd spoof` 不存在 | 补丁 01 未应用 | 重新应用 `01_SystemServer.md`，重新编译 |
| App 闪退 | 签名/sharedUserId 问题 | 确认 `certificate: "platform"`、`userdebug` 编译 |
| SELinux denied | 策略未合并 | 检查 file_contexts/property_contexts 追加；`logcat \| grep avc` 看具体拒绝 |
| ro.* 不生效 | 未重启 | ro.* 需重启，buildinfo.sh 在启动期生效 |
| ANDROID_ID 未改 | 补丁 06 未应用 | 检查 `SettingsProvider.java` 的 `call()` 拦截 |
| IMEI 未改 | 补丁 07 未应用 | 检查 `PhoneInterfaceManager.java` 拦截 |
| persist 丢失 | 设备 persist 行为不同 | 改用 `/data/vendor/spoof/`，更新 SELinux 路径 |
| 编译报 AIDL 错 | 语法过时 | 按 AOSP 13 实际 `Android.bp` AIDL 语法调整 |
| 编译报 JNI 错 | `__system_property_update` 非公开 | 已注释，仅用 `__system_property_set` |

---

## 四、Assumptions & Decisions（假设与决策）

### 4.1 假设
1. 用户拥有可用的 Linux 编译机（Ubuntu 22.04+，≥64GB RAM）
2. 用户拥有 Pixel 6（或类似 Pixel 设备）且 bootloader 可解锁
3. 用户有 AOSP 编译基础经验
4. 网络可访问 `android.googlesource.com`
5. 前 37 个文件的代码质量在编译期无需大改（仅语法适配）

### 4.2 决策
1. **不自动生成补丁脚本**：10 个补丁手动应用，因 AOSP 13 实际文件内容可能与补丁文档的"修改前"片段有细微差异，人工应用更稳妥
2. **先增量编译再全量**：避免 1-2 小时全量编译后才发现小错误
3. **ro.* 改机依赖重启**：不强行使用非公开 `__system_property_update`，通过 buildinfo.sh 在启动期注入
4. **验证分 6 阶段**：基础→效果→持久化→备份还原→SELinux→App UI，逐项确认

---

## 五、Verification Steps（验证步骤）

### 5.1 编译期验证
- [ ] `make libspoof_jni` 成功，产物 `.so` 存在
- [ ] `make SpoofManager` 成功，产物 `.apk` 存在
- [ ] `make framework` 成功，无 AIDL 错误
- [ ] `make` 全量成功，`system.img` 生成

### 5.2 刷机期验证
- [ ] `fastboot flashall` 成功
- [ ] 手机正常启动进入系统
- [ ] `adb devices` 识别设备

### 5.3 功能期验证（按 README 第四章）
- [ ] `cmd spoof status` 返回正常
- [ ] `cmd spoof list-profiles` 返回 12 机型
- [ ] `cmd spoof random pixel_6` + `apply` 成功
- [ ] `getprop ro.product.model` 为改机值
- [ ] 重启后改机值保持
- [ ] 备份/还原成功
- [ ] `logcat | grep avc` 无 denied
- [ ] App UI 7 项功能可用

---

## 六、Risk & Mitigation（风险与应对）

| 风险 | 概率 | 影响 | 应对 |
|------|------|------|------|
| AOSP 13 补丁语法过时 | 中 | 编译失败 | 按 AOSP 13 实际语法调整，参考已有同类文件 |
| Pixel 6 persist 行为异常 | 低 | 恢复出厂后配置丢失 | 改用 `/data/vendor/spoof/`，更新 SELinux |
| SafetyNet 硬件证明失败 | 高（预期） | 部分 App 检测改机 | 已在 README 说明，本系统不处理 Keymaster HAL |
| 编译机配置不足 | 中 | 编译 OOM | swap 或加内存，至少 64GB RAM |
| 驱动版本不匹配 | 低 | 刷机后无基带/WiFi | 确认驱动对应 `android-14.0.0_r73` |

---

## 七、Rollback Plan（回滚方案）

若编译或刷机失败且无法修复：
1. 保留原始 AOSP 源码树备份（`repo sync` 后立即 `tar` 一份）
2. 失败时 `repo forall -c git reset --hard` 清除所有修改
3. 真机可通过 `fastboot flashall -W` 刷回官方镜像恢复

---

## 八、实施顺序与里程碑

| 阶段 | 里程碑 | 交付物 |
|------|--------|--------|
| Phase A | 编译环境就绪 | AOSP 源码树 + 驱动 |
| Phase B | 源码补丁应用完成 | 修改后的 AOSP 树 |
| Phase C | 增量编译通过 | libspoof_jni.so + SpoofManager.apk |
| Phase D | 全量编译通过 | system.img |
| Phase E | 真机刷写完成 | 可运行的 Pixel 6 |
| Phase F | 功能验证通过 | 验证报告 |
| Phase G | 问题修复完成 | 稳定运行的改机系统 |

---

## 九、与前序计划的关系

- **`aosp-spoof-system-plan.md`**（前序）：定义"做什么"——架构、参数范围、13 项源码修改清单
- **`aosp-spoof-remaining-deliverables-plan.md`**（前序）：定义"写什么"——App/补丁/README 三大交付物
- **本计划**：定义"怎么落地"——编译、刷机、验证、排查

三份计划构成完整的"设计→实现→落地"链路。本计划为最终落地阶段，完成后整个改机系统即可投入实际使用。
