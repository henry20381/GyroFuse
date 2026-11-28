#include "padgyro.h"

#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <string.h>
#include <unistd.h>
#include <sys/ioctl.h>

/* ---- 内核 UAPI：linux/uhid.h（NDK 里不一定有，这里自带一份最小定义） ---- */
#define UHID_DATA_MAX 4096

struct uhid_create2_req {
    uint8_t name[128];
    uint8_t phys[64];
    uint8_t uniq[64];
    uint16_t rd_size;
    uint16_t bus;
    uint32_t vendor;
    uint32_t product;
    uint32_t version;
    uint32_t country;
    uint8_t rd_data[UHID_DATA_MAX];
} __attribute__((packed));

struct uhid_input2_req { uint16_t size; uint8_t data[UHID_DATA_MAX]; } __attribute__((packed));
struct uhid_output_req { uint8_t data[UHID_DATA_MAX]; uint16_t size; uint8_t rtype; } __attribute__((packed));
struct uhid_get_report_req { uint32_t id; uint8_t rnum; uint8_t rtype; } __attribute__((packed));
struct uhid_get_report_reply_req {
    uint32_t id; uint16_t err; uint16_t size; uint8_t data[UHID_DATA_MAX];
} __attribute__((packed));
struct uhid_set_report_req {
    uint32_t id; uint8_t rnum; uint8_t rtype; uint16_t size; uint8_t data[UHID_DATA_MAX];
} __attribute__((packed));
struct uhid_set_report_reply_req { uint32_t id; uint16_t err; } __attribute__((packed));

struct uhid_event {
    uint32_t type;
    union {
        struct uhid_create2_req create2;
        struct uhid_input2_req input2;
        struct uhid_output_req output;
        struct uhid_get_report_req get_report;
        struct uhid_get_report_reply_req get_report_reply;
        struct uhid_set_report_req set_report;
        struct uhid_set_report_reply_req set_report_reply;
    } u;
} __attribute__((packed));

enum {
    UHID_CREATE2 = 11,
    UHID_INPUT2 = 12,
    UHID_DESTROY = 1,
    UHID_START = 2,
    UHID_STOP = 3,
    UHID_OPEN = 4,
    UHID_CLOSE = 5,
    UHID_OUTPUT = 6,
    UHID_GET_REPORT = 9,
    UHID_GET_REPORT_REPLY = 10,
    UHID_SET_REPORT = 13,
    UHID_SET_REPORT_REPLY = 14,
};

#define BUS_USB 0x03
#define BUS_BLUETOOTH 0x05

static int g_fd = -1;
static uint8_t g_evbuf[sizeof(struct uhid_event) + 64];

static int write_event(struct uhid_event *ev, size_t len)
{
    ssize_t n = write(g_fd, ev, len);
    if (n < 0) {
        if (errno == EAGAIN) return 0;
        logmsg("uhid write failed: %s", strerror(errno));
        return -1;
    }
    return 0;
}

int uhid_send_input(const uint8_t *data, size_t len)
{
    if (g_fd < 0) return -1;
    if (len > UHID_DATA_MAX) len = UHID_DATA_MAX;
    struct uhid_event *ev = (struct uhid_event *)g_evbuf;
    memset(ev, 0, sizeof(struct uhid_event));
    ev->type = UHID_INPUT2;
    ev->u.input2.size = (uint16_t)len;
    memcpy(ev->u.input2.data, data, len);
    return write_event(ev, sizeof(uint32_t) + sizeof(uint16_t) + len);
}

int uhid_open_device(int kind)
{
    const uint8_t *desc = NULL;
    size_t desc_len = 0;
    uint16_t bus = 0, vid = 0, pid = 0, ver = 0;
    const char *name = NULL;
    int report_size = 0;
    if (profile_desc(kind, &desc, &desc_len, &bus, &vid, &pid, &ver,
                     &name, &report_size) != 0) {
        logmsg("unknown profile %d", kind);
        return -1;
    }

    g_fd = open("/dev/uhid", O_RDWR | O_CLOEXEC);
    if (g_fd < 0) {
        logmsg("open /dev/uhid failed: %s", strerror(errno));
        return -1;
    }

    struct uhid_event *ev = (struct uhid_event *)g_evbuf;
    memset(ev, 0, sizeof(struct uhid_event));
    ev->type = UHID_CREATE2;

    /* create2 是 union 的最大成员，直接按 create2 布局填充 */
    struct uhid_create2_req *cr = &ev->u.create2;
    snprintf((char *)cr->name, sizeof(cr->name), "%s", name);
    snprintf((char *)cr->phys, sizeof(cr->phys), "gyropad/virtual");
    snprintf((char *)cr->uniq, sizeof(cr->uniq), "GYROPAD000001");
    cr->rd_size = (uint16_t)desc_len;
    cr->bus = bus;
    cr->vendor = vid;
    cr->product = pid;
    cr->version = ver;
    cr->country = 0;
    memcpy(cr->rd_data, desc, desc_len);

    size_t create_len = offsetof(struct uhid_create2_req, rd_data) + desc_len;
    if (write_event(ev, sizeof(uint32_t) + create_len) != 0) {
        close(g_fd); g_fd = -1;
        return -1;
    }

    /* 等内核 HID 栈把设备拉起来。GET_REPORT 等也必须在这里应答，
     * 否则 DS4/Switch 驱动的 probe 会超时。 */
    int started = 0;
    for (int i = 0; i < 400 && !started; i++) { /* 最多 4s */
        struct pollfd pfd = { .fd = g_fd, .events = POLLIN };
        int pr = poll(&pfd, 1, 10);
        if (pr <= 0) continue;
        ssize_t n = read(g_fd, g_evbuf, sizeof(g_evbuf));
        if (n < (ssize_t)sizeof(uint32_t)) continue;
        struct uhid_event *e = (struct uhid_event *)g_evbuf;
        if (e->type == UHID_START) {
            started = 1;
        } else if (e->type == UHID_GET_REPORT) {
            /* 驱动的 probe 可能在 START 之后立刻要 feature report，必须马上回 */
            uint8_t data[UHID_DATA_MAX];
            int dl = profile_handle_get_report(kind, e->u.get_report.rnum,
                                               e->u.get_report.rtype, data, sizeof(data));
            struct uhid_event *r = (struct uhid_event *)g_evbuf;
            uint32_t id = e->u.get_report.id;
            memset(r, 0, sizeof(struct uhid_event));
            r->type = UHID_GET_REPORT_REPLY;
            r->u.get_report_reply.id = id;
            r->u.get_report_reply.err = (uint16_t)(dl > 0 ? 0 : -1);
            r->u.get_report_reply.size = (uint16_t)(dl > 0 ? dl : 0);
            if (dl > 0) memcpy(r->u.get_report_reply.data, data, (size_t)dl);
            write_event(r, sizeof(uint32_t) + sizeof(struct uhid_get_report_reply_req));
        }
    }
    if (!started) {
        logmsg("uhid: device did not start (check /dev/uhid permission / SELinux)");
    } else {
        logmsg("uhid: '%s' created (%zu byte descriptor, %d byte reports, bus=%u vid=%04x pid=%04x)",
               name, desc_len, report_size, bus, vid, pid);
    }

    int fl = fcntl(g_fd, F_GETFL, 0);
    fcntl(g_fd, F_SETFL, fl | O_NONBLOCK);
    return started ? 0 : -1;
}

int uhid_fd(void) { return g_fd; }

void uhid_close(void)
{
    if (g_fd >= 0) {
        struct uhid_event *ev = (struct uhid_event *)g_evbuf;
        memset(ev, 0, sizeof(uint32_t));
        ev->type = UHID_DESTROY;
        (void)!write(g_fd, ev, sizeof(uint32_t));
        close(g_fd);
        g_fd = -1;
    }
}

/* 读取并处理 uhid 上报事件（OUTPUT / GET_REPORT / SET_REPORT ...） */
int uhid_pump(const pad_state_t *st)
{
    if (g_fd < 0) return -1;
    for (;;) {
        ssize_t n = read(g_fd, g_evbuf, sizeof(g_evbuf));
        if (n < 0) {
            if (errno == EAGAIN || errno == EINTR) return 0;
            logmsg("uhid read: %s", strerror(errno));
            return -1;
        }
        if (n < (ssize_t)sizeof(uint32_t)) return 0;
        struct uhid_event *e = (struct uhid_event *)g_evbuf;

        switch (e->type) {
        case UHID_OUTPUT: {
            uint8_t reply[128];
            int rl = profile_handle_output(g_cfg.kind, e->u.output.data,
                                           e->u.output.size, st, reply, sizeof(reply));
            if (rl > 0) uhid_send_input(reply, (size_t)rl);
            break;
        }
        case UHID_GET_REPORT: {
            uint8_t data[UHID_DATA_MAX];
            int dl = profile_handle_get_report(g_cfg.kind, e->u.get_report.rnum,
                                               e->u.get_report.rtype, data, sizeof(data));
            struct uhid_event *r = (struct uhid_event *)g_evbuf; /* 复用缓冲，先拷贝 id */
            uint32_t id = e->u.get_report.id;
            memset(r, 0, sizeof(struct uhid_event));
            r->type = UHID_GET_REPORT_REPLY;
            r->u.get_report_reply.id = id;
            r->u.get_report_reply.err = (uint16_t)(dl > 0 ? 0 : -1);
            r->u.get_report_reply.size = (uint16_t)(dl > 0 ? dl : 0);
            if (dl > 0) memcpy(r->u.get_report_reply.data, data, (size_t)dl);
            write_event(r, sizeof(uint32_t) + sizeof(struct uhid_get_report_reply_req));
            break;
        }
        case UHID_SET_REPORT: {
            uint32_t id = e->u.set_report.id;
            struct uhid_event *r = (struct uhid_event *)g_evbuf;
            memset(r, 0, sizeof(struct uhid_event));
            r->type = UHID_SET_REPORT_REPLY;
            r->u.set_report_reply.id = id;
            r->u.set_report_reply.err = 0;
            write_event(r, sizeof(uint32_t) + sizeof(struct uhid_set_report_reply_req));
            break;
        }
        case UHID_STOP:
        case UHID_CLOSE:
        case UHID_OPEN:
        case UHID_START:
        default:
            break;
        }
    }
}
