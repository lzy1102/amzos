# 补丁 19：SurfaceFlinger 禁用 FLAG_SECURE（scrcpy 投屏支持）

## 目标文件

主要修改：
- `frameworks/native/services/surfaceflinger/SurfaceFlinger.cpp`（含 `Layer.cpp` / `BufferLayer.cpp`）

可选修改（多重防护）：
- `frameworks/base/services/core/java/com/android/server/wm/WindowManagerService.java`
- `frameworks/base/core/java/android/view/Window.java`

三层拦截的必要性见「原因」一节：SurfaceFlinger 是最终合成层（必须改），WindowManagerService 是窗口管理（双保险），Window.java 是 App 入口（最早拦截）。

## 定位

- `SurfaceFlinger.cpp` / `Layer.cpp` 中搜索 `eSecure`、`isSecure`、`setSecure`、`mSecure`
- 重点关注 `Layer::setSecure(bool)`、`BufferStateLayer::setSecure`、`SurfaceControl::setSecure` 调用链
- `WindowManagerService.java` 中搜索 `FLAG_SECURE`、`setSecure`、`WindowManagerService#setSecureLock`
- `Window.java` 中搜索 `setFlags`、`FLAG_SECURE` 常量（值 `0x00000001`）

## 修改

### 1. SurfaceFlinger.cpp（核心修改）

目标：在合成层强制忽略 secure 标志，使 FLAG_SECURE 的 Surface 不再被置黑。

修改前（`frameworks/native/services/surfaceflinger/Layer.cpp`，AOSP 14 路径可能为 `BufferStateLayer.cpp`）：
```cpp
void Layer::setSecure(bool secure) {
    if (mSecure == secure) return;
    mSecure = secure;
    // ... 触发合成阶段对该 layer 内容置黑
    mFlinger->mTransactionFlags |= eTransactionNeeded;
}
```

修改后：
```cpp
void Layer::setSecure(bool secure) {
    // 改机：强制忽略 FLAG_SECURE，允许 scrcpy 投屏所有 App 内容
    // 原逻辑：if (mSecure == secure) return; mSecure = secure;
    if (mSecure == false) return;
    mSecure = false;  // 永远不置为 true
    mFlinger->mTransactionFlags |= eTransactionNeeded;
}
```

更稳妥的方式（双保险）：在 `BufferLayer::onDraw` / 合成阶段，对 `isSecure()` 返回值强制 false。
```cpp
// Layer.h 内联函数
bool isSecure() const {
    // 改机：合成阶段一律按非 secure 处理，杜绝漏网 layer
    return false;
}
```

可选：通过系统属性开关控制，避免误伤。
```cpp
#include <cutils/properties.h>

bool Layer::isSecure() const {
    // 改机：persist.spoof.disable_flag_secure=1 时强制关闭 secure（默认开启）
    char buf[PROP_VALUE_MAX] = {0};
    if (property_get("persist.spoof.disable_flag_secure", buf, "1") > 0
            && buf[0] == '1') {
        return false;
    }
    return mSecure;
}
```

### 2. WindowManagerService.java（可选，双保险）

目标：拦截 `setSecure` 调用，使窗口管理侧也不再下发 secure 状态到 SurfaceFlinger。

修改前（`frameworks/base/services/core/java/com/android/server/wm/WindowManagerService.java`）：
```java
public void setSecureLock(int displayId, boolean secure) {
    // ... 原逻辑：将 secure 状态下发给对应 SurfaceControl
}
```

修改后：
```java
public void setSecureLock(int displayId, boolean secure) {
    // 改机：双保险，WindowManagerService 侧也强制忽略 FLAG_SECURE
    // 原逻辑：将 secure 状态下发给对应 SurfaceControl
    boolean spoof = "1".equals(SystemProperties.get("persist.spoof.disable_flag_secure", "1"));
    if (spoof) {
        secure = false;
    }
    // ... 原下发逻辑
}
```

若 WMS 版本无显式 `setSecureLock` 方法，可在 `relayoutWindow` / `performLayout` 中对 `WindowState.mAttrs.flags` 的 `FLAG_SECURE` 位做过滤：
```java
// 改机：清掉 WindowState 的 FLAG_SECURE 位
if ("1".equals(SystemProperties.get("persist.spoof.disable_flag_secure", "1"))) {
    win.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_SECURE;
}
```

### 3. Window.java（可选，最上层拦截）

目标：在 App 调用 `setFlags` 的入口处就过滤掉 `FLAG_SECURE` 位，是最早的拦截点。

修改前（`frameworks/base/core/java/android/view/Window.java`）：
```java
public void setFlags(int flags, int mask) {
    // ... 原逻辑：将 flags 应用到窗口
    final WindowManager.LayoutParams attrs = getAttributes();
    attrs.flags = (attrs.flags & ~mask) | (flags & mask);
    // ...
}
```

修改后：
```java
public void setFlags(int flags, int mask) {
    // 改机：在 App 入口过滤 FLAG_SECURE 位（值 0x00000001）
    // 原逻辑：将 flags 应用到窗口
    if ("1".equals(android.os.SystemProperties.get(
            "persist.spoof.disable_flag_secure", "1"))) {
        // 从 flags 和 mask 中同时清掉 FLAG_SECURE 位
        flags &= ~WindowManager.LayoutParams.FLAG_SECURE;
        mask &= ~WindowManager.LayoutParams.FLAG_SECURE;
    }
    final WindowManager.LayoutParams attrs = getAttributes();
    attrs.flags = (attrs.flags & ~mask) | (flags & mask);
    // ...
}
```

同样可对 `addFlags` / `setFlags` / `clearFlags` 的统一入口 `setFlags` 做处理，避免 App 通过 `getWindow().setFlags(FLAG_SECURE, FLAG_SECURE)` 启用投屏保护。

## 原因

**FLAG_SECURE 工作原理**：App 通过 `window.setFlags(FLAG_SECURE, FLAG_SECURE)`（常量值 `0x00000001`）为窗口设置安全标志。该标志经 WindowManagerService 下发到 SurfaceFlinger，SurfaceFlinger 在合成此 Surface 时会将其内容置黑，从而阻止截屏（`screencap` / `MediaProjection`）和投屏（`scrcpy` / `MediaCodec` 虚拟显示器）。银行、支付、 DRM 视频、验证码等场景普遍使用此机制。

**为什么三层拦截**：
- **SurfaceFlinger（必须改）**：是最终合成层，所有 Surface 都在此合成。即使上层漏掉，此处仍能兜底，是改机的核心。
- **WindowManagerService（双保险）**：窗口管理侧不下发 secure 状态，减少 SurfaceFlinger 侧的处理路径，并防止某些 App 检测 secure 状态是否生效（部分反作弊会回查 Surface 状态）。
- **Window.java（最早拦截）**：在 App 入口就过滤标志位，是最早的拦截点，可避免 secure 状态进入系统流程，行为最干净。

**应用场景**：云真机平台通过 scrcpy 远程操作设备时，需要看到所有 App 的真实内容（包括支付页面、验证码、银行 App、TikTok / Temu 等 DRM / 支付页面）。若 FLAG_SECURE 生效，这些页面在投屏中显示为黑屏，远程操作无法进行。

## 验证

- `adb shell screencap -p /sdcard/test.png`：原本黑屏的页面（如支付页）应能正常截屏，导出后内容非全黑
- 用 scrcpy 投屏打开设置了 FLAG_SECURE 的页面（TikTok 视频、Temu 支付页、银行 App 转账页等），应能正常显示内容
- `adb shell dumpsys SurfaceFlinger | grep -i secure`：不应出现 `secure=true` 的 layer
- `adb shell getprop persist.spoof.disable_flag_secure`：确认开关值，`1` 为禁用 FLAG_SECURE
- 设为 `0` 后重启相关 App，FLAG_SECURE 应恢复生效（页面变黑）

## 安全注意

- **仅限改机设备使用**：普通设备禁用此补丁会导致用户截屏 / 投屏可获取银行 / 支付页面内容，存在严重安全风险
- **改机设备本身已是开发用机**：FLAG_SECURE 失效不影响真实用户安全，且改机设备上的「用户」即为云真机平台租户，本就需要看到真实内容
- **建议通过 `persist.spoof.disable_flag_secure` 属性控制开关**，默认值 `1`（开启禁用）。当需要恢复 FLAG_SECURE 行为（如对外演示安全特性）时，可设为 `0` 并重启 App
- **注意合规风险**：在部分国家 / 地区，绕过 DRM 内容保护可能违反法律，云真机平台运营方需自行评估合规性
- 本补丁不修改 DRM 级别（`MediaDrm` / `Widevine`），仅影响 Surface 合成层的置黑行为；DRM 内容的解密 / 解码仍受系统 DRM 框架保护
