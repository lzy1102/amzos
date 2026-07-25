# 补丁 23：身份槽位（同设备多身份秒切）

## 目标文件
- 新增 `frameworks/base/services/core/java/com/android/server/spoof/IdentitySlot.java`（已新增）
- 修改 `frameworks/base/services/core/java/com/android/server/spoof/SpoofManagerService.java`（注入 mSlotManager）
- 修改 `frameworks/base/services/core/java/com/android/server/spoof/SpoofShellCommand.java`（追加子命令）
- 修改 `frameworks/base/core/java/android/spoof/ISpoofManager.aidl`（新增 4 个接口）
- 修改 `system/sepolicy/private/spoof_file_contexts`（追加 slots 路径）
- 修改 `system/sepolicy/private/spoof_server.te`（沿用，无新增）

## 背景
[patches/16_SpoofHttpServer.md](16_SpoofHttpServer.md) 解决的是同设备同身份的改机切换，[patches/15_AntiDetect.md](15_AntiDetect.md) 提供基础反检测。但当用户在同一台设备上需要多个 Amazon 账号（如 amazon_john / amazon_mary）时，每次切账号都必须重新登录，登录态 token 绑定设备硬件 + 改机指纹，强制切换会导致：
- App 数据库中的加密 token 用新身份的 KeyStore 解密失败（因 KeyStore 硬件绑定）
- 后台服务（GMS / 系统 push）残留旧账号数据，引起新账号风控
- force-stop 后重启 App 慢，影响生产效率

身份槽位机制预存每个账号的完整快照（改机配置 + App /data/data tar），切换时一键还原，无需重新登录。

## IdentitySlot.java 结构

### 数据类 `IdentitySlot`
```java
public class IdentitySlot {
    public String slotName;                      // 如 "amazon_john"
    public SpoofConfig identity;                 // 该槽位的改机配置
    public Map<String, File> appData;            // <pkg, tar.gz> 数据快照路径
    public long createdAt;                       // 创建时间戳
}
```

### 单例 `IdentitySlotManager`
```java
public static final class IdentitySlotManager {
    void setSlotManagerService(SpoofManagerService service);  // 注入引用
    List<IdentitySlot> loadAllSlots();                         // 从 /persist/spoof/slots/ 加载
    boolean saveSlot(IdentitySlot slot);                       // 持久化到 <slotName>.slot
    boolean switchSlot(String slotName);                       // 4 步切换流程
    boolean deleteSlot(String slotName);                      // 删 .slot 与关联 tar.gz
    List<String> listSlots();                                  // 列槽位名
    boolean saveSlotFromCurrent(String name, List<String> pkgs);  // 从当前改机+App数据存槽位
}
```

`switchSlot` 的 4 步流程：
1. **应用 identity overrides**：遍历 `slot.identity.overrides`，逐项调 `mService.setOverride()`，再 `mService.apply(false)`
2. **还原各 App 数据**：对 `slot.appData` 中每个 `<pkg, tar>` 执行 `force-stop pkg` → `rm -rf /data/data/<pkg>` → `tar -xzpf <tar> -C /data/data` → `restorecon -R /data/data/<pkg>`
3. **force-stop 所有相关 App**：确保切完配置后 App 重启读新值
4. **写日志**：通过 `mService.log("switchSlot -> " + slotName + ...)`

## 集成点 1：SpoofManagerService 注入 mSlotManager

**定位**：`SpoofManagerService` 构造函数末尾。

**修改前**：
```java
public SpoofManagerService(Context context) {
    mContext = context;
    ensureDir(SPOOF_DIR);
    ensureDir(BACKUP_DIR);
    mConfig = loadConfig();
    applyOverridesLocked(false);
    log("SpoofManagerService started, overrides=" + mConfig.overrides.size());
}
```

**修改后**：
```java
public SpoofManagerService(Context context) {
    mContext = context;
    ensureDir(SPOOF_DIR);
    ensureDir(BACKUP_DIR);
    ensureDir(IdentitySlot.SLOTS_DIR);
    mConfig = loadConfig();
    applyOverridesLocked(false);
    // 注入身份槽位管理器
    IdentitySlot.IdentitySlotManager slotMgr = IdentitySlot.getManager();
    slotMgr.setSlotManagerService(this);
    log("SpoofManagerService started, overrides=" + mConfig.overrides.size()
            + " slots=" + slotMgr.listSlots().size());
}
```

> 不需要在类字段中持有 `mSlotManager`，因为 `IdentitySlot.getManager()` 是单例，
> 后续直接通过该单例访问，避免 SpoofManagerService 与 IdentitySlotManager 双向持有。

## 集成点 2：AIDL 接口扩展

**修改文件**：`frameworks/base/core/java/android/spoof/ISpoofManager.aidl`

**追加内容**：
```aidl
    // ============ 身份槽位（补丁 23） ============

    // 切换到指定身份槽位。返回 true 表示成功
    boolean switchSlot(String slotName);

    // 列出所有已保存的身份槽位名
    List<String> listSlots();

    // 把当前改机配置 + 指定 App 数据保存为新槽位
    // pkgs: 要打包的 App 包名列表
    boolean saveSlot(String slotName, in List<String> pkgs);

    // 删除指定身份槽位（同时删 .slot 与关联 tar.gz）
    boolean deleteSlot(String slotName);
```

**SpoofManagerService 实现追加**（在 ISpoofManager.Stub 实现末尾）：
```java
@Override
public boolean switchSlot(String slotName) {
    enforceManage();
    return IdentitySlot.getManager().switchSlot(slotName);
}

@Override
public List<String> listSlots() {
    return IdentitySlot.getManager().listSlots();
}

@Override
public boolean saveSlot(String slotName, List<String> pkgs) {
    enforceManage();
    return IdentitySlot.getManager().saveSlotFromCurrent(slotName, pkgs);
}

@Override
public boolean deleteSlot(String slotName) {
    enforceManage();
    return IdentitySlot.getManager().deleteSlot(slotName);
}
```

## 集成点 3：cmd spoof 子命令

**修改文件**：`frameworks/base/services/core/java/com/android/server/spoof/SpoofShellCommand.java`

**修改前**（onCommand 内 switch）：
```java
switch (target) {
    case "get":       return cmdGet(pw);
    case "set":       return cmdSet(pw);
    // ... 其他
    default:          return handleDefaultCommands(target);
}
```

**修改后**：
```java
switch (target) {
    case "get":         return cmdGet(pw);
    case "set":         return cmdSet(pw);
    // ... 其他
    case "switch-slot": return cmdSwitchSlot(pw);
    case "list-slots":  return cmdListSlots(pw);
    case "save-slot":   return cmdSaveSlot(pw);
    case "delete-slot": return cmdDeleteSlot(pw);
    default:            return handleDefaultCommands(target);
}
```

**追加 4 个 cmd 方法 + onHelp 帮助文本**：
```java
private int cmdSwitchSlot(PrintWriter pw) {
    String name = getNextArgRequired();
    boolean ok = mService.switchSlot(name);
    pw.println(ok ? "Switched to slot: " + name : "Switch failed for slot: " + name);
    return ok ? 0 : 1;
}

private int cmdListSlots(PrintWriter pw) {
    List<String> slots = mService.listSlots();
    if (slots.isEmpty()) {
        pw.println("(no slots saved)");
    } else {
        pw.println("Saved slots (" + slots.size() + "):");
        for (String s : slots) pw.println("  " + s);
    }
    return 0;
}

private int cmdSaveSlot(PrintWriter pw) {
    String name = getNextArgRequired();
    List<String> pkgs = new ArrayList<>();
    String opt;
    while ((opt = getNextOption()) != null) {
        if ("-p".equals(opt)) {
            String plist = getNextArgRequired();
            for (String p : plist.split(",")) {
                String t = p.trim();
                if (!t.isEmpty()) pkgs.add(t);
            }
        }
    }
    boolean ok = mService.saveSlot(name, pkgs);
    pw.println(ok ? "Slot saved: " + name + " (" + pkgs.size() + " pkgs)"
                  : "Save failed for slot: " + name);
    return ok ? 0 : 1;
}

private int cmdDeleteSlot(PrintWriter pw) {
    String name = getNextArgRequired();
    boolean ok = mService.deleteSlot(name);
    pw.println(ok ? "Slot deleted: " + name : "Delete failed for slot: " + name);
    return ok ? 0 : 1;
}
```

**onHelp 追加**：
```java
pw.println("  switch-slot <name>");
pw.println("    Switch to a saved identity slot (apply overrides + restore app data).");
pw.println("  list-slots");
pw.println("    List all saved identity slots.");
pw.println("  save-slot <name> -p pkg1,pkg2,...");
pw.println("    Save current spoof config + selected app data as a new slot.");
pw.println("  delete-slot <name>");
pw.println("    Delete a saved identity slot and its associated tar.gz files.");
```

## 集成点 4：SELinux file_contexts

**修改文件**：`system/sepolicy/private/spoof_file_contexts`

**追加内容**：
```
# 身份槽位目录（补丁 23）
/persist/spoof/slots(/.*)?                   u:object_r:persist_spoof_data_file:s0
/persist/spoof/slots/.*\.slot                u:object_r:persist_spoof_data_file:s0
/persist/spoof/slots/.*\.tar\.gz            u:object_r:persist_spoof_data_file:s0
```

> `persist_spoof_data_file` 已在 [spoof_server.te](../system/sepolicy/private/spoof_server.te) 中声明，system_server 已有 create_dir_perms / create_file_perms，无需在 .te 文件追加新规则。slots 子目录继承父目录类型即可。

## 使用场景

### 场景 1：同设备多个 Amazon 账号秒切

```bash
# 1. 第一次：配置好账号 A 的改机参数 + 登录账号 A
adb shell cmd spoof random pixel_7
adb shell cmd spoof apply --persist
# 登录 Amazon App（手动）
# ...

# 2. 把账号 A 的完整快照存为槽位 amazon_john
adb shell cmd spoof save-slot amazon_john -p com.amazon.mShop.android,com.amazon.kindle

# 3. 配置账号 B 改机参数 + 登录账号 B
adb shell cmd spoof random pixel_7
adb shell cmd spoof apply --persist
# 登录 Amazon App（手动）

# 4. 把账号 B 存为槽位 amazon_mary
adb shell cmd spoof save-slot amazon_mary -p com.amazon.mShop.android,com.amazon.kindle

# 5. 后续秒切：从 john 切到 mary
adb shell cmd spoof switch-slot amazon_mary
# 完成：4 步流程自动执行，App 自动重启读新数据

# 6. 列出所有槽位
adb shell cmd spoof list-slots
# Saved slots (2):
#   amazon_john
#   amazon_mary
```

### 场景 2：与 KeyStore Dumper 联动（跨设备还原后）

跨设备还原 App 数据后，KeyStore 密钥硬件绑定导致 token 解密失败。流程：

1. 在原设备用 ZygiskSpoof 模块 dump 出明文密钥（[packages/modules/ZygiskSpoof/KeyStoreDumper.cpp](../packages/modules/ZygiskSpoof/KeyStoreDumper.cpp)）
2. dump 完成触发 `persist.spoof.ks_dump_done=1:<pkg>`，SpoofManagerService 监听到后用 dump 的密钥离线解密 token
3. 把改机配置 + 还原后的 App 数据保存为槽位
4. 在新设备用 `cmd spoof switch-slot <name>` 还原

## 限制

1. **磁盘空间占用**：每个槽位保存完整的 App 数据 tar.gz，单 App 数据从几 MB（轻量 App）到几百 MB（重度 App 如微信、淘宝）不等。10 个槽位可能占用数 GB。建议：
   - 仅打包 App 的 `/data/data/<pkg>` 与 `/data/media/0/Android/data/<pkg>` 中必要子目录
   - 定期清理过期槽位：`cmd spoof delete-slot <name>`
   - 在 IdentitySlotManager 中添加自动轮转（类似 [SpoofManagerService](../frameworks/base/services/core/java/com/android/server/spoof/SpoofManagerService.java) 的 rotateBackups）

2. **改机值与 KeyStore 联动**：切槽位时身份变更，但 KeyStore 仍用新设备硬件密钥。若 App 的 token 用旧设备的硬件密钥加密，跨设备场景仍需 KeyStore Dumper 协助。同设备内多账号切换无此问题。

3. **force-stop 时机**：还原 App 数据前必须 force-stop，否则 App 仍持有旧 fd 写入会冲突。当前实现已正确处理。

4. **未处理 /data/media**：当前 tar.gz 仅打包 `/data/data/<pkg>`，未包含 `/data/media/0/Android/data/<pkg>`（外部存储 App 数据）。大型 App 可能在外部存储有图片缓存等数据，需在 `saveSlotFromCurrent` 中追加打包路径。

5. **多用户/工作资料**：当前实现假设所有 App 在 user 0。多用户场景需把 `tar -C /data/data` 改为 `tar -C /data/user/<u>`，且 force-stop 指定 user。

## 与其他补丁的协作

- [patches/05_SystemProperties.md](05_SystemProperties.md) + [patches/20_NativePropHook.md](20_NativePropHook.md)：切槽位时 `applyOverridesLocked` 借助已有的属性改写链路，让 ro.* 立即生效。
- [patches/21_KeymasterHAL.md](21_KeymasterHAL.md)：切槽位时若启用 Keymaster attestation 覆盖，可按槽位独立设置 `persist.spoof.km_attest_override`。
- [packages/modules/ZygiskSpoof/KeyStoreDumper.cpp](../packages/modules/ZygiskSpoof/KeyStoreDumper.cpp)：跨设备还原场景下，先 dump 明文密钥，再把"明文密钥 + 还原 App 数据"打包为槽位。
- [patches/15_AntiDetect.md](15_AntiDetect.md)：槽位切换瞬间是检测最易暴露的时机（属性跳变），AntiDetect 的延迟生效机制可平滑过渡。

## 验证

```bash
# 1. 创建两个槽位
adb shell cmd spoof random pixel_7
adb shell cmd spoof apply --persist
adb shell cmd spoof save-slot amazon_john -p com.amazon.mShop.android

adb shell cmd spoof random pixel_7
adb shell cmd spoof apply --persist
adb shell cmd spoof save-slot amazon_mary -p com.amazon.mShop.android

# 2. 列出
adb shell cmd spoof list-slots

# 3. 切到 john，确认 Amazon App 显示账号 A
adb shell cmd spoof switch-slot amazon_john
adb shell am start -n com.amazon.mShop.android/.MainActivity
# 应看到已登录账号 A

# 4. 切到 mary，确认显示账号 B（无需重新登录）
adb shell cmd spoof switch-slot amazon_mary
adb shell am start -n com.amazon.mShop.android/.MainActivity
# 应看到已登录账号 B

# 5. 验证磁盘占用
adb shell du -sh /persist/spoof/slots/
# amazon_john.slot + amazon_john_com.amazon.mShop.android.tar.gz
# amazon_mary.slot + amazon_mary_com.amazon.mShop.android.tar.gz

# 6. 删除槽位
adb shell cmd spoof delete-slot amazon_mary
adb shell cmd spoof list-slots
# 仅剩 amazon_john
```
