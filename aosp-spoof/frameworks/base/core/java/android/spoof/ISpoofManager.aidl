// Copyright (C) 2026 The Android Open Source Project
//
// 改机服务 AIDL 接口。运行在 system_server，由 SpoofManagerService 实现，
// 系统 App 与 cmd spoof 工具通过该接口操作改机配置。
//
// 目标 AOSP 路径: frameworks/base/core/java/android/spoof/ISpoofManager.aidl

package android.spoof;

import android.os.Bundle;
import android.spoof.SpoofConfig;
import android.spoof.SensorFrame;

/** @hide */
interface ISpoofManager {
    // 获取当前生效的改机配置（含真实值与覆盖值对照）
    SpoofConfig getConfig();

    // 设置完整配置（key->value 映射存于 Bundle），未持久化，需调 apply 持久化
    void setConfig(in Bundle overrides);

    // 设置单项覆盖
    void setOverride(String key, String value);

    // 清除单项覆盖
    void clearOverride(String key);

    // 应用当前配置到 framework 覆盖层并持久化到 /persist/spoof/spoof_config.json
    // persist=true 时写入磁盘，returnNeedReboot=true 表示需重启才完全生效
    boolean apply(boolean persist);

    // 从内置指纹库随机生成一套自洽参数并加载到内存（未持久化）
    // profile 为空则随机选机型；返回选中的 profile 名
    String randomGenerate(String profile);

    // 清空所有覆盖，恢复真实设备参数
    void reset();

    // 备份改机配置 + 指定 App 的 /data/data 数据
    // path: 输出 .spoofpkg 路径；pkgs: 要备份的包名列表
    // 返回备份文件大小（字节），<0 表示失败
    long backup(String path, in List<String> pkgs);

    // 从 .spoofpkg 还原改机配置与 App 数据
    boolean restore(String path);

    // 列出内置可用机型 profile 名
    List<String> listProfiles();

    // 获取某 key 的真实值（未改机前）
    String getRealValue(String key);

    // ============ 身份槽位（同设备多身份秒切）============
    // 保存当前身份（改机配置 + 指定 App 数据）为一个槽位
    boolean saveSlot(String slotName, in List<String> pkgs);
    // 切换到指定槽位：应用 identity + 还原 App 数据 + force-stop（免重启）
    boolean switchSlot(String slotName);
    // 列出所有已保存的槽位名
    List<String> listSlots();
    // 删除指定槽位
    boolean deleteSlot(String slotName);

    // ============ 传感器数据模拟 ============
    // 生成一帧伪造传感器数据
    SensorFrame generateSensorFrame(int sensorType);
    // 开启/关闭传感器模拟
    void setSensorEnabled(boolean enabled);
    // 设置活动模式: 0=STILL,1=HANDHELD,2=WALKING,3=TILTING,4=POCKET
    void setSensorActivityMode(int mode);
    // 注入触摸冲击脉冲
    void injectSensorTouchImpulse();
}
