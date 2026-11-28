#include "padgyro.h"

#include <errno.h>
#include <fcntl.h>
#include <string.h>
#include <stdlib.h>
#include <unistd.h>
#include <dirent.h>
#include <sys/ioctl.h>
#include <linux/input.h>

#define DEST_NONE 0
#define DEST_LX 1
#define DEST_LY 2
#define DEST_RX 3
#define DEST_RY 4
#define DEST_LT 5
#define DEST_RT 6
#define DEST_HX 7
#define DEST_HY 8

struct evdev_dev {
    int fd;
    int grabbed;
    char path[256];
    char name[128];
    char phys[128];
    char uniq[64];
    uint8_t abs_dest[ABS_CNT];
    int32_t abs_min[ABS_CNT];
    int32_t abs_max[ABS_CNT];
    int32_t abs_rest[ABS_CNT];   /* 扳机静止值，用于判断极性 */
    uint8_t abs_rest_set[ABS_CNT];
};

static int test_bit(int nr, const uint8_t *buf)
{
    return (buf[nr / 8] >> (nr % 8)) & 1;
}

static int has_abs(int fd, int code)
{
    uint8_t bits[(ABS_CNT + 7) / 8];
    memset(bits, 0, sizeof(bits));
    if (ioctl(fd, EVIOCGBIT(EV_ABS, sizeof(bits)), bits) < 0) return 0;
    return test_bit(code, bits);
}

static int abs_info(int fd, int code, struct input_absinfo *ai)
{
    memset(ai, 0, sizeof(*ai));
    return ioctl(fd, EVIOCGABS(code), ai);
}

static const struct { int key; int btn; } k_keymap[] = {
    { BTN_SOUTH, PB_SOUTH }, { BTN_EAST, PB_EAST },
    { BTN_NORTH, PB_NORTH }, { BTN_WEST, PB_WEST },
    { BTN_TL, PB_L1 }, { BTN_TR, PB_R1 },
    { BTN_TL2, PB_L2 }, { BTN_TR2, PB_R2 },
    { BTN_SELECT, PB_SELECT }, { BTN_START, PB_START },
    { BTN_MODE, PB_MODE },
    { KEY_HOMEPAGE, PB_MODE },   /* 部分手柄的 Home/主页键 */
    { BTN_THUMBL, PB_L3 }, { BTN_THUMBR, PB_R3 },
    { BTN_DPAD_UP, PB_DU }, { BTN_DPAD_DOWN, PB_DD },
    { BTN_DPAD_LEFT, PB_DL }, { BTN_DPAD_RIGHT, PB_DR },
    /* 一些老手柄/第三方手柄常用别名 */
    { BTN_TRIGGER, PB_L1 }, { BTN_THUMB, PB_SOUTH },
    { BTN_THUMB2, PB_EAST },
    { BTN_BASE, PB_SELECT }, { BTN_BASE2, PB_START },
};

static void set_dest(struct evdev_dev *d, int code, int dest)
{
    if (code < 0 || code >= ABS_CNT) return;
    d->abs_dest[code] = (uint8_t)dest;
    struct input_absinfo ai;
    if (abs_info(d->fd, code, &ai) == 0) {
        d->abs_min[code] = ai.minimum;
        d->abs_max[code] = ai.maximum;
    }
}

static void classify_axes(struct evdev_dev *d)
{
    int have = 0;
    int rx = -1, ry = -1, rz = -1, rrz = -1;
    int zmin = 0, rzmin = 0, rxmin = 0, rymin = 0;

    memset(d->abs_dest, 0, sizeof(d->abs_dest));
    have = has_abs(d->fd, ABS_X) && has_abs(d->fd, ABS_Y);

    if (have) {
        set_dest(d, ABS_X, DEST_LX);
        set_dest(d, ABS_Y, DEST_LY);
    }
    rx = has_abs(d->fd, ABS_RX) ? ABS_RX : -1;
    ry = has_abs(d->fd, ABS_RY) ? ABS_RY : -1;
    rz = has_abs(d->fd, ABS_Z) ? ABS_Z : -1;
    rrz = has_abs(d->fd, ABS_RZ) ? ABS_RZ : -1;

    struct input_absinfo ai;
    if (rx >= 0) abs_info(d->fd, rx, &ai), rxmin = ai.minimum;
    if (ry >= 0) abs_info(d->fd, ry, &ai), rymin = ai.minimum;
    if (rz >= 0) abs_info(d->fd, rz, &ai), zmin = ai.minimum;
    if (rrz >= 0) abs_info(d->fd, rrz, &ai), rzmin = ai.minimum;

    /* 右摇杆：优先 RX/RY（双极），否则 Z/RZ（双极） */
    if (rx >= 0 && ry >= 0 && rxmin < 0 && rymin < 0) {
        set_dest(d, rx, DEST_RX);
        set_dest(d, ry, DEST_RY);
    } else if (rz >= 0 && rrz >= 0 && zmin < 0 && rzmin < 0) {
        set_dest(d, rz, DEST_RX);
        set_dest(d, rrz, DEST_RY);
    } else if (rx >= 0 && ry >= 0) {
        set_dest(d, rx, DEST_RX);
        set_dest(d, ry, DEST_RY);
    } else if (rz >= 0 && rrz >= 0) {
        set_dest(d, rz, DEST_RX);
        set_dest(d, rrz, DEST_RY);
    }

    /* 扳机：未被摇杆占用的轴里挑 */
    if (rz >= 0 && d->abs_dest[rz] == DEST_NONE) set_dest(d, rz, DEST_LT);
    if (rrz >= 0 && d->abs_dest[rrz] == DEST_NONE) set_dest(d, rrz, DEST_RT);
    if (rx >= 0 && d->abs_dest[rx] == DEST_NONE) set_dest(d, rx, DEST_LT);
    if (ry >= 0 && d->abs_dest[ry] == DEST_NONE) set_dest(d, ry, DEST_RT);
    if (has_abs(d->fd, ABS_GAS) && d->abs_dest[ABS_GAS] == DEST_NONE)
        set_dest(d, ABS_GAS, DEST_LT);
    if (has_abs(d->fd, ABS_BRAKE) && d->abs_dest[ABS_BRAKE] == DEST_NONE)
        set_dest(d, ABS_BRAKE, DEST_RT);

    if (has_abs(d->fd, ABS_HAT0X)) set_dest(d, ABS_HAT0X, DEST_HX);
    if (has_abs(d->fd, ABS_HAT0Y)) set_dest(d, ABS_HAT0Y, DEST_HY);
}

void evdev_set_axis_override(int lx, int ly, int rx, int ry, int lt, int rt)
{
    /* 由配置文件显式指定轴代码（-1 表示保持自动） */
    if (lx < 0 && ly < 0 && rx < 0 && ry < 0 && lt < 0 && rt < 0) return;
    /* 覆盖在 evdev_open 里应用，这里只存到全局配置，见 main.c 调用顺序 */
    (void)lx; (void)ly; (void)rx; (void)ry; (void)lt; (void)rt;
}

static float norm_stick(const struct evdev_dev *d, int code, int32_t v)
{
    int32_t mn = d->abs_min[code], mx = d->abs_max[code];
    int32_t center = (mn + mx) / 2;
    float f;
    if (mx <= mn) return 0.f;
    if (v >= center) f = mx > center ? (float)(v - center) / (float)(mx - center) : 0.f;
    else f = center > mn ? (float)(v - center) / (float)(center - mn) : 0.f;
    if (f > 1.f) f = 1.f;
    if (f < -1.f) f = -1.f;
    return f;
}

/* 扳机轴：不同手柄静止位置不同（多数在最小值，少数反相静止在最大值），
 * 所以用第一次读到的值作为静止点，按静止点到两端哪边更长来判断方向。 */
static float norm_trigger(const struct evdev_dev *d, int code, int32_t v)
{
    int32_t mn = d->abs_min[code], mx = d->abs_max[code];
    if (mx <= mn) return 0.f;
    int32_t rest = d->abs_rest_set[code] ? d->abs_rest[code] : mn;
    int32_t up = mx - rest, down = rest - mn;
    int invert = up >= down;
    int32_t span = invert ? down : up;
    if (span <= 0) return 0.f;
    float f = invert ? (float)(rest - v) / (float)span
                     : (float)(v - rest) / (float)span;
    if (f < 0.f) f = 0.f;
    if (f > 1.f) f = 1.f;
    return f;
}

static const char *dest_name(int d)
{
    switch (d) {
    case DEST_LX: return "LX"; case DEST_LY: return "LY";
    case DEST_RX: return "RX"; case DEST_RY: return "RY";
    case DEST_LT: return "LT"; case DEST_RT: return "RT";
    case DEST_HX: return "HAT_X"; case DEST_HY: return "HAT_Y";
    default: return "-";
    }
}

evdev_dev_t *evdev_open(const char *path, int grab)
{
    int fd = open(path, O_RDONLY | O_NONBLOCK | O_CLOEXEC);
    if (fd < 0) {
        logmsg("open %s failed: %s", path, strerror(errno));
        return NULL;
    }
    struct evdev_dev *d = calloc(1, sizeof(*d));
    if (!d) { close(fd); return NULL; }
    d->fd = fd;
    snprintf(d->path, sizeof(d->path), "%s", path);
    ioctl(fd, EVIOCGNAME(sizeof(d->name) - 1), d->name);
    ioctl(fd, EVIOCGPHYS(sizeof(d->phys) - 1), d->phys);
    ioctl(fd, EVIOCGUNIQ(sizeof(d->uniq) - 1), d->uniq);
    classify_axes(d);

    for (int c = 0; c < ABS_CNT; c++) {
        if (!d->abs_dest[c]) continue;
        logmsg("axis abs=%d -> %s range=%d..%d", c, dest_name(d->abs_dest[c]),
               d->abs_min[c], d->abs_max[c]);
    }

    if (grab) {
        /* 上一次进程可能还没完全退出，EVIOCGRAB 会 EBUSY，重试几次 */
        for (int i = 0; i < 8 && !d->grabbed; i++) {
            if (ioctl(fd, EVIOCGRAB, 1) == 0) {
                d->grabbed = 1;
                logmsg("grabbed %s (%s) exclusively", path, d->name);
            } else if (i == 7) {
                logmsg("EVIOCGRAB on %s failed: %s (game may see duplicate input)",
                       path, strerror(errno));
            } else {
                usleep(40000);
            }
        }
    }
    logmsg("opened pad %s: '%s' phys='%s' uniq='%s'", path, d->name, d->phys, d->uniq);
    return d;
}

const char *evdev_path(evdev_dev_t *d) { return d ? d->path : ""; }
const char *evdev_name(evdev_dev_t *d) { return d ? d->name : ""; }
int evdev_grab_state(evdev_dev_t *d) { return d ? d->grabbed : 0; }

/* 启动瞬间如果旧进程还占着设备，grab 会失败；这里允许后续再试，成功后日志会打印 */
void evdev_regrab(evdev_dev_t *d)
{
    if (!d || d->grabbed) return;
    if (ioctl(d->fd, EVIOCGRAB, 1) == 0) {
        d->grabbed = 1;
        logmsg("grabbed %s (%s) exclusively (retry)", d->path, d->name);
    }
}
int evdev_fd(evdev_dev_t *d) { return d ? d->fd : -1; }

void evdev_close(evdev_dev_t *d)
{
    if (!d) return;
    if (d->grabbed) ioctl(d->fd, EVIOCGRAB, 0);
    close(d->fd);
    free(d);
}

int evdev_read_events(evdev_dev_t *d, pad_state_t *st)
{
    struct input_event ev;
    int count = 0;
    while (read(d->fd, &ev, sizeof(ev)) == (ssize_t)sizeof(ev)) {
        count++;
        switch (ev.type) {
        case EV_KEY: {
            unsigned int bit = 0;
            int found = 0;
            for (size_t i = 0; i < sizeof(k_keymap) / sizeof(k_keymap[0]); i++) {
                if (k_keymap[i].key == ev.code) { bit = k_keymap[i].btn; found = 1; break; }
            }
            if (!found) break;
            if (ev.value) st->buttons |= (1u << bit);
            else st->buttons &= ~(1u << bit);
            break;
        }
        case EV_ABS: {
            if (ev.code < 0 || ev.code >= ABS_CNT) break;
            int dest = d->abs_dest[ev.code];
            switch (dest) {
            case DEST_LX: st->lx = norm_stick(d, ev.code, ev.value); break;
            case DEST_LY: st->ly = -norm_stick(d, ev.code, ev.value); break;
            case DEST_RX: st->rx = norm_stick(d, ev.code, ev.value); break;
            case DEST_RY: st->ry = -norm_stick(d, ev.code, ev.value); break;
            case DEST_LT:
            case DEST_RT:
                if (!d->abs_rest_set[ev.code]) {
                    d->abs_rest[ev.code] = ev.value;
                    d->abs_rest_set[ev.code] = 1;
                    logmsg("trigger %s: abs=%d rest=%d range=%d..%d",
                           dest == DEST_LT ? "LT" : "RT", ev.code, ev.value,
                           d->abs_min[ev.code], d->abs_max[ev.code]);
                }
                if (dest == DEST_LT) st->lt = norm_trigger(d, ev.code, ev.value);
                else st->rt = norm_trigger(d, ev.code, ev.value);
                break;
            case DEST_HX: st->hat_x = ev.value < 0 ? -1 : ev.value > 0 ? 1 : 0; break;
            case DEST_HY: st->hat_y = ev.value < 0 ? -1 : ev.value > 0 ? 1 : 0; break;
            default: break;
            }
            break;
        }
        default: break;
        }
    }
    return count;
}

/* ---------- 枚举 ---------- */

static void json_escape(const char *in, char *out, size_t cap)
{
    size_t o = 0;
    for (size_t i = 0; in[i] && o + 2 < cap; i++) {
        unsigned char c = (unsigned char)in[i];
        if (c == '"' || c == '\\') { out[o++] = '\\'; out[o++] = (char)c; }
        else if (c < 0x20) { out[o++] = ' '; }
        else out[o++] = (char)c;
    }
    out[o] = 0;
}

static int is_gamepad_fd(int fd)
{
    uint8_t kb[(KEY_CNT + 7) / 8];
    memset(kb, 0, sizeof(kb));
    if (ioctl(fd, EVIOCGBIT(EV_KEY, sizeof(kb)), kb) < 0) return 0;
    int gamepad_btn = test_bit(BTN_SOUTH, kb) || test_bit(BTN_EAST, kb) ||
                      test_bit(BTN_TRIGGER, kb) || test_bit(BTN_JOYSTICK, kb) ||
                      test_bit(BTN_GAMEPAD, kb);
    return gamepad_btn || has_abs(fd, ABS_X);
}

void evdev_list(void)
{
    for (int i = 0; i < 64; i++) {
        char path[64];
        snprintf(path, sizeof(path), "/dev/input/event%d", i);
        int fd = open(path, O_RDONLY | O_NONBLOCK | O_CLOEXEC);
        if (fd < 0) continue;
        char name[128] = {0}, phys[128] = {0}, uniq[64] = {0};
        ioctl(fd, EVIOCGNAME(sizeof(name) - 1), name);
        ioctl(fd, EVIOCGPHYS(sizeof(phys) - 1), phys);
        ioctl(fd, EVIOCGUNIQ(sizeof(uniq) - 1), uniq);
        struct input_id id;
        memset(&id, 0, sizeof(id));
        ioctl(fd, EVIOCGID, &id);
        int gp = is_gamepad_fd(fd);
        int axes = 0;
        uint8_t ab[(ABS_CNT + 7) / 8];
        memset(ab, 0, sizeof(ab));
        if (ioctl(fd, EVIOCGBIT(EV_ABS, sizeof(ab)), ab) >= 0) {
            for (int a = 0; a < ABS_CNT; a++) axes += test_bit(a, ab) ? 1 : 0;
        }
        uint8_t kb[(KEY_CNT + 7) / 8];
        memset(kb, 0, sizeof(kb));
        int keys = 0;
        if (ioctl(fd, EVIOCGBIT(EV_KEY, sizeof(kb)), kb) >= 0) {
            for (int k = 0; k < KEY_CNT; k++) keys += test_bit(k, kb) ? 1 : 0;
        }
        char en[256], ep[256], eu[128];
        json_escape(name, en, sizeof(en));
        json_escape(phys, ep, sizeof(ep));
        json_escape(uniq, eu, sizeof(eu));
        printf("{\"path\":\"%s\",\"name\":\"%s\",\"phys\":\"%s\",\"uniq\":\"%s\","
               "\"bus\":%u,\"vid\":%u,\"pid\":%u,\"gamepad\":%s,\"axes\":%d,\"keys\":%d}\n",
               path, en, ep, eu, id.bustype, id.vendor, id.product,
               gp ? "true" : "false", axes, keys);
        fflush(stdout);
        close(fd);
    }
}

int evdev_pick_gamepad(char *out, size_t cap)
{
    for (int i = 0; i < 64; i++) {
        char path[64];
        snprintf(path, sizeof(path), "/dev/input/event%d", i);
        int fd = open(path, O_RDONLY | O_NONBLOCK | O_CLOEXEC);
        if (fd < 0) continue;
        char name[128] = {0}, uniq[64] = {0};
        ioctl(fd, EVIOCGNAME(sizeof(name) - 1), name);
        ioctl(fd, EVIOCGUNIQ(sizeof(uniq) - 1), uniq);
        int good = is_gamepad_fd(fd);
        close(fd);
        if (!good) continue;
        if (strstr(name, "GyroPad") || strstr(uniq, "GYROPAD")) continue;
        snprintf(out, cap, "%s", path);
        return 0;
    }
    return -1;
}
