# amzos-build-tools（编译机辅助脚本归档）

来源：/root 下 AOSP 14 (aosp_x86_64-ap2a-userdebug) 构建调试期产生的一次性脚本与日志。
2026-08-26 归档整理。构建已成功，脚本均已应用到 /root/aosp 源码树，仅供追溯。

| 目录 | 内容 |
|------|------|
| patches/ | p14~p22.sh 等源码补丁应用脚本（21 个） |
| fixes/ | fix_*/auto_fix_*/check_* 等 AIDL/API/APEX/SDK 构建错误修复（151 个） |
| build/ | 构建/重启/清理/lunch 探测脚本（16 个） |
| sync/ | repo sync、缺仓补克隆、rust 拉取守卫（41 个） |
| logs/ | 历史构建日志（119 个） |
| misc/ | rust_repo.tar(4.9G)/rust_archive.tar.gz(5.4G)/go 安装包/pid/bak |

注意：misc/ 占 ~11G，确认无用后可整目录删除。
当前生效的构建入口：/root/auto_build_loop.sh（systemd-run 单元 aosprXX）。
