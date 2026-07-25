// Copyright (C) 2026 The Android Open Source Project
//
// 可改机参数 key 列表。与服务端 SpoofManagerService.SPOOFED_KEYS 完全一致。
// App 端硬编码此列表，避免改动已批准的 AIDL 接口。
//
// 目标 AOSP 路径: packages/apps/SpoofManager/src/com/android/spoofmanager/SpoofKeys.java

package com.android.spoofmanager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** 30 项可改机参数定义，含中文显示名与分组。 */
final class SpoofKeys {

    static final int GROUP_BUILD = 0;
    static final int GROUP_BUILDINFO = 1;
    static final int GROUP_HARDWARE = 2;
    static final int GROUP_SERIAL = 3;
    static final int GROUP_SCREEN = 4;
    static final int GROUP_IDENTIFIER = 5;

    /** 单项参数定义。 */
    static final class KeyDef {
        final String key;
        final String label;
        final int group;

        KeyDef(String key, String label, int group) {
            this.key = key;
            this.label = label;
            this.group = group;
        }
    }

    static final List<KeyDef> LIST = Collections.unmodifiableList(Arrays.asList(
            // Build 属性
            new KeyDef("ro.product.model", "型号 (Model)", GROUP_BUILD),
            new KeyDef("ro.product.brand", "品牌 (Brand)", GROUP_BUILD),
            new KeyDef("ro.product.manufacturer", "厂商 (Manufacturer)", GROUP_BUILD),
            new KeyDef("ro.product.device", "设备代号 (Device)", GROUP_BUILD),
            new KeyDef("ro.product.name", "产品名 (Name)", GROUP_BUILD),
            // 构建信息
            new KeyDef("ro.build.fingerprint", "指纹 (Fingerprint)", GROUP_BUILDINFO),
            new KeyDef("ro.build.display.id", "显示 ID (Display)", GROUP_BUILDINFO),
            new KeyDef("ro.build.description", "描述 (Description)", GROUP_BUILDINFO),
            new KeyDef("ro.build.id", "构建 ID (Build ID)", GROUP_BUILDINFO),
            new KeyDef("ro.build.tags", "标签 (Tags)", GROUP_BUILDINFO),
            new KeyDef("ro.build.type", "类型 (Type)", GROUP_BUILDINFO),
            new KeyDef("ro.build.product", "产品 (Product)", GROUP_BUILDINFO),
            // 硬件
            new KeyDef("ro.boot.hardware", "硬件 (Boot Hardware)", GROUP_HARDWARE),
            new KeyDef("ro.hardware", "硬件 (Hardware)", GROUP_HARDWARE),
            new KeyDef("ro.board.platform", "平台 (Board Platform)", GROUP_HARDWARE),
            new KeyDef("ro.bootloader", "Bootloader", GROUP_HARDWARE),
            new KeyDef("ro.build.bootloader", "构建 Bootloader", GROUP_HARDWARE),
            new KeyDef("ro.product.cpu.abi", "CPU ABI", GROUP_HARDWARE),
            new KeyDef("ro.product.cpu.abilist", "CPU ABI 列表", GROUP_HARDWARE),
            // 序列号
            new KeyDef("ro.serialno", "序列号 (Serial)", GROUP_SERIAL),
            new KeyDef("ro.boot.serialno", "启动序列号 (Boot Serial)", GROUP_SERIAL),
            // 屏幕
            new KeyDef("ro.sf.lcd_density", "屏幕密度 (LCD Density)", GROUP_SCREEN),
            // 动态标识（非 system property，由各 framework 拦截点读取 persist.spoof.* 镜像）
            new KeyDef("persist.spoof.android_id", "ANDROID_ID", GROUP_IDENTIFIER),
            new KeyDef("persist.spoof.imei", "IMEI", GROUP_IDENTIFIER),
            new KeyDef("persist.spoof.imei2", "IMEI2", GROUP_IDENTIFIER),
            new KeyDef("persist.spoof.meid", "MEID", GROUP_IDENTIFIER),
            new KeyDef("persist.spoof.imsi", "IMSI (SubscriberId)", GROUP_IDENTIFIER),
            new KeyDef("persist.spoof.iccid", "ICCID", GROUP_IDENTIFIER),
            new KeyDef("persist.spoof.line1", "本机号码 (Line1)", GROUP_IDENTIFIER),
            new KeyDef("persist.spoof.wifi_mac", "WiFi MAC", GROUP_IDENTIFIER)
    ));

    /** 按分组返回 key 列表，用于渲染时插入分组标题。 */
    static List<KeyDef> listInGroupOrder() {
        List<KeyDef> sorted = new ArrayList<>(LIST);
        sorted.sort((a, b) -> Integer.compare(a.group, b.group));
        return sorted;
    }

    static String groupLabel(int group) {
        switch (group) {
            case GROUP_BUILD: return "Build 属性";
            case GROUP_BUILDINFO: return "构建信息";
            case GROUP_HARDWARE: return "硬件";
            case GROUP_SERIAL: return "序列号";
            case GROUP_SCREEN: return "屏幕";
            case GROUP_IDENTIFIER: return "动态标识";
            default: return "";
        }
    }
}
