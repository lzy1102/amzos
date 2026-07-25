// Copyright (C) 2026 The Android Open Source Project
//
// Zygisk 模块入口。在目标 App 进程 fork 后 specialize 之前注入，
// 决定是否对该 App 启用 KeyStore dump 流程。
//
// 目标 AOSP 路径: packages/modules/ZygiskSpoof/module.cpp
//
// 依赖 Magisk Zygisk 框架（zygisk.hpp 来自 Magisk 源码 vendor/zygisk/）。
// 编译前需将 zygisk.hpp 拷贝到本目录或 Android.bp 的 include_dirs 中。
//
// 设计要点：
// - preAppSpecialize 读取 /data/adb/modules/spoof_zygisk/target_pkgs.list
//   决定当前 App 是否需要 dump
// - 命中目标后调 KeyStoreDumper_Run（在 App specialize 之后异步执行，
//   避免 specialize 前的 hook 链被 App 检测到时间差）
// - dump 完成通过 SystemProperties.set("persist.spoof.ks_dump_done") 通知
//   SpoofManagerService 进行后续槽位切换流程

#define LOG_TAG "ZygiskSpoof"

#include <jni.h>
#include <cutils/log.h>
#include <cutils/properties.h>

#include <cstring>
#include <fstream>
#include <string>
#include <unordered_set>

// Zygisk API 头（从 Magisk 源码拷贝）
#include "zygisk.hpp"

// 由 KeyStoreDumper.cpp 提供
extern "C" void KeyStoreDumper_Run(const char* process_name, uid_t uid);

namespace {

constexpr const char* kTargetListPath = "/data/adb/modules/spoof_zygisk/target_pkgs.list";
constexpr const char* kEnableProp = "persist.spoof.ks_dump_enabled";

class SpoofModule : public zygisk::ModuleBase {
public:
    void onLoad(zygisk::Api* api, JNIEnv* env) override {
        api_ = api;
        env_ = env;
        // 模块总开关：persist.spoof.ks_dump_enabled = 1 才激活
        char buf[PROPERTY_VALUE_MAX] = {0};
        if (property_get(kEnableProp, buf, "0") <= 0 || buf[0] != '1') {
            api_->setOption(zygisk::Option::DLCLOSE_MODULE_LIBRARY);
            enabled_ = false;
            return;
        }
        enabled_ = true;
        target_pkgs_ = loadTargetPkgs();
    }

    void preAppSpecialize(zygisk::AppSpecializeArgs* args) override {
        if (!enabled_) {
            api_->setOption(zygisk::Option::DLCLOSE_MODULE_LIBRARY);
            return;
        }
        // 从 /proc/self/cmdline 读取当前 App 包名
        std::string pkg = readProcessName();
        if (pkg.empty() || target_pkgs_.find(pkg) == target_pkgs_.end()) {
            // 非目标 App，卸载自身以减少痕迹
            api_->setOption(zygisk::Option::DLCLOSE_MODULE_LIBRARY);
            return;
        }
        ALOGI("preAppSpecialize hit target: %s uid=%d", pkg.c_str(), args->uid);
        // 记录包名与 uid，postAppSpecialize 时异步触发 dump
        pending_pkg_ = pkg;
        pending_uid_ = args->uid;
    }

    void postAppSpecialize(const zygisk::AppSpecializeArgs* /*args*/) override {
        if (pending_pkg_.empty()) return;
        // specialize 已完成，App 已进入正常执行上下文，此时调 KeyStore 才合法
        ALOGI("postAppSpecialize start dump for %s", pending_pkg_.c_str());
        KeyStoreDumper_Run(pending_pkg_.c_str(), pending_uid_);
        pending_pkg_.clear();
    }

private:
    zygisk::Api* api_ = nullptr;
    JNIEnv* env_ = nullptr;
    bool enabled_ = false;
    std::string pending_pkg_;
    uid_t pending_uid_ = 0;
    std::unordered_set<std::string> target_pkgs_;

    static std::unordered_set<std::string> loadTargetPkgs() {
        std::unordered_set<std::string> set;
        std::ifstream f(kTargetListPath);
        if (!f.is_open()) return set;
        std::string line;
        while (std::getline(f, line)) {
            if (line.empty() || line[0] == '#') continue;
            // 每行一个包名，去除尾部空白
            while (!line.empty() && (line.back() == '\n' || line.back() == '\r'
                    || line.back() == ' ')) line.pop_back();
            if (!line.empty()) set.insert(line);
        }
        return set;
    }

    static std::string readProcessName() {
        std::ifstream f("/proc/self/cmdline");
        std::string line;
        if (!std::getline(f, line, '\0')) return "";
        // 去除可能的尾部 NULL
        auto pos = line.find('\0');
        if (pos != std::string::npos) line.resize(pos);
        return line;
    }
};

}  // namespace

// Zygisk 模块注册宏
REGISTER_ZYGISK_MODULE(SpoofModule)
