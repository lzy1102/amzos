#!/usr/bin/env python3
"""
AOSP 改机系统 — Patches 自动应用脚本
用法: python3 apply_patches.py <AOSP源码根路径>
"""
import os
import re
import sys

AOSP_ROOT = ""
applied = []
skipped = []
failed = []

def read_file(path):
    try:
        with open(path, 'r', encoding='utf-8') as f:
            return f.read()
    except:
        return None

def write_file(path, content):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, 'w', encoding='utf-8') as f:
        f.write(content)

def already_applied(content, marker):
    """检查是否已经应用过（通过标记文本判断）"""
    return marker in content

def insert_after(content, anchor, insertion, marker=None):
    """在锚点之后插入内容"""
    if marker and already_applied(content, marker):
        return content, 'skipped'
    idx = content.find(anchor)
    if idx == -1:
        return content, 'anchor_not_found'
    # 找到锚点行的末尾
    end = content.find('\n', idx)
    if end == -1:
        end = len(content)
    new_content = content[:end+1] + insertion + '\n' + content[end+1:]
    return new_content, 'applied'

def insert_before(content, anchor, insertion, marker=None):
    """在锚点之前插入内容"""
    if marker and already_applied(content, marker):
        return content, 'skipped'
    idx = content.find(anchor)
    if idx == -1:
        return content, 'anchor_not_found'
    # 找到锚点行的开头
    start = content.rfind('\n', 0, idx) + 1
    new_content = content[:start] + insertion + '\n' + content[start:]
    return new_content, 'applied'

def append_to_file(content, text, marker=None):
    """追加内容到文件末尾"""
    if marker and already_applied(content, marker):
        return content, 'skipped'
    if not content.endswith('\n'):
        content += '\n'
    content += text + '\n'
    return content, 'applied'

def add_import(content, import_line, marker=None):
    """添加import语句（在最后一个import之后）"""
    if marker and already_applied(content, marker):
        return content, 'skipped'
    if import_line in content:
        return content, 'skipped'
    # 找最后一个 import 行
    lines = content.split('\n')
    last_import = -1
    for i, line in enumerate(lines):
        if line.strip().startswith('import '):
            last_import = i
    if last_import == -1:
        # 没有 import，在 package 行之后插入
        for i, line in enumerate(lines):
            if line.strip().startswith('package '):
                lines.insert(i + 1, '')
                lines.insert(i + 2, import_line)
                return '\n'.join(lines), 'applied'
        return content, 'no_import_section'
    lines.insert(last_import + 1, import_line)
    return '\n'.join(lines), 'applied'

def apply_patch(name, target_rel_path, func, *args, **kwargs):
    """应用单个patch"""
    target = os.path.join(AOSP_ROOT, target_rel_path)
    content = read_file(target)
    if content is None:
        failed.append(f"{name}: 文件不存在 {target_rel_path}")
        return
    new_content, status = func(content, *args, **kwargs)
    if status == 'applied':
        write_file(target, new_content)
        applied.append(f"{name}: {target_rel_path}")
        print(f"  ✓ {name}")
    elif status == 'skipped':
        skipped.append(f"{name}: 已应用过")
        print(f"  - {name} (已应用过，跳过)")
    else:
        failed.append(f"{name}: {status} ({target_rel_path})")
        print(f"  ✗ {name}: {status}")

# ============================================================================
# Patch 定义
# ============================================================================

def patch_01_systemserver():
    """Patch 01: 注册 SpoofManagerService 到 SystemServer"""
    target = "frameworks/base/services/java/com/android/server/SystemServer.java"
    content = read_file(os.path.join(AOSP_ROOT, target))
    if content is None:
        # AOSP 14 可能路径不同
        target = "frameworks/base/services/java/com/android/server/SystemServer.java"
        content = read_file(os.path.join(AOSP_ROOT, target))
        if content is None:
            failed.append("Patch 01: SystemServer.java 不存在")
            return

    marker = "SpoofManagerService"

    # 1. 添加 import
    if marker not in content:
        content, s1 = add_import(content, "import com.android.server.spoof.SpoofManagerService;")
    else:
        s1 = 'skipped'

    # 2. 在 startOtherServices 中注册（找到 "Starting phase-" 之前插入）
    insertion = """        // === 改机服务注册 ===
        t = new TimingsAndLog(TAG, "StartSpoofManagerService");
        try {
            mSystemServiceManager.startService(SpoofManagerService.class);
        } catch (Throwable e) {
            reportWbf("starting SpoofManagerService", e);
        }
        t.traceEnd();"""

    if "startService(SpoofManagerService.class)" not in content:
        # 尝试在 "startService(WifiService" 附近插入
        anchor = "startService(WifiService"
        content, s2 = insert_before(content, anchor, insertion)
        if s2 == 'anchor_not_found':
            # 尝试其他锚点
            anchor = "traceEnd();"
            # 找最后一个 traceEnd 之前的位置
            idx = content.rfind('t.traceEnd();')
            if idx != -1:
                # 往后找行尾
                end = content.find('\n', idx)
                content = content[:end+1] + insertion + '\n' + content[end+1:]
                s2 = 'applied'
            else:
                s2 = 'anchor_not_found'
    else:
        s2 = 'skipped'

    if s1 == 'applied' or s2 == 'applied':
        write_file(os.path.join(AOSP_ROOT, target), content)
        applied.append("Patch 01: SystemServer.java")
        print("  ✓ Patch 01: SystemServer")
    elif s1 == 'skipped' and s2 == 'skipped':
        skipped.append("Patch 01: 已应用过")
        print("  - Patch 01 (已应用过)")
    else:
        failed.append(f"Patch 01: import={s1}, register={s2}")
        print(f"  ✗ Patch 01: import={s1}, register={s2}")

def patch_02_context():
    """Patch 02: 添加 SPOOF_SERVICE 常量"""
    target = "frameworks/base/core/java/android/content/Context.java"
    content = read_file(os.path.join(AOSP_ROOT, target))
    if content is None:
        failed.append("Patch 02: Context.java 不存在")
        return

    if 'SPOOF_SERVICE' in content:
        skipped.append("Patch 02: 已应用过")
        print("  - Patch 02 (已应用过)")
        return

    # 在 WINDOW_SERVICE 附近添加
    anchor = 'public static final String WINDOW_SERVICE = "window";'
    insertion = """    /**
     * 改机管理服务。用于修改设备参数、备份/还原环境。
     * @see android.spoof.SpoofManager
     */
    public static final String SPOOF_SERVICE = "spoof";"""

    content, status = insert_before(content, anchor, insertion)
    if status == 'applied':
        write_file(os.path.join(AOSP_ROOT, target), content)
        applied.append("Patch 02: Context.java")
        print("  ✓ Patch 02: Context")
    elif status == 'anchor_not_found':
        # 尝试其他锚点
        anchor = 'ACTIVITY_SERVICE'
        content, status = insert_before(content, anchor, insertion)
        if status == 'applied':
            write_file(os.path.join(AOSP_ROOT, target), content)
            applied.append("Patch 02: Context.java")
            print("  ✓ Patch 02: Context")
        else:
            failed.append("Patch 02: 找不到锚点")
            print("  ✗ Patch 02: 找不到锚点")
    else:
        failed.append(f"Patch 02: {status}")
        print(f"  ✗ Patch 02: {status}")

def patch_03_android_bp():
    """Patch 03: frameworks/base/Android.bp 注册 AIDL 和源文件"""
    target = "frameworks/base/Android.bp"
    content = read_file(os.path.join(AOSP_ROOT, target))
    if content is None:
        failed.append("Patch 03: Android.bp 不存在")
        return

    if 'android/spoof/ISpoofManager.aidl' in content:
        skipped.append("Patch 03: 已应用过")
        print("  - Patch 03 (已应用过)")
        return

    # 尝试在 filegroup framework-aidl 中添加
    # AOSP 14 可能使用不同的结构，尝试多种锚点
    anchors = [
        '"core/java/android/accessibilityservice/IAccessibilityManager.aidl"',
        '"core/java/android/IApartment.aidl"',
        '"core/java/android/bluetooth/IBluetooth.aidl"',
    ]

    inserted = False
    for anchor in anchors:
        if anchor in content:
            insertion = '        "core/java/android/spoof/ISpoofManager.aidl",'
            content, status = insert_before(content, anchor, insertion)
            if status == 'applied':
                # 还需要确保 java 源文件被包含
                # AOSP 14 通常用 glob，所以不需要显式添加
                write_file(os.path.join(AOSP_ROOT, target), content)
                applied.append("Patch 03: Android.bp")
                print("  ✓ Patch 03: Android.bp")
                inserted = True
                break

    if not inserted:
        # 如果找不到锚点，追加到文件末尾
        # 创建一个 filegroup
        append_text = """
// === spoof 改机系统 AIDL ===
filegroup {
    name: "framework-spoof-aidl",
    srcs: [
        "core/java/android/spoof/ISpoofManager.aidl",
    ],
}
"""
        content, status = append_to_file(content, append_text, 'framework-spoof-aidl')
        if status == 'applied':
            write_file(os.path.join(AOSP_ROOT, target), content)
            applied.append("Patch 03: Android.bp (追加filegroup)")
            print("  ✓ Patch 03: Android.bp (追加filegroup)")
        else:
            failed.append("Patch 03: 无法应用")
            print("  ✗ Patch 03: 无法应用")

def patch_04_build():
    """Patch 04: Build.java 属性拦截"""
    target = "frameworks/base/core/java/android/os/Build.java"
    content = read_file(os.path.join(AOSP_ROOT, target))
    if content is None:
        failed.append("Patch 04: Build.java 不存在")
        return

    if 'SpoofOverride' in content:
        skipped.append("Patch 04: 已应用过")
        print("  - Patch 04 (已应用过)")
        return

    # 添加 import
    content, _ = add_import(content, "import android.spoof.SpoofOverride;")

    # 替换 MODEL 等字段（AOSP 15 使用 getString(...) 而非 SystemProperties.get(...)）
    # 同时保留旧格式兼容
    replacements = [
        ('public static final String MODEL = getString("ro.product.model");',
         'public static final String MODEL = SpoofOverride.get("ro.product.model", getString("ro.product.model"));'),
        ('public static final String BRAND = getString("ro.product.brand");',
         'public static final String BRAND = SpoofOverride.get("ro.product.brand", getString("ro.product.brand"));'),
        ('public static final String MANUFACTURER = getString("ro.product.manufacturer");',
         'public static final String MANUFACTURER = SpoofOverride.get("ro.product.manufacturer", getString("ro.product.manufacturer"));'),
        ('public static final String DEVICE = getString("ro.product.device");',
         'public static final String DEVICE = SpoofOverride.get("ro.product.device", getString("ro.product.device"));'),
        ('public static final String PRODUCT = getString("ro.product.name");',
         'public static final String PRODUCT = SpoofOverride.get("ro.product.name", getString("ro.product.name"));'),
        ('public static final String HARDWARE = getString("ro.hardware");',
         'public static final String HARDWARE = SpoofOverride.get("ro.hardware", getString("ro.hardware"));'),
        ('public static final String ID = getString("ro.build.id");',
         'public static final String ID = SpoofOverride.get("ro.build.id", getString("ro.build.id"));'),
        ('public static final String DISPLAY = getString("ro.build.display.id");',
         'public static final String DISPLAY = SpoofOverride.get("ro.build.display.id", getString("ro.build.display.id"));'),
        ('public static final String BOARD = getString("ro.product.board");',
         'public static final String BOARD = SpoofOverride.get("ro.product.board", getString("ro.product.board"));'),
        ('public static final String BOOTLOADER = getString("ro.bootloader");',
         'public static final String BOOTLOADER = SpoofOverride.get("ro.bootloader", getString("ro.bootloader"));'),
        # FINGERPRINT 在 AOSP 15 中使用不同方式，单独处理
        ('public static final String FINGERPRINT = getString("ro.build.fingerprint");',
         'public static final String FINGERPRINT = SpoofOverride.get("ro.build.fingerprint", getString("ro.build.fingerprint"));'),
        # 旧格式兼容
        ('public static final String MODEL = SystemProperties.get("ro.product.model");',
         'public static final String MODEL = SpoofOverride.get("ro.product.model", SystemProperties.get("ro.product.model"));'),
    ]

    count = 0
    for old, new in replacements:
        if old in content:
            content = content.replace(old, new)
            count += 1

    # FINGERPRINT 特殊处理：AOSP 15 可能使用 joinListOrElse 或其他方式
    if 'ro.build.fingerprint' in content and 'SpoofOverride.get("ro.build.fingerprint"' not in content:
        # 查找 FINGERPRINT 字段定义行
        import re as _re
        m = _re.search(r'public static final String FINGERPRINT = [^;]+;', content)
        if m:
            old_line = m.group(0)
            new_line = 'public static final String FINGERPRINT = SpoofOverride.get("ro.build.fingerprint", ' + old_line.split('=', 1)[1].strip().rstrip(';') + ');'
            content = content.replace(old_line, new_line)
            count += 1

    # getSerial 拦截（AOSP 15 通过 IDeviceIdentifiersPolicyService 获取）
    if 'return service.getSerialForPackage' in content:
        content = content.replace(
            'return service.getSerialForPackage(callingPackage, null);',
            'String overridden = SpoofOverride.getOverride("ro.serialno");\n            if (overridden != null) return overridden;\n            return service.getSerialForPackage(callingPackage, null);')
        count += 1
    elif 'return SystemProperties.get("ro.serialno", UNKNOWN);' in content:
        content = content.replace(
            'return SystemProperties.get("ro.serialno", UNKNOWN);',
            'String overridden = SpoofOverride.getOverride("ro.serialno");\n        if (overridden != null) return overridden;\n        return SystemProperties.get("ro.serialno", UNKNOWN);')
        count += 1

    if count > 0:
        write_file(os.path.join(AOSP_ROOT, target), content)
        applied.append(f"Patch 04: Build.java ({count}处修改)")
        print(f"  ✓ Patch 04: Build ({count}处修改)")
    else:
        failed.append("Patch 04: 无匹配")
        print("  ✗ Patch 04: 无匹配")

def patch_05_systemproperties():
    """Patch 05: SystemProperties.java getprop 拦截"""
    target = "frameworks/base/core/java/android/os/SystemProperties.java"
    content = read_file(os.path.join(AOSP_ROOT, target))
    if content is None:
        failed.append("Patch 05: SystemProperties.java 不存在")
        return

    if 'SpoofOverride' in content:
        skipped.append("Patch 05: 已应用过")
        print("  - Patch 05 (已应用过)")
        return

    content, _ = add_import(content, "import android.spoof.SpoofOverride;")

    # 添加 isSpoofedKey 方法
    spoof_method = """
    // === spoof: 改机属性白名单 ===
    private static boolean isSpoofedKey(String key) {
        if (key == null) return false;
        if (key.startsWith("persist.spoof.")) return true;
        if (key.startsWith("ro.product.")) return true;
        if (key.startsWith("ro.build.")) return true;
        if (key.startsWith("ro.boot.")) return true;
        switch (key) {
            case "ro.hardware":
            case "ro.board.platform":
            case "ro.bootloader":
            case "ro.serialno":
            case "ro.sf.lcd_density":
                return true;
        }
        return false;
    }
"""

    # 在类中添加方法（在第一个 native_get 调用之前）
    anchor = 'private static native String native_get(String key, String def);'
    if anchor in content:
        content, _ = insert_before(content, anchor, spoof_method)

    # 拦截 get 方法
    old_get = 'public static String get(@NonNull String key, @Nullable String def) {\n        return native_get(key, def);\n    }'
    new_get = 'public static String get(@NonNull String key, @Nullable String def) {\n        if (isSpoofedKey(key)) {\n            String overridden = SpoofOverride.getOverride(key);\n            if (overridden != null) return overridden;\n        }\n        return native_get(key, def);\n    }'

    if old_get in content:
        content = content.replace(old_get, new_get)
    else:
        # 尝试其他格式
        old_get2 = 'return native_get(key, def);'
        new_get2 = 'if (isSpoofedKey(key)) { String overridden = SpoofOverride.getOverride(key); if (overridden != null) return overridden; } return native_get(key, def);'
        if old_get2 in content:
            content = content.replace(old_get2, new_get2, 1)

    write_file(os.path.join(AOSP_ROOT, target), content)
    applied.append("Patch 05: SystemProperties.java")
    print("  ✓ Patch 05: SystemProperties")

def patch_06_settingsprovider():
    """Patch 06: SettingsProvider ANDROID_ID 拦截"""
    # AOSP 15 路径：frameworks/base/packages/SettingsProvider/src/com/android/providers/settings/
    target = "frameworks/base/packages/SettingsProvider/src/com/android/providers/settings/SettingsProvider.java"
    content = read_file(os.path.join(AOSP_ROOT, target))
    if content is None:
        failed.append("Patch 06: SettingsProvider.java 不存在")
        return

    if 'SpoofOverride' in content:
        skipped.append("Patch 06: 已应用过")
        print("  - Patch 06 (已应用过)")
        return

    content, _ = add_import(content, "import android.spoof.SpoofOverride;")

    # 在 call 方法中拦截
    anchor = 'public Bundle call(String method, String name, Bundle args)'
    insertion = """        // === spoof: ANDROID_ID 拦截 ===
        if ("GET_secure".equals(method) && Settings.Secure.ANDROID_ID.equals(name)) {
            String spoofed = SpoofOverride.getOverride("persist.spoof.android_id");
            if (spoofed != null) {
                Bundle b = new Bundle(1);
                b.putString(Settings.NameValueTable.VALUE, spoofed);
                return b;
            }
        }"""

    content, status = insert_after(content, anchor, insertion)
    if status == 'applied':
        write_file(os.path.join(AOSP_ROOT, target), content)
        applied.append("Patch 06: SettingsProvider.java")
        print("  ✓ Patch 06: SettingsProvider")
    else:
        failed.append(f"Patch 06: {status}")
        print(f"  ✗ Patch 06: {status}")

def patch_07_phoneinterface():
    """Patch 07: PhoneInterfaceManager IMEI/IMSI 拦截"""
    # AOSP 15 路径：packages/services/Telephony/src/com/android/phone/
    target = "packages/services/Telephony/src/com/android/phone/PhoneInterfaceManager.java"
    content = read_file(os.path.join(AOSP_ROOT, target))
    if content is None:
        failed.append("Patch 07: PhoneInterfaceManager.java 不存在")
        return

    if 'SpoofOverride' in content:
        skipped.append("Patch 07: 已应用过")
        print("  - Patch 07 (已应用过)")
        return

    content, _ = add_import(content, "import android.spoof.SpoofOverride;")

    # 为每个方法添加拦截
    interceptions = [
        ('getDeviceId', 'persist.spoof.imei'),
        ('getImei', 'persist.spoof.imei'),
        ('getMeid', 'persist.spoof.meid'),
        ('getSubscriberId', 'persist.spoof.imsi'),
        ('getLine1Number', 'persist.spoof.line1'),
        ('getIccSerialNumberForSubscriber', 'persist.spoof.iccid'),
    ]

    count = 0
    for method, prop in interceptions:
        # 简单的方式：在方法体的第一行添加拦截
        # 查找方法签名后的第一个 {
        pattern = f'public String {method}('
        idx = content.find(pattern)
        if idx == -1:
            continue
        # 找到方法体的开始
        brace_idx = content.find('{', idx)
        if brace_idx == -1:
            continue
        insertion = f'\n        String spoofed = SpoofOverride.getOverride("{prop}");\n        if (spoofed != null) return spoofed;\n'
        # 检查是否已经添加
        check = content[brace_idx:brace_idx+200]
        if prop in check:
            continue
        content = content[:brace_idx+1] + insertion + content[brace_idx+1:]
        count += 1

    if count > 0:
        write_file(os.path.join(AOSP_ROOT, target), content)
        applied.append(f"Patch 07: PhoneInterfaceManager ({count}处)")
        print(f"  ✓ Patch 07: PhoneInterfaceManager ({count}处)")
    else:
        failed.append("Patch 07: 无匹配")
        print("  ✗ Patch 07: 无匹配")

def patch_08_wifiinfo():
    """Patch 08: WifiInfo MAC 地址拦截"""
    # AOSP 15 中 WifiInfo.java 可能被移至 modules/Connectivity 或未同步的仓库
    # 尝试多个路径
    possible_paths = [
        "frameworks/opt/net/wifi/service/java/com/android/server/wifi/WifiInfo.java",
        "frameworks/base/wifi/java/src/android/net/wifi/WifiInfo.java",
        "packages/modules/Connectivity/framework/src/android/net/wifi/WifiInfo.java",
    ]
    target = None
    for p in possible_paths:
        if os.path.exists(os.path.join(AOSP_ROOT, p)):
            target = p
            break
    if target is None:
        skipped.append("Patch 08: WifiInfo.java 在 AOSP 15 中不存在（MAC 拦截由 native 层 prop_spoof 覆盖）")
        print("  - Patch 08: WifiInfo.java 不存在（跳过，由 native 层覆盖）")
        return
    content = read_file(os.path.join(AOSP_ROOT, target))

    if 'SpoofOverride' in content:
        skipped.append("Patch 08: 已应用过")
        print("  - Patch 08 (已应用过)")
        return

    content, _ = add_import(content, "import android.spoof.SpoofOverride;")

    # 拦截 getMacAddress
    anchor = 'public String getMacAddress()'
    insertion = """    public String getMacAddress() {
        String overridden = SpoofOverride.getOverride("persist.spoof.wifi_mac");
        if (overridden != null) return overridden;"""

    if anchor in content and 'persist.spoof.wifi_mac' not in content:
        # 找到方法体开始
        idx = content.find(anchor)
        brace_idx = content.find('{', idx)
        content = content[:brace_idx+1] + '\n        String overridden = SpoofOverride.getOverride("persist.spoof.wifi_mac");\n        if (overridden != null) return overridden;\n' + content[brace_idx+1:]
        write_file(os.path.join(AOSP_ROOT, target), content)
        applied.append("Patch 08: WifiInfo.java")
        print("  ✓ Patch 08: WifiInfo")
    else:
        failed.append("Patch 08: 无法定位")
        print("  ✗ Patch 08: 无法定位")

def patch_09_buildinfo():
    """Patch 09: buildinfo.sh 编译期注入"""
    # 先查找实际路径
    possible_paths = [
        "build/make/tools/buildinfo.sh",
        "build/make/tools/buildinfo/buildinfo.sh",
    ]
    target = None
    for p in possible_paths:
        if os.path.exists(os.path.join(AOSP_ROOT, p)):
            target = p
            break

    if target is None:
        failed.append("Patch 09: buildinfo.sh 不存在")
        return

    content = read_file(os.path.join(AOSP_ROOT, target))
    if 'spoof_or_default' in content:
        skipped.append("Patch 09: 已应用过")
        print("  - Patch 09 (已应用过)")
        return

    # 在文件开头添加 spoof 逻辑
    spoof_header = """# === spoof: 改机属性注入 ===
SPOOF_CFG="/persist/spoof/spoof_config.json"
spoof_or_default() {
    local key="$1"
    local default="$2"
    if [ -f "$SPOOF_CFG" ]; then
        local val=$(grep -o "\\"${key}\\":\\"[^\\"*\\\"" "$SPOOF_CFG" 2>/dev/null | cut -d'"' -f4)
        if [ -n "$val" ]; then echo "$val"; return; fi
    fi
    echo "$default"
}
# === spoof 段结束 ===
"""
    content = spoof_header + "\n" + content
    write_file(os.path.join(AOSP_ROOT, target), content)
    applied.append("Patch 09: buildinfo.sh")
    print("  ✓ Patch 09: buildinfo.sh")

def patch_10_jni_bp():
    """Patch 10: services/core/jni/Android.bp 注册 libspoof_jni"""
    target = "frameworks/base/services/core/jni/Android.bp"
    content = read_file(os.path.join(AOSP_ROOT, target))
    if content is None:
        failed.append("Patch 10: Android.bp 不存在")
        return

    if 'libspoof_jni' in content:
        skipped.append("Patch 10: 已应用过")
        print("  - Patch 10 (已应用过)")
        return

    # 追加 cc_library_shared
    append = """
// === spoof: JNI 库 ===
cc_library_shared {
    name: "libspoof_jni",
    srcs: ["spoof_jni.cpp"],
    shared_libs: [
        "liblog",
        "libcutils",
    ],
    cflags: ["-Wall", "-Werror"],
}
"""
    content, status = append_to_file(content, append, 'libspoof_jni')
    if status == 'applied':
        write_file(os.path.join(AOSP_ROOT, target), content)
        applied.append("Patch 10: Android.bp")
        print("  ✓ Patch 10: Android.bp")
    else:
        failed.append(f"Patch 10: {status}")
        print(f"  ✗ Patch 10: {status}")

def patch_11_bluetooth():
    """Patch 11: BluetoothAdapter 蓝牙 MAC/名称拦截"""
    # AOSP 15 中 BluetoothAdapter.java 可能被移至其他模块
    possible_paths = [
        "frameworks/base/core/java/android/bluetooth/BluetoothAdapter.java",
        "packages/modules/Connectivity/framework/src/android/bluetooth/BluetoothAdapter.java",
    ]
    target = None
    for p in possible_paths:
        if os.path.exists(os.path.join(AOSP_ROOT, p)):
            target = p
            break
    if target is None:
        skipped.append("Patch 11: BluetoothAdapter.java 在 AOSP 15 中不存在（MAC 拦截由 native 层 prop_spoof 覆盖）")
        print("  - Patch 11: BluetoothAdapter.java 不存在（跳过，由 native 层覆盖）")
        return
    content = read_file(os.path.join(AOSP_ROOT, target))

    if 'SpoofOverride' in content:
        skipped.append("Patch 11: 已应用过")
        print("  - Patch 11 (已应用过)")
        return

    content, _ = add_import(content, "import android.spoof.SpoofOverride;")

    # getAddress
    anchor = 'public String getAddress()'
    if anchor in content and 'persist.spoof.bt_mac' not in content:
        idx = content.find(anchor)
        brace_idx = content.find('{', idx)
        content = content[:brace_idx+1] + '\n        String overridden = SpoofOverride.getOverride("persist.spoof.bt_mac");\n        if (overridden != null) return overridden;\n' + content[brace_idx+1:]

    # getName
    anchor = 'public String getName()'
    if anchor in content and 'persist.spoof.bt_name' not in content:
        idx = content.find(anchor)
        brace_idx = content.find('{', idx)
        content = content[:brace_idx+1] + '\n        String overridden = SpoofOverride.getOverride("persist.spoof.bt_name");\n        if (overridden != null) return overridden;\n' + content[brace_idx+1:]

    write_file(os.path.join(AOSP_ROOT, target), content)
    applied.append("Patch 11: BluetoothAdapter.java")
    print("  ✓ Patch 11: BluetoothAdapter")

def patch_12_location():
    """Patch 12: LocationManagerService 位置拦截"""
    target = "frameworks/base/services/core/java/com/android/server/location/LocationManagerService.java"
    content = read_file(os.path.join(AOSP_ROOT, target))
    if content is None:
        failed.append("Patch 12: LocationManagerService.java 不存在")
        return

    if 'SpoofOverride' in content:
        skipped.append("Patch 12: 已应用过")
        print("  - Patch 12 (已应用过)")
        return

    content, _ = add_import(content, "import android.spoof.SpoofOverride;")

    # 添加 buildSpoofedLocation 方法
    spoof_method = """
    // === spoof: 伪造位置 ===
    private android.location.Location buildSpoofedLocation(String provider) {
        String latStr = SpoofOverride.getOverride("persist.spoof.latitude");
        String lonStr = SpoofOverride.getOverride("persist.spoof.longitude");
        if (latStr == null || lonStr == null) return null;
        try {
            android.location.Location loc = new android.location.Location(provider);
            loc.setLatitude(Double.parseDouble(latStr));
            loc.setLongitude(Double.parseDouble(lonStr));
            loc.setAccuracy(1.0f);
            loc.setTime(System.currentTimeMillis());
            loc.setElapsedRealtimeNanos(android.os.SystemClock.elapsedRealtimeNanos());
            return loc;
        } catch (NumberFormatException e) {
            return null;
        }
    }
"""

    # 在类中添加方法
    anchor = 'public LocationManagerService(Context context'
    if anchor in content:
        content, _ = insert_before(content, anchor, spoof_method)

    write_file(os.path.join(AOSP_ROOT, target), content)
    applied.append("Patch 12: LocationManagerService.java")
    print("  ✓ Patch 12: LocationManagerService")

def patch_13_telephony():
    """Patch 13: TelephonyManager 网络参数拦截"""
    target = "frameworks/base/telephony/java/android/telephony/TelephonyManager.java"
    content = read_file(os.path.join(AOSP_ROOT, target))
    if content is None:
        failed.append("Patch 13: TelephonyManager.java 不存在")
        return

    if 'SpoofOverride' in content:
        skipped.append("Patch 13: 已应用过")
        print("  - Patch 13 (已应用过)")
        return

    content, _ = add_import(content, "import android.spoof.SpoofOverride;")

    # 拦截各方法
    string_methods = [
        ('getNetworkCountryIso', 'persist.spoof.network_country_iso'),
        ('getSimCountryIso', 'persist.spoof.sim_country_iso'),
        ('getNetworkOperator', 'persist.spoof.network_operator'),
        ('getNetworkOperatorName', 'persist.spoof.network_operator_name'),
        ('getSimOperator', 'persist.spoof.sim_operator'),
        ('getSimOperatorName', 'persist.spoof.sim_operator_name'),
    ]

    count = 0
    for method, prop in string_methods:
        pattern = f'public String get{method[3:]}('
        # 更灵活的匹配
        pattern = f'String {method}('
        idx = content.find(pattern)
        if idx == -1:
            continue
        brace_idx = content.find('{', idx)
        if brace_idx == -1:
            continue
        check = content[brace_idx:brace_idx+200]
        if prop in check:
            continue
        content = content[:brace_idx+1] + f'\n        String spoofed = SpoofOverride.getOverride("{prop}");\n        if (spoofed != null) return spoofed;\n' + content[brace_idx+1:]
        count += 1

    if count > 0:
        write_file(os.path.join(AOSP_ROOT, target), content)
        applied.append(f"Patch 13: TelephonyManager ({count}处)")
        print(f"  ✓ Patch 13: TelephonyManager ({count}处)")
    else:
        failed.append("Patch 13: 无匹配")
        print("  ✗ Patch 13: 无匹配")

def patch_14_hardware():
    """Patch 14: 硬件特征拦截"""
    # BatteryManager
    target = "frameworks/base/core/java/android/os/BatteryManager.java"
    content = read_file(os.path.join(AOSP_ROOT, target))
    if content and 'SpoofOverride' not in content:
        content, _ = add_import(content, "import android.spoof.SpoofOverride;")
        write_file(os.path.join(AOSP_ROOT, target), content)
        applied.append("Patch 14: BatteryManager")
        print("  ✓ Patch 14: BatteryManager")
    elif content:
        skipped.append("Patch 14: BatteryManager 已应用")
        print("  - Patch 14: BatteryManager (已应用过)")
    else:
        failed.append("Patch 14: BatteryManager 不存在")
        print("  ✗ Patch 14: BatteryManager")

def patch_15_antidetect():
    """Patch 15: AntiDetect 反检测拦截"""
    # 节 1: SettingsProvider - mock_location 拦截
    # AOSP 15 路径修正
    target = "frameworks/base/packages/SettingsProvider/src/com/android/providers/settings/SettingsProvider.java"
    content = read_file(os.path.join(AOSP_ROOT, target))
    if content is None:
        failed.append("Patch 15: SettingsProvider.java 不存在")
        print("  ✗ Patch 15: SettingsProvider")
        return

    if 'maybeSpoofSecure' in content:
        skipped.append("Patch 15: SettingsProvider 已应用")
        print("  - Patch 15: SettingsProvider (已应用过)")
    else:
        content, _ = add_import(content, "import android.spoof.SpoofOverride;")
        # 在类中添加 maybeSpoofSecure 方法（在第一个 private 方法前插入）
        insertion = '''
    // === 改机：反检测拦截 ===
    private String maybeSpoofSecure(String key, String realValue) {
        if ("mock_location".equals(key)) return "0";
        if ("development_settings_enabled".equals(key)) {
            String v = SpoofOverride.getOverride("persist.spoof.hide_dev");
            if ("1".equals(v)) return "0";
        }
        return realValue;
    }
'''
        # 尝试在 private 方法前插入
        idx = content.find('    private ')
        if idx > 0:
            content = content[:idx] + insertion + content[idx:]
            write_file(os.path.join(AOSP_ROOT, target), content)
            applied.append("Patch 15: SettingsProvider maybeSpoofSecure")
            print("  ✓ Patch 15: SettingsProvider")
        else:
            # 回退：追加到文件末尾的 class 闭合括号前
            idx = content.rfind('}')
            if idx > 0:
                content = content[:idx] + insertion + '\n' + content[idx:]
                write_file(os.path.join(AOSP_ROOT, target), content)
                applied.append("Patch 15: SettingsProvider maybeSpoofSecure")
                print("  ✓ Patch 15: SettingsProvider")
            else:
                failed.append("Patch 15: SettingsProvider 插入点未找到")
                print("  ✗ Patch 15: SettingsProvider")

    # 节 2: SystemProperties - 追加 emulator 键
    target = "frameworks/base/core/java/android/os/SystemProperties.java"
    content = read_file(os.path.join(AOSP_ROOT, target))
    if content is None:
        failed.append("Patch 15: SystemProperties.java 不存在")
        return

    if 'spoofEmulatorKey' in content:
        skipped.append("Patch 15: SystemProperties emulator 已应用")
        print("  - Patch 15: SystemProperties (已应用过)")
    else:
        # 在 isSpoofedKey 方法中追加 emulator 键
        old = '|| key.equals("ro.hardware")'
        new = '''|| key.equals("ro.hardware")
            || key.equals("ro.board.platform")
            || key.equals("ro.bootloader")
            || key.equals("ro.serialno")
            || key.equals("ro.sf.lcd_density")
            // 改机：隐藏模拟器标识
            || key.equals("ro.kernel.qemu")
            || key.equals("ro.kernel.qemu.gles")
            || key.equals("ro.dalvik.vm.native.bridge")
            || key.startsWith("persist.spoof.")'''
        if old in content:
            content = content.replace(old, new)
            # 添加 spoofEmulatorKey 方法
            emulator_method = '''
    // 改机：模拟器相关键强制返回安全值
    private static String spoofEmulatorKey(@NonNull String key, @Nullable String overridden) {
        if (overridden != null) return overridden;
        if (key.equals("ro.kernel.qemu")) return "";
        if (key.equals("ro.kernel.qemu.gles")) return "0";
        if (key.equals("ro.dalvik.vm.native.bridge")) return "0";
        return overridden;
    }
'''
            # 在 isSpoofedKey 方法后插入
            idx = content.find('private static boolean isSpoofedKey')
            if idx > 0:
                # 找到方法结束
                method_end = content.find('\n    }', idx)
                if method_end > 0:
                    content = content[:method_end+6] + emulator_method + content[method_end+6:]
            write_file(os.path.join(AOSP_ROOT, target), content)
            applied.append("Patch 15: SystemProperties emulator keys")
            print("  ✓ Patch 15: SystemProperties")
        else:
            # 补丁 05 可能未应用，尝试直接添加
            skipped.append("Patch 15: SystemProperties 需先应用 Patch 05")
            print("  - Patch 15: SystemProperties (需先应用 Patch 05)")

    # 节 3: ApplicationLoaders - getNativeBridge
    target = "frameworks/base/core/java/android/app/ApplicationLoaders.java"
    content = read_file(os.path.join(AOSP_ROOT, target))
    if content and 'getNativeBridge' in content:
        if 'spoof' not in content.lower():
            old = 'return SystemProperties.get("ro.dalvik.vm.native.bridge", "0");'
            new = 'return "0"; // 改机：隐藏 native bridge'
            if old in content:
                content = content.replace(old, new)
                write_file(os.path.join(AOSP_ROOT, target), content)
                applied.append("Patch 15: ApplicationLoaders getNativeBridge")
                print("  ✓ Patch 15: ApplicationLoaders")
            else:
                skipped.append("Patch 15: ApplicationLoaders 未找到目标行")
                print("  - Patch 15: ApplicationLoaders (未找到目标行)")
        else:
            skipped.append("Patch 15: ApplicationLoaders 已应用")
            print("  - Patch 15: ApplicationLoaders (已应用过)")
    elif content:
        skipped.append("Patch 15: ApplicationLoaders 无 getNativeBridge 方法")
        print("  - Patch 15: ApplicationLoaders (无 getNativeBridge)")
    else:
        failed.append("Patch 15: ApplicationLoaders.java 不存在")
        print("  ✗ Patch 15: ApplicationLoaders")


def patch_17_sensor_manager():
    """Patch 17: SystemSensorManager 传感器数据 Hook"""
    target = "frameworks/base/core/java/android/hardware/SystemSensorManager.java"
    content = read_file(os.path.join(AOSP_ROOT, target))
    if content is None:
        failed.append("Patch 17: SystemSensorManager.java 不存在")
        print("  ✗ Patch 17: SystemSensorManager")
        return

    if 'maybeSpoofSensor' in content:
        skipped.append("Patch 17: SystemSensorManager 已应用")
        print("  - Patch 17: SystemSensorManager (已应用过)")
        return

    # 添加 import
    content, _ = add_import(content, "import android.os.ServiceManager;")
    content, _ = add_import(content, "import android.os.SystemProperties;")
    content, _ = add_import(content, "import android.spoof.ISpoofManager;")
    content, _ = add_import(content, "import android.spoof.SensorFrame;")

    # 在 dispatchSensorEvent 方法中添加拦截
    old = 'System.arraycopy(values, 0, t.values, 0, t.values.length);'
    new = '''// 改机：传感器数据 Hook
        if (SystemProperties.getInt("persist.spoof.sensor_enabled", 0) == 1) {
            SensorFrame frame = maybeSpoofSensor(t.sensor.getType());
            if (frame != null) {
                System.arraycopy(frame.values, 0, t.values, 0, t.values.length);
                t.timestamp = frame.timestampNs;
                t.accuracy = frame.accuracy;
                return;
            }
        }
        System.arraycopy(values, 0, t.values, 0, t.values.length);'''

    if old in content:
        content = content.replace(old, new, 1)  # 只替换第一处
        # 添加 maybeSpoofSensor 方法
        method = '''
    /** 改机：通过 binder 向 SpoofManagerService 请求一帧伪造数据 */
    private static SensorFrame maybeSpoofSensor(int sensorType) {
        try {
            IBinder b = ServiceManager.getService("spoof");
            if (b == null) return null;
            ISpoofManager svc = ISpoofManager.Stub.asInterface(b);
            return svc.generateSensorFrame(sensorType);
        } catch (Exception e) {
            return null;
        }
    }
'''
        # 在类末尾插入
        idx = content.rfind('}')
        if idx > 0:
            content = content[:idx] + method + '\n' + content[idx:]
        write_file(os.path.join(AOSP_ROOT, target), content)
        applied.append("Patch 17: SystemSensorManager sensor hook")
        print("  ✓ Patch 17: SystemSensorManager")
    else:
        failed.append("Patch 17: SystemSensorManager dispatchSensorEvent 锚点未找到")
        print("  ✗ Patch 17: SystemSensorManager (锚点未找到)")


def patch_25_play_integrity():
    """Patch 25: Play Integrity API 拦截 - ContextImpl"""
    target = "frameworks/base/core/java/android/app/ContextImpl.java"
    content = read_file(os.path.join(AOSP_ROOT, target))
    if content is None:
        failed.append("Patch 25: ContextImpl.java 不存在")
        print("  ✗ Patch 25: ContextImpl")
        return

    if 'PlayIntegritySpoofHook' in content:
        skipped.append("Patch 25: ContextImpl 已应用")
        print("  - Patch 25: ContextImpl (已应用过)")
        return

    # 添加 import
    content, _ = add_import(content, "import com.android.server.spoof.PlayIntegritySpoofHook;")

    # 在 bindServiceCommon 方法入口添加拦截
    insertion = '''
        // 改机：Play Integrity 服务拦截
        if (PlayIntegritySpoofHook.isPlayIntegrityService(service)) {
            android.os.IBinder fake = PlayIntegritySpoofHook.interceptBindService(service);
            if (fake != null) {
                return true;
            }
        }
'''
    # 尝试在 bindServiceCommon 方法体开头插入
    anchor = 'private boolean bindServiceCommon('
    idx = content.find(anchor)
    if idx > 0:
        # 找到方法体的第一个 {
        brace_idx = content.find('{', idx)
        if brace_idx > 0:
            content = content[:brace_idx+1] + insertion + content[brace_idx+1:]
            write_file(os.path.join(AOSP_ROOT, target), content)
            applied.append("Patch 25: ContextImpl PlayIntegrity")
            print("  ✓ Patch 25: ContextImpl")
        else:
            failed.append("Patch 25: ContextImpl 方法体未找到")
            print("  ✗ Patch 25: ContextImpl (方法体未找到)")
    else:
        failed.append("Patch 25: ContextImpl bindServiceCommon 未找到")
        print("  ✗ Patch 25: ContextImpl (bindServiceCommon 未找到)")


def patch_19_flag_secure():
    """Patch 19: SurfaceFlinger 禁用 FLAG_SECURE"""
    # AOSP 15: Layer.cpp 包含 bool Layer::isSecure() const
    possible = [
        "frameworks/native/services/surfaceflinger/Layer.cpp",
        "frameworks/native/services/surfaceflinger/BufferStateLayer.cpp",
    ]
    for p in possible:
        content = read_file(os.path.join(AOSP_ROOT, p))
        if content is None:
            continue
        if 'spoof: 禁用 FLAG_SECURE' in content:
            skipped.append(f"Patch 19: {p} 已应用")
            print(f"  - Patch 19: {os.path.basename(p)} (已应用过)")
            return

        # AOSP 15 格式：bool Layer::isSecure() const {
        # 旧格式：bool isSecure() const
        secure_patterns = [
            ('bool Layer::isSecure() const {',
             'bool Layer::isSecure() const { return false; } // spoof: 禁用 FLAG_SECURE\nbool Layer::isSecure_disabled() const {'),
            ('bool isSecure() const {',
             'bool isSecure() const { return false; } // spoof: 禁用 FLAG_SECURE\n    bool isSecure_disabled() const {'),
            ('void setSecure(bool secure)',
             'void setSecure(bool secure) { mSecure = false; } // spoof: 禁用 FLAG_SECURE\n    void setSecure_disabled(bool secure)'),
        ]
        for old_pat, new_pat in secure_patterns:
            if old_pat in content:
                content = content.replace(old_pat, new_pat)
                write_file(os.path.join(AOSP_ROOT, p), content)
                applied.append(f"Patch 19: {p}")
                print(f"  ✓ Patch 19: {os.path.basename(p)}")
                return

        # 如果有 isSecure 但格式不同，尝试正则替换
        if 'isSecure' in content and 'spoof' not in content.lower():
            import re as _re
            # 匹配 bool XXX::isSecure() const { 开头
            m = _re.search(r'bool\s+\w*::isSecure\(\)\s*const\s*\{', content)
            if m:
                old_match = m.group(0)
                new_match = old_match + ' return false; } // spoof: 禁用 FLAG_SECURE\n' + old_match.replace('{', '_disabled() const {')
                content = content.replace(old_match, new_match, 1)
                write_file(os.path.join(AOSP_ROOT, p), content)
                applied.append(f"Patch 19: {p}")
                print(f"  ✓ Patch 19: {os.path.basename(p)}")
                return

    failed.append("Patch 19: 找不到 SurfaceFlinger secure 相关代码")
    print("  ✗ Patch 19: 找不到 secure 相关代码")

def patch_20_native_prop():
    """Patch 20: Native 属性 Hook (bionic)"""
    # AOSP 15 路径确认：bionic/libc/system_properties/（下划线）
    target = "bionic/libc/system_properties/system_properties.cpp"
    content = read_file(os.path.join(AOSP_ROOT, target))
    if content is None:
        failed.append("Patch 20: system_properties.cpp 不存在")
        return

    if 'prop_spoof_filter' in content:
        skipped.append("Patch 20: 已应用过")
        print("  - Patch 20 (已应用过)")
    else:
        # AOSP 15 的 Get 函数：return Read(pi, nullptr, value);
        # 拦截点：在 Read 调用前插入 prop_spoof_filter
        anchor = 'return Read(pi, nullptr, value);'
        if anchor in content:
            insertion = '// spoof: native 属性过滤\n  const char* spoofed = prop_spoof_filter(name, value);\n  if (spoofed != nullptr) { strlcpy(value, spoofed, PROP_VALUE_MAX); return strlen(value); }\n  '
            content = content.replace(anchor, insertion + anchor, 1)

            # 添加 extern 声明（在 #include 区域后）
            extern_decl = '\n// spoof: native 属性过滤函数声明\nextern "C" const char* prop_spoof_filter(const char* key, const char* real_value);\n'
            # 找到最后一个 #include
            idx = content.rfind('#include ')
            if idx != -1:
                end = content.find('\n', idx)
                content = content[:end+1] + extern_decl + content[end+1:]

            write_file(os.path.join(AOSP_ROOT, target), content)
            applied.append("Patch 20: system_properties.cpp")
            print("  ✓ Patch 20: system_properties.cpp")
        else:
            # 尝试其他锚点
            anchor2 = 'return Read(pi, nullptr, value);'
            if anchor2 not in content:
                # 查找 Get 函数中的 return 语句
                import re as _re
                m = _re.search(r'int SystemProperties::Get\(const char\* name, char\* value\)\s*\{[^}]*return\s+([^;]+);', content, _re.DOTALL)
                if m:
                    old_return = m.group(0).split('return')[-1].strip().rstrip(';')
                    anchor = f'return{m.group(0).split("return")[-1]}'
                    insertion = f'// spoof: native 属性过滤\n  const char* spoofed = prop_spoof_filter(name, value);\n  if (spoofed != nullptr) {{ strlcpy(value, spoofed, PROP_VALUE_MAX); return strlen(value); }}\n  return'
                    content = content.replace('return Read(pi, nullptr, value);', insertion + ' Read(pi, nullptr, value);', 1)
                    # 添加 extern 声明
                    extern_decl = '\n// spoof: native 属性过滤函数声明\nextern "C" const char* prop_spoof_filter(const char* key, const char* real_value);\n'
                    idx = content.rfind('#include ')
                    if idx != -1:
                        end = content.find('\n', idx)
                        content = content[:end+1] + extern_decl + content[end+1:]
                    write_file(os.path.join(AOSP_ROOT, target), content)
                    applied.append("Patch 20: system_properties.cpp")
                    print("  ✓ Patch 20: system_properties.cpp")
                else:
                    failed.append("Patch 20: 找不到锚点")
                    print("  ✗ Patch 20: 找不到锚点")

    # 修改 Android.bp 添加 prop_spoof.cpp
    bp_target = "bionic/libc/system_properties/Android.bp"
    bp_content = read_file(os.path.join(AOSP_ROOT, bp_target))
    if bp_content and 'prop_spoof.cpp' not in bp_content:
        bp_content = bp_content.replace(
            '"system_properties.cpp"',
            '"system_properties.cpp",\n        "prop_spoof.cpp",',
        )
        write_file(os.path.join(AOSP_ROOT, bp_target), bp_content)

def patch_27_gaid():
    """Patch 27: GAID 伪造 - ContextImpl 修改"""
    target = "frameworks/base/core/java/android/app/ContextImpl.java"
    content = read_file(os.path.join(AOSP_ROOT, target))
    if content is None:
        failed.append("Patch 27: ContextImpl.java 不存在")
        return

    if 'GaidSpoofHook' in content:
        skipped.append("Patch 27: 已应用过")
        print("  - Patch 27 (已应用过)")
        return

    # 在 bindServiceCommon 方法入口添加 GAID 拦截
    anchor = 'private boolean bindServiceCommon('
    if anchor in content:
        brace_idx = content.find('{', content.find(anchor))
        insertion = '\n        if (android.spoof.GaidSpoofHook.maybeIntercept(service, conn, handler)) return true;\n'
        content = content[:brace_idx+1] + insertion + content[brace_idx+1:]
        write_file(os.path.join(AOSP_ROOT, target), content)
        applied.append("Patch 27: ContextImpl.java (GAID)")
        print("  ✓ Patch 27: ContextImpl (GAID)")
    else:
        failed.append("Patch 27: 找不到 bindServiceCommon")
        print("  ✗ Patch 27: 找不到 bindServiceCommon")

# ============================================================================
# 主函数
# ============================================================================

def main():
    global AOSP_ROOT

    if len(sys.argv) < 2:
        print("用法: python3 apply_patches.py <AOSP源码根路径>")
        sys.exit(1)

    AOSP_ROOT = os.path.abspath(sys.argv[1])

    if not os.path.exists(os.path.join(AOSP_ROOT, "build/envsetup.sh")):
        print(f"错误: {AOSP_ROOT} 不是有效的 AOSP 源码根")
        sys.exit(1)

    print("=" * 50)
    print(" AOSP 改机系统 Patches 自动应用")
    print(f" AOSP 根: {AOSP_ROOT}")
    print("=" * 50)
    print()

    # 按依赖顺序应用 patches
    patches = [
        ("02", patch_02_context),
        ("03", patch_03_android_bp),
        ("04", patch_04_build),
        ("05", patch_05_systemproperties),
        ("06", patch_06_settingsprovider),
        ("07", patch_07_phoneinterface),
        ("08", patch_08_wifiinfo),
        ("09", patch_09_buildinfo),
        ("10", patch_10_jni_bp),
        ("01", patch_01_systemserver),
        ("11", patch_11_bluetooth),
        ("12", patch_12_location),
        ("13", patch_13_telephony),
        ("14", patch_14_hardware),
        ("15", patch_15_antidetect),
        ("17", patch_17_sensor_manager),
        ("19", patch_19_flag_secure),
        ("20", patch_20_native_prop),
        ("25", patch_25_play_integrity),
        ("27", patch_27_gaid),
    ]

    for num, func in patches:
        func()

    # 汇总
    print()
    print("=" * 50)
    print(f" 应用: {len(applied)}")
    print(f" 跳过: {len(skipped)}")
    print(f" 失败: {len(failed)}")
    print("=" * 50)

    if applied:
        print("\n已应用:")
        for a in applied:
            print(f"  ✓ {a}")

    if skipped:
        print("\n已跳过:")
        for s in skipped:
            print(f"  - {s}")

    if failed:
        print("\n失败（需手动处理）:")
        for f in failed:
            print(f"  ✗ {f}")

    print(f"\n总计: {len(applied)} 应用 / {len(skipped)} 跳过 / {len(failed)} 失败")

if __name__ == '__main__':
    main()
