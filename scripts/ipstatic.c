// ipstatic: statically configure eth0 (10.0.2.15/24, up, default via 10.0.2.2)
// for the AMZOS emulator guest (ranchu, no DHCP lease available).
// Runs as an init oneshot service (init domain, NET_ADMIN via sepolicy).
// Progress goes to /dev/kmsg (init can write kmsg). Exit codes:
// 10 socket, 11 getlink send, 12 getlink recv, 14 eth0 missing in dump,
// 15 nlmsg error in dump, 20 newlink, 30 newaddr, 40 newroute, 0 ok.
// Build: gcc -static -O2 -o ipstatic ipstatic.c
#include <errno.h>
#include <fcntl.h>
#include <stdio.h>
#include <string.h>
#include <unistd.h>
#include <arpa/inet.h>
#include <net/if.h>
#include <sys/socket.h>
#include <linux/netlink.h>
#include <linux/rtnetlink.h>

static int nl_fd = -1;
static unsigned nl_seq = 0;
static int kf = -1;

static void klog(const char* s) {
    if (kf < 0) {
        kf = open("/dev/kmsg", O_WRONLY | O_CLOEXEC);
        if (kf < 0) return;
    }
    char b[160];
    int n = snprintf(b, sizeof(b), "ipstatic: %s (errno=%d)\n", s, errno);
    if (n > 0) (void)write(kf, b, (size_t)n);
}

static int nl_open(void) {
    nl_fd = socket(AF_NETLINK, SOCK_RAW | SOCK_CLOEXEC, NETLINK_ROUTE);
    if (nl_fd < 0) return -1;
    // No explicit bind: kernel autobinds on first send.
    return 0;
}

// Send request, wait for ACK matching seq. Returns 0 on success (or EEXIST),
// -1 on error.
static int nl_talk(struct nlmsghdr* req, size_t len) {
    req->nlmsg_seq = ++nl_seq;
    req->nlmsg_pid = (unsigned)getpid();
    struct sockaddr_nl nladdr;
    memset(&nladdr, 0, sizeof(nladdr));
    nladdr.nl_family = AF_NETLINK;
    struct iovec iov;
    memset(&iov, 0, sizeof(iov));
    iov.iov_base = req;
    iov.iov_len = len;
    struct msghdr msg;
    memset(&msg, 0, sizeof(msg));
    msg.msg_name = &nladdr;
    msg.msg_namelen = sizeof(nladdr);
    msg.msg_iov = &iov;
    msg.msg_iovlen = 1;
    if (sendmsg(nl_fd, &msg, 0) < 0) return -1;
    char buf[8192];
    for (;;) {
        ssize_t n = recv(nl_fd, buf, sizeof(buf), 0);
        if (n < 0) {
            if (errno == EINTR) continue;
            return -1;
        }
        struct nlmsghdr* h = (struct nlmsghdr*)buf;
        for (; (char*)h < buf + n; h = (struct nlmsghdr*)((char*)h + NLMSG_ALIGN(h->nlmsg_len))) {
            if (h->nlmsg_len < sizeof(*h)) break;
            if (h->nlmsg_seq != nl_seq) continue;
            if (h->nlmsg_type == NLMSG_ERROR) {
                struct nlmsgerr* e = (struct nlmsgerr*)NLMSG_DATA(h);
                if (e->error == 0 || e->error == -EEXIST) return 0;
                errno = -e->error;
                return -1;
            }
            if (h->nlmsg_type == NLMSG_DONE) return 0;
        }
    }
}

static void* nl_addattr(struct nlmsghdr* req, size_t reqsz, int type,
                        const void* data, size_t dlen) {
    size_t off = NLMSG_ALIGN(req->nlmsg_len);
    if (off + RTA_SPACE(dlen) > reqsz) return 0;
    struct rtattr* a = (struct rtattr*)((char*)req + off);
    a->rta_type = (unsigned short)type;
    a->rta_len = (unsigned short)RTA_LENGTH(dlen);
    if (dlen) memcpy(RTA_DATA(a), data, dlen);
    req->nlmsg_len = (unsigned)off + RTA_ALIGN(a->rta_len);
    return a;
}

int main(void) {
    klog("start");
    if (nl_open() != 0) { klog("nl_open fail"); return 10; }
    klog("nl open ok");
    // Resolve eth0 index via RTM_GETLINK dump (multi-recv until DONE/ERROR).
    unsigned ifindex = 0;
    {
        char reqbuf[256];
        struct nlmsghdr* req = (struct nlmsghdr*)reqbuf;
        memset(reqbuf, 0, sizeof(reqbuf));
        req->nlmsg_len = NLMSG_LENGTH(sizeof(struct ifinfomsg));
        req->nlmsg_type = RTM_GETLINK;
        req->nlmsg_flags = NLM_F_REQUEST | NLM_F_DUMP;
        req->nlmsg_seq = ++nl_seq;
        req->nlmsg_pid = (unsigned)getpid();
        struct sockaddr_nl nladdr;
        memset(&nladdr, 0, sizeof(nladdr));
        nladdr.nl_family = AF_NETLINK;
        struct iovec iov;
        memset(&iov, 0, sizeof(iov));
        iov.iov_base = req;
        iov.iov_len = req->nlmsg_len;
        struct msghdr msg;
        memset(&msg, 0, sizeof(msg));
        msg.msg_name = &nladdr;
        msg.msg_namelen = sizeof(nladdr);
        msg.msg_iov = &iov;
        msg.msg_iovlen = 1;
        if (sendmsg(nl_fd, &msg, 0) < 0) { klog("getlink send fail"); return 11; }
        klog("getlink sent");
        char ansbuf[8192];
        int rounds = 0;
        int done = 0;
        while (rounds++ < 8 && !done) {
            ssize_t n = recv(nl_fd, ansbuf, sizeof(ansbuf), 0);
            if (n <= 0) { klog("getlink recv fail"); return 12; }
            struct nlmsghdr* h = (struct nlmsghdr*)ansbuf;
            int rem = (int)n;
            for (; NLMSG_OK(h, rem); h = NLMSG_NEXT(h, rem)) {
                if (h->nlmsg_seq != nl_seq && h->nlmsg_type != NLMSG_DONE) continue;
                if (h->nlmsg_type == NLMSG_DONE) { done = 1; break; }
                if (h->nlmsg_type == NLMSG_ERROR) {
                    struct nlmsgerr* e = (struct nlmsgerr*)NLMSG_DATA(h);
                    char eb[64];
                    snprintf(eb, sizeof(eb), "getlink nlerr %d", e->error);
                    klog(eb);
                    return 15;
                }
                if (h->nlmsg_type != RTM_NEWLINK) continue;
                struct ifinfomsg* ifi = (struct ifinfomsg*)NLMSG_DATA(h);
                struct rtattr* a = IFLA_RTA(ifi);
                int alen = (int)(h->nlmsg_len - NLMSG_LENGTH(sizeof(*ifi)));
                for (; RTA_OK(a, alen); a = RTA_NEXT(a, alen)) {
                    if (a->rta_type == IFLA_IFNAME) {
                        const char* nm = (const char*)RTA_DATA(a);
                        char tmp[16];
                        size_t cl = RTA_PAYLOAD(a);
                        if (cl >= sizeof(tmp)) cl = sizeof(tmp) - 1;
                        memcpy(tmp, nm, cl);
                        tmp[cl] = 0;
                        if (strcmp(tmp, "eth0") == 0) {
                            ifindex = (unsigned)ifi->ifi_index;
                            char fb[64];
                            snprintf(fb, sizeof(fb), "eth0 flags=0x%x",
                                     (unsigned)ifi->ifi_flags);
                            klog(fb);
                        }
                    }
                }
            }
        }
    }
    if (ifindex == 0) { klog("eth0 missing"); return 14; }
    klog("eth0 found, link up");
    unsigned long ip, gw;
    ip = (unsigned long)inet_addr("10.0.2.15");
    gw = (unsigned long)inet_addr("10.0.2.2");
    // 1. link up
    {
        char buf[512];
        struct nlmsghdr* req = (struct nlmsghdr*)buf;
        memset(buf, 0, sizeof(buf));
        req->nlmsg_len = NLMSG_LENGTH(sizeof(struct ifinfomsg));
        req->nlmsg_type = RTM_NEWLINK;
        req->nlmsg_flags = NLM_F_REQUEST | NLM_F_ACK;
        struct ifinfomsg* ifi = (struct ifinfomsg*)NLMSG_DATA(req);
        ifi->ifi_family = AF_UNSPEC;
        ifi->ifi_index = (int)ifindex;
        ifi->ifi_flags = IFF_UP;
        ifi->ifi_change = IFF_UP;
        if (nl_talk(req, req->nlmsg_len) != 0) { klog("newlink fail"); return 20; }
    }
    klog("link ok, addr");
    // 2. addr 10.0.2.15/24
    {
        char buf[1024];
        struct nlmsghdr* req = (struct nlmsghdr*)buf;
        memset(buf, 0, sizeof(buf));
        req->nlmsg_len = NLMSG_LENGTH(sizeof(struct ifaddrmsg));
        req->nlmsg_type = RTM_NEWADDR;
        req->nlmsg_flags = NLM_F_REQUEST | NLM_F_ACK | NLM_F_CREATE | NLM_F_REPLACE;
        struct ifaddrmsg* ifa = (struct ifaddrmsg*)NLMSG_DATA(req);
        ifa->ifa_family = AF_INET;
        ifa->ifa_prefixlen = 24;
        ifa->ifa_index = ifindex;
        nl_addattr(req, sizeof(buf), IFA_LOCAL, &ip, 4);
        nl_addattr(req, sizeof(buf), IFA_ADDRESS, &ip, 4);
        if (nl_talk(req, req->nlmsg_len) != 0) { klog("newaddr fail"); return 30; }
    }
    klog("addr ok, route");
    // 3. default via 10.0.2.2
    {
        char buf[1024];
        struct nlmsghdr* req = (struct nlmsghdr*)buf;
        memset(buf, 0, sizeof(buf));
        req->nlmsg_len = NLMSG_LENGTH(sizeof(struct rtmsg));
        req->nlmsg_type = RTM_NEWROUTE;
        req->nlmsg_flags = NLM_F_REQUEST | NLM_F_ACK | NLM_F_CREATE | NLM_F_REPLACE;
        struct rtmsg* rt = (struct rtmsg*)NLMSG_DATA(req);
        rt->rtm_family = AF_INET;
        rt->rtm_dst_len = 0;
        rt->rtm_table = RT_TABLE_MAIN;
        rt->rtm_protocol = RTPROT_BOOT;
        rt->rtm_scope = RT_SCOPE_UNIVERSE;
        rt->rtm_type = RTN_UNICAST;
        nl_addattr(req, sizeof(buf), RTA_GATEWAY, &gw, 4);
        {
            int idx = (int)ifindex;
            nl_addattr(req, sizeof(buf), RTA_OIF, &idx, sizeof(idx));
        }
        if (nl_talk(req, req->nlmsg_len) != 0) { klog("newroute fail"); return 40; }
    }
    klog("done ok");
    return 0;
}
