#!/bin/bash
# ============================================
# CloudPhone Agent 宿主机环境准备脚本
# 在部署 Agent 之前运行，检查并安装所有依赖
#
# 使用方法:
#   chmod +x setup-agent-host.sh
#   ./setup-agent-host.sh            # 检查 + 交互式安装
#   ./setup-agent-host.sh --fix      # 自动修复所有问题
#   ./setup-agent-host.sh --check    # 仅检查，不安装
#
# ============================================

set -euo pipefail

# ---- 颜色 ----
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
CYAN='\033[0;36m'
NC='\033[0m'

FIX_MODE=false
CHECK_ONLY=false

for arg in "$@"; do
    case "$arg" in
        --fix)  FIX_MODE=true ;;
        --check) CHECK_ONLY=true ;;
        -h|--help)
            echo "Usage: $0 [--fix] [--check]"
            echo "  --fix   自动修复所有问题"
            echo "  --check 仅检查，不安装任何东西"
            exit 0
            ;;
    esac
done

pass_count=0
warn_count=0
fail_count=0

pass() { pass_count=$((pass_count + 1)); echo -e "  ${GREEN}[PASS]${NC} $1"; }
warn() { warn_count=$((warn_count + 1)); echo -e "  ${YELLOW}[WARN]${NC} $1"; }
fail() { fail_count=$((fail_count + 1)); echo -e "  ${RED}[FAIL]${NC} $1"; }
info() { echo -e "  ${CYAN}[INFO]${NC} $1"; }

confirm() {
    if $CHECK_ONLY; then return 1; fi
    if $FIX_MODE; then return 0; fi
    read -rp "  $1 [Y/n] " ans
    [[ "$ans" != "n" && "$ans" != "N" ]]
}

# ============================================
# 1. 系统信息
# ============================================
section() {
    echo ""
    echo -e "${CYAN}========================================${NC}"
    echo -e "${CYAN}  $1${NC}"
    echo -e "${CYAN}========================================${NC}"
}

show_system_info() {
    section "系统信息"
    info "OS:      $(lsb_release -ds 2>/dev/null || cat /etc/os-release | grep PRETTY_NAME | cut -d= -f2)"
    info "Kernel:  $(uname -r)"
    info "Arch:    $(uname -m)"
    info "CPU:     $(lscpu | grep 'Model name' | head -1 | sed 's/Model name:\s*//')"
    info "Cores:   $(nproc)"
    info "Memory:  $(free -h | awk '/Mem:/ {print $2}')"
}

# ============================================
# 2. Docker 检查
# ============================================
check_docker() {
    section "Docker"

    if ! command -v docker &>/dev/null; then
        fail "Docker 未安装"
        if confirm "是否安装 Docker?"; then
            install_docker
        fi
        return
    fi

    local version
    version=$(docker version --format '{{.Server.Version}}')
    pass "Docker 已安装 (v${version})"

    # 检查 Docker 服务是否运行
    if systemctl is-active docker &>/dev/null; then
        pass "Docker 服务正在运行"
    else
        fail "Docker 服务未运行"
        if confirm "是否启动 Docker?"; then
            systemctl start docker
            systemctl enable docker
            pass "Docker 已启动并设为开机自启"
        fi
    fi

    # 检查 Docker Compose
    if docker compose version &>/dev/null; then
        local compose_ver
        compose_ver=$(docker compose version --short 2>/dev/null)
        pass "Docker Compose (plugin) v${compose_ver}"
    elif command -v docker-compose &>/dev/null; then
        pass "Docker Compose (standalone)"
    else
        fail "Docker Compose 未安装"
        if confirm "是否安装 Docker Compose 插件?"; then
            apt-get install -y docker-compose-plugin
        fi
    fi

    # 检查 userland-proxy 配置
    check_docker_config
}

check_docker_config() {
    local config_file="/etc/docker/daemon.json"

    if [ ! -f "$config_file" ]; then
        warn "daemon.json 不存在，使用默认配置"
        return
    fi

    if grep -q '"userland-proxy"\s*:\s*false' "$config_file"; then
        fail "daemon.json 中 userland-proxy=false 会导致 redroid ADB 不可达"
        echo -e "  ${RED}  这是已知问题: docker-proxy (userland) 可以转发 IPv4→IPv6${NC}"
        echo -e "  ${RED}  而 iptables DNAT 无法转发 IPv4→IPv6，redroid adbd 只监听 IPv6${NC}"
        if confirm "是否自动移除 userland-proxy: false?"; then
            cp "$config_file" "${config_file}.bak.$(date +%Y%m%d%H%M%S)"
            # 使用 python3 来安全地修改 JSON
            python3 -c "
import json, sys
with open('${config_file}') as f:
    cfg = json.load(f)
cfg.pop('userland-proxy', None)
with open('${config_file}', 'w') as f:
    json.dump(cfg, f, indent=4)
print('  已移除 userland-proxy 配置')
"
            systemctl reload docker 2>/dev/null || systemctl restart docker
            pass "已移除 userland-proxy=false 并重启 Docker"
        fi
    else
        pass "daemon.json 无 userland-proxy 限制"
    fi

    # 检查 live-restore
    if grep -q '"live-restore"\s*:\s*true' "$config_file"; then
        pass "live-restore 已启用 (Docker 升级时容器不中断)"
    fi
}

install_docker() {
    info "安装 Docker CE..."
    apt-get update
    apt-get install -y ca-certificates curl gnupg

    install -m 0755 -d /etc/apt/keyrings
    curl -fsSL https://download.docker.com/linux/ubuntu/gpg | gpg --dearmor -o /etc/apt/keyrings/docker.gpg
    chmod a+r /etc/apt/keyrings/docker.gpg

    echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.gpg] https://download.docker.com/linux/ubuntu $(lsb_release -cs) stable" \
        > /etc/apt/sources.list.d/docker.list

    apt-get update
    apt-get install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
    systemctl enable docker
    systemctl start docker
    pass "Docker 安装完成"
}

# ============================================
# 3. Docker 网络
# ============================================
check_docker_network() {
    section "Docker 网络"

    if docker network inspect cloudphone &>/dev/null; then
        pass "cloudphone 网络已存在"
    else
        fail "cloudphone 网络不存在 (Agent 和 redroid 容器需要)"
        if confirm "是否创建 cloudphone 网络?"; then
            docker network create cloudphone
            pass "cloudphone 网络已创建"
        fi
    fi
}

# ============================================
# 4. KVM 检查
# ============================================
check_kvm() {
    section "KVM 虚拟化加速"

    local has_kvm=false
    if [ -e /dev/kvm ]; then
        has_kvm=true
        local kvm_owner
        kvm_owner=$(stat -c '%G' /dev/kvm)
        local kvm_perm
        kvm_perm=$(stat -c '%a' /dev/kvm)
        pass "KVM 设备存在 (/dev/kvm)"

        if [ "$kvm_perm" = "000" ] || [ ! -r /dev/kvm ]; then
            warn "KVM 权限为 ${kvm_perm}，Docker 容器无法访问 (QEMU 将使用 TCG 软件模拟)"
            info "  启用 KVM: chmod 666 /dev/kvm"
            info "  禁用 KVM: chmod 000 /dev/kvm (当前状态)"
        else
            info "KVM 权限 ${kvm_perm}，容器可访问 (Android 启动 ~10s)"
        fi
    else
        warn "KVM 不可用 (/dev/kvm 不存在)"
        info "  CPU 不支持虚拟化 或 虚拟化在 BIOS 中未开启"
        info "  Android 将使用 QEMU TCG 软件模拟 (启动 ~20s)"
    fi

    # 检查 CPU 虚拟化支持
    if grep -qE 'vmx|svm' /proc/cpuinfo; then
        pass "CPU 支持硬件虚拟化 (VT-x/AMD-V)"
    else
        warn "CPU 不支持硬件虚拟化"
    fi

    # 安全提醒
    echo ""
    info "安全提醒: --network host + --privileged + KVM = 内核崩溃!"
    info "  当前配置使用 bridge 网络 + KVM，这是安全的组合"
}

# ============================================
# 5. GPU 检查
# ============================================
check_gpu() {
    section "GPU 加速"

    local gpu_found=false

    # 检查 Intel 核显
    if lspci 2>/dev/null | grep -qi 'Intel.*VGA\|Intel.*Graphics'; then
        gpu_found=true
        local intel_model
        intel_model=$(lscpu 2>/dev/null | grep 'Model name' | head -1 | sed 's/Model name:\s*//' || echo "Intel")
        info "检测到 Intel 核显"

        if lsmod | grep -q i915; then
            pass "Intel i915 驱动已加载"
        else
            warn "Intel i915 驱动未加载"
            if confirm "是否加载 i915 驱动?"; then
                modprobe i915
                pass "i915 驱动已加载"
            fi
        fi
    fi

    # 检查 NVIDIA 独显
    if lspci 2>/dev/null | grep -qi 'NVIDIA'; then
        gpu_found=true
        local nvidia_model
        nvidia_model=$(lspci 2>/dev/null | grep -i 'NVIDIA' | grep -i 'VGA' | sed 's/.*: //' || echo "NVIDIA GPU")
        info "检测到 NVIDIA GPU: ${nvidia_model}"

        if command -v nvidia-smi &>/dev/null && timeout 5 nvidia-smi &>/dev/null; then
            local nvidia_ver
            nvidia_ver=$(nvidia-smi --query-gpu=driver_version --format=csv,noheader 2>/dev/null | head -1)
            pass "NVIDIA 驱动已安装 (v${nvidia_ver})"

            # 检查 NVIDIA Container Toolkit
            if command -v nvidia-container-runtime &>/dev/null; then
                pass "NVIDIA Container Toolkit 已安装"
            else
                warn "NVIDIA Container Toolkit 未安装 (redroid 不需要，但可用于其他 GPU 容器)"
                if confirm "是否安装 NVIDIA Container Toolkit?"; then
                    install_nvidia_container_toolkit
                fi
            fi
        else
            # nouveau 驱动
            if lsmod | grep -q nouveau; then
                warn "NVIDIA 使用 nouveau 开源驱动 (性能差，不支持 CUDA)"
                if confirm "是否安装 NVIDIA 官方驱动?"; then
                    install_nvidia_driver
                fi
            else
                fail "NVIDIA GPU 存在但无驱动"
                if confirm "是否安装 NVIDIA 驱动?"; then
                    install_nvidia_driver
                fi
            fi
        fi
    fi

    if ! $gpu_found; then
        warn "未检测到 GPU，Android 将使用软件渲染"
    fi

    # 检查 /dev/dri
    if [ -d /dev/dri ]; then
        local card_count=0
        card_count=$(ls /dev/dri/card* 2>/dev/null | wc -l)
        local render_count=0
        render_count=$(ls /dev/dri/renderD* 2>/dev/null | wc -l)
        pass "/dev/dri 存在 (${card_count} card, ${render_count} render)"

        # 检查权限
        if [ -r /dev/dri/renderD128 ]; then
            pass "/dev/dri/renderD128 可读"
        else
            warn "/dev/dri/renderD128 不可读，容器可能无法使用 GPU"
        fi
    else
        warn "/dev/dri 不存在 (需要 GPU 驱动 + mesa)"
    fi

    echo ""
    info "redroid GPU 模式:"
    info "  guest = 软件渲染 (当前默认，无需额外配置)"
    info "  host  = GPU 直通 (需要 /dev/dri + gpu_mode=host)"
}

install_nvidia_driver() {
    info "检测可用 NVIDIA 驱动版本..."
    local kernel_ver
    kernel_ver=$(uname -r)

    # 内核 5.x 建议用 535，内核 6.x 可以用 580
    local preferred_driver="nvidia-driver-535-server"
    if [[ "$kernel_ver" == 6.* ]]; then
        preferred_driver="nvidia-driver-580"
    fi

    info "推荐驱动: ${preferred_driver} (内核 ${kernel_ver})"

    if ubuntu-drivers devices 2>/dev/null | grep -q "$preferred_driver"; then
        apt-get update
        apt-get install -y "$preferred_driver"
        pass "NVIDIA 驱动已安装"
        warn "需要重启服务器才能加载驱动"
        warn "重启后运行 nvidia-smi 验证"
    else
        # 自动选择推荐版本
        local recommended
        recommended=$(ubuntu-drivers devices 2>/dev/null | grep 'recommended' | head -1 | awk '{print $NF}')
        if [ -n "$recommended" ]; then
            info "自动选择推荐版本: ${recommended}"
            apt-get update
            apt-get install -y "$recommended"
            pass "NVIDIA 驱动已安装"
            warn "需要重启服务器才能加载驱动"
        else
            fail "无法自动选择 NVIDIA 驱动版本，请手动安装"
        fi
    fi
}

install_nvidia_container_toolkit() {
    curl -fsSL https://nvidia.github.io/libnvidia-container/gpgkey \
        | gpg --dearmor -o /usr/share/keyrings/nvidia-container-toolkit-keyring.gpg
    curl -s -L https://nvidia.github.io/libnvidia-container/stable/deb/nvidia-container-toolkit.list \
        | sed 's#deb https://#deb [signed-by=/usr/share/keyrings/nvidia-container-toolkit-keyring.gpg] https://#g' \
        > /etc/apt/sources.list.d/nvidia-container-toolkit.list
    apt-get update
    apt-get install -y nvidia-container-toolkit
    nvidia-ctk runtime configure --runtime=docker
    systemctl restart docker
    pass "NVIDIA Container Toolkit 已安装并配置"
}

# ============================================
# 6. Binder 设备检查
# ============================================
check_binder() {
    section "Binder 设备 (Android IPC)"

    local binder_ok=true

    # Docker >= 29.x 的 --privileged 自动提供 binder 设备
    local docker_ver
    docker_ver=$(docker version --format '{{.Server.Version}}' 2>/dev/null || echo "0")
    local docker_major docker_minor
    IFS='.' read -r docker_major docker_minor _ <<< "$docker_ver"

    if [ "${docker_major:-0}" -ge 29 ] 2>/dev/null; then
        pass "Docker ${docker_ver}: --privileged 自动提供 binder 设备"
        pass "无需手动挂载 binderfs"
        return
    fi

    warn "Docker ${docker_ver} < 29.0.0，需要手动挂载 binderfs"

    # 检查 binderfs
    if [ -d /dev/binderfs ]; then
        pass "binderfs 已挂载 (/dev/binderfs)"
    else
        fail "binderfs 未挂载"
        if confirm "是否挂载 binderfs?"; then
            setup_binderfs
        fi
    fi

    # 检查 binder 设备
    for dev in /dev/binder /dev/hwbinder /dev/vndbinder; do
        if [ -e "$dev" ]; then
            pass "$dev 存在"
        else
            fail "$dev 不存在"
            binder_ok=false
        fi
    done

    if ! $binder_ok && confirm "是否创建 binder 设备符号链接?"; then
        setup_binderfs
    fi
}

setup_binderfs() {
    # 检查内核模块
    if ! lsmod | grep -q binder_linux; then
        modprobe binder_linux
    fi

    # 挂载 binderfs
    mkdir -p /dev/binderfs
    if ! mountpoint -q /dev/binderfs; then
        mount -t binder binder /dev/binderfs
    fi

    # 创建符号链接
    ln -sf /dev/binderfs/binder /dev/binder 2>/dev/null
    ln -sf /dev/binderfs/hwbinder /dev/hwbinder 2>/dev/null
    ln -sf /dev/binderfs/vndbinder /dev/vndbinder 2>/dev/null

    pass "binderfs 已挂载，设备已创建"

    # 提示持久化
    if [ ! -f /etc/systemd/system/binderfs.service ]; then
        info "建议创建 systemd 服务确保持久化"
        if confirm "是否创建 binderfs systemd 服务?"; then
            create_binderfs_service
        fi
    fi
}

create_binderfs_service() {
    cat > /etc/systemd/system/binderfs.service << 'EOF'
[Unit]
Description=Mount binderfs for Android containers
After=local-fs.target

[Service]
Type=oneshot
RemainAfterExit=yes
ExecStart=/bin/bash -c "modprobe binder_linux && mkdir -p /dev/binderfs && mount -t binder binder /dev/binderfs && ln -sf /dev/binderfs/binder /dev/binder && ln -sf /dev/binderfs/hwbinder /dev/hwbinder && ln -sf /dev/binderfs/vndbinder /dev/vndbinder"

[Install]
WantedBy=multi-user.target
EOF
    systemctl daemon-reload
    systemctl enable binderfs.service
    pass "binderfs systemd 服务已创建并启用"
}

# ============================================
# 7. 端口检查
# ============================================
check_ports() {
    section "端口检查"

    # 检查端口冲突
    local ports_to_check=("5555-5999" "5900-5999" "10000-10999")
    local has_conflict=false

    for range in "${ports_to_check[@]}"; do
        local start_port="${range%-*}"
        local end_port="${range#*-}"

        # 检查是否有端口被占用
        local used_ports
        used_ports=$(ss -tlnp 2>/dev/null | awk -v s="$start_port" -v e="$end_port" '
            $4 ~ /:/ { split($4, a, ":"); port = a[length(a)]; if (port >= s && port <= e) print port }
        ' | sort -u)

        if [ -n "$used_ports" ]; then
            local count
            count=$(echo "$used_ports" | wc -l)
            warn "端口范围 ${range} 有 ${count} 个端口被占用:"
            echo "$used_ports" | head -10 | while read -r p; do
                echo -e "    ${YELLOW}:${p}${NC}"
            done
            has_conflict=true
        else
            pass "端口范围 ${range} 可用"
        fi
    done

    if $has_conflict; then
        warn "端口冲突可能导致 redroid 容器启动失败"
    fi
}

# ============================================
# 8. 磁盘空间检查
# ============================================
check_disk() {
    section "磁盘空间"

    local data_dir="/data"
    local root_space
    root_space=$(df -h / | awk 'NR==2 {print $4}')
    local root_pct
    root_pct=$(df / | awk 'NR==2 {print $5}' | tr -d '%')

    pass "根分区剩余: ${root_space} (已用 ${root_pct}%)"

    if [ "$root_pct" -gt 90 ]; then
        fail "磁盘空间不足 10%，redroid 容器需要大量存储"
    elif [ "$root_pct" -gt 80 ]; then
        warn "磁盘使用率 ${root_pct}%，建议清理"
    fi

    # 检查 /data 目录
    if [ -d "$data_dir" ]; then
        local data_space
        data_space=$(df -h "$data_dir" | awk 'NR==2 {print $4}')
        local data_pct
        data_pct=$(df "$data_dir" | awk 'NR==2 {print $5}' | tr -d '%')
        pass "/data 剩余: ${data_space} (已用 ${data_pct}%)"

        if [ "$data_pct" -gt 90 ]; then
            fail "/data 空间不足"
        fi
    else
        warn "/data 不存在，将使用根分区存储 Android 数据"
    fi

    # 检查 Docker 磁盘使用
    if command -v docker &>/dev/null && systemctl is-active docker &>/dev/null; then
        local docker_size
        docker_size=$(docker system df 2>/dev/null | tail -1 | awk '{print $NF}' || echo "unknown")
        info "Docker 磁盘使用: ${docker_size}"
    fi
}

# ============================================
# 9. 系统依赖
# ============================================
check_system_deps() {
    section "系统依赖"

    local deps=(
        "curl:网络请求"
        "wget:文件下载"
        "nc:端口测试 (netcat-openbsd)"
        "ca-certificates:SSL 证书"
        "gpg:GPG 密钥管理 (gnupg)"
        "python3:脚本工具"
        "lsof:端口检查"
    )

    local missing=()

    for dep in "${deps[@]}"; do
        local cmd="${dep%%:*}"
        local desc="${dep#*:}"

        if command -v "$cmd" &>/dev/null || dpkg -l "$cmd" &>/dev/null; then
            pass "${cmd} (${desc})"
        else
            fail "${cmd} 未安装 (${desc})"
            # 提取实际包名
            local pkg_name="$cmd"
            missing+=("$pkg_name")
        fi
    done

    if [ ${#missing[@]} -gt 0 ] && confirm "是否安装缺失的依赖?"; then
        apt-get update
        apt-get install -y "${missing[@]}"
        pass "依赖安装完成"
    fi
}

# ============================================
# 10. Docker 数据清理 (可选)
# ============================================
check_docker_cleanup() {
    section "Docker 清理"

    local images_count
    images_count=$(docker images -f "dangling=true" -q 2>/dev/null | wc -l)
    local containers_count
    containers_count=$(docker ps -a -f "status=exited" -q 2>/dev/null | wc -l)
    local volumes_count
    volumes_count=$(docker volume ls -f "dangling=true" -q 2>/dev/null | wc -l)

    if [ "$images_count" -gt 0 ]; then
        warn "${images_count} 个悬空镜像"
    else
        pass "无悬空镜像"
    fi

    if [ "$containers_count" -gt 0 ]; then
        warn "${containers_count} 个已停止容器"
    else
        pass "无已停止容器"
    fi

    if [ "$volumes_count" -gt 0 ]; then
        warn "${volumes_count} 个未使用卷"
    else
        pass "无未使用卷"
    fi

    if [ "$images_count" -gt 0 ] || [ "$containers_count" -gt 0 ] || [ "$volumes_count" -gt 0 ]; then
        if confirm "是否清理?"; then
            docker system prune -f
            docker volume prune -f
            pass "清理完成"
        fi
    fi
}

# ============================================
# 汇总
# ============================================
show_summary() {
    section "检查结果汇总"

    local total=$((pass_count + warn_count + fail_count))
    echo -e "  总检查项: ${total}"
    echo -e "  ${GREEN}通过: ${pass_count}${NC}"
    echo -e "  ${YELLOW}警告: ${warn_count}${NC}"
    echo -e "  ${RED}失败: ${fail_count}${NC}"
    echo ""

    if [ $fail_count -eq 0 ]; then
        echo -e "  ${GREEN}环境准备就绪，可以部署 Agent${NC}"
    else
        echo -e "  ${RED}存在 ${fail_count} 个问题需要解决${NC}"
        echo ""
        echo -e "  修复建议:"
        echo -e "    ${CYAN}./setup-agent-host.sh --fix${NC}  自动修复所有问题"
    fi
}

# ============================================
# Main
# ============================================
main() {
    echo ""
    echo -e "${CYAN}========================================${NC}"
    echo -e "${CYAN}  CloudPhone Agent 宿主机环境检查${NC}"
    echo -e "${CYAN}========================================${NC}"

    if $CHECK_ONLY; then
        info "仅检查模式，不会安装任何东西"
    elif $FIX_MODE; then
        info "自动修复模式"
    else
        info "交互模式 (使用 --fix 自动修复, --check 仅检查)"
    fi

    show_system_info
    check_system_deps
    check_docker
    check_docker_network
    check_kvm
    check_gpu
    check_binder
    check_ports
    check_disk
    check_docker_cleanup
    show_summary
}

main
