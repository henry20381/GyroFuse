#include "padgyro.h"

#include <math.h>
#include <string.h>

/* ============================ 描述符 ============================ */

/* 通用手柄：16 按键 / 左摇杆 X,Y / 右摇杆 Z,Rz / 扳机 GAS,BRAKE / 十字键
 *
 * 关键：扳机必须用 HID Simulation 页的 0xC4(GAS)/0xC5(BRAKE)，
 * 内核会映射成 ABS_GAS/ABS_BRAKE，Android 再映射成 AXIS_GAS/AXIS_BRAKE（单极、静止在最小值）。
 * 如果用 Rx/Ry 声明扳机，Android 会把它们当成"居中轴"，静止值 0 就等于摇杆推到底，
 * 游戏会以为右摇杆一直按着 —— 画面就会一直转。 */
static const uint8_t desc_generic[] = {
    0x05, 0x01, 0x09, 0x05, 0xA1, 0x01,
    0x85, 0x01,
    0x05, 0x09, 0x19, 0x01, 0x29, 0x10, 0x15, 0x00, 0x25, 0x01,
    0x75, 0x01, 0x95, 0x10, 0x81, 0x02,
    0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x09, 0x32, 0x09, 0x35,
    0x16, 0x00, 0x80, 0x26, 0xFF, 0x7F, 0x75, 0x10, 0x95, 0x04, 0x81, 0x02,
    0x05, 0x02, 0x09, 0xC4, 0x09, 0xC5,
    0x15, 0x00, 0x26, 0xFF, 0x00, 0x75, 0x08, 0x95, 0x02, 0x81, 0x02,
    0x05, 0x01, 0x09, 0x39, 0x15, 0x00, 0x25, 0x07, 0x35, 0x00, 0x46, 0x3B, 0x01,
    0x65, 0x14, 0x75, 0x04, 0x95, 0x01, 0x81, 0x42,
    0x65, 0x00, 0x75, 0x04, 0x95, 0x01, 0x81, 0x03,
    0xC0,
};

/* Switch Pro：报文 0x30，49 字节。声明 24 键 + 4 轴只是给没有
 * hid-nintendo 的内核做降级用；被 hid-nintendo 接管时它直接解析原始字节。 */
static const uint8_t desc_switch[] = {
    0x05, 0x01, 0x09, 0x05, 0xA1, 0x01,
    0x85, 0x30,
    0x05, 0x09, 0x19, 0x01, 0x29, 0x18, 0x15, 0x00, 0x25, 0x01,
    0x75, 0x01, 0x95, 0x18, 0x81, 0x02,
    0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x09, 0x32, 0x09, 0x35,
    0x15, 0x00, 0x26, 0xFF, 0x00, 0x75, 0x08, 0x95, 0x04, 0x81, 0x02,
    0x06, 0x00, 0xFF, 0x09, 0x00, 0x15, 0x00, 0x26, 0xFF, 0x00,
    0x75, 0x08, 0x95, 0x29, 0x81, 0x02,
    0xC0,
};

/* DualShock 4：报文 0x01，64 字节 */
static const uint8_t desc_ds4[] = {
    0x05, 0x01, 0x09, 0x05, 0xA1, 0x01,
    0x85, 0x01,
    0x09, 0x30, 0x09, 0x31, 0x09, 0x32, 0x09, 0x35,
    0x15, 0x00, 0x26, 0xFF, 0x00, 0x75, 0x08, 0x95, 0x04, 0x81, 0x02,
    0x05, 0x09, 0x19, 0x01, 0x29, 0x18, 0x15, 0x00, 0x25, 0x01,
    0x75, 0x01, 0x95, 0x18, 0x81, 0x02,
    0x05, 0x01, 0x09, 0x33, 0x09, 0x34, 0x15, 0x00, 0x26, 0xFF, 0x00,
    0x75, 0x08, 0x95, 0x02, 0x81, 0x02,
    0x06, 0x00, 0xFF, 0x09, 0x20, 0x15, 0x00, 0x26, 0xFF, 0x00,
    0x75, 0x08, 0x95, 0x36, 0x81, 0x02,
    0xC0,
};

int profile_desc(int kind, const uint8_t **desc, size_t *len,
                 uint16_t *bus, uint16_t *vid, uint16_t *pid, uint16_t *ver,
                 const char **name, int *report_size)
{
    switch (kind) {
    case UK_SWITCH:
        *desc = desc_switch; *len = sizeof(desc_switch);
        *bus = 0x05; /* BUS_BLUETOOTH，走 BT 分支可跳过 USB 握手 */
        *vid = 0x057E; *pid = 0x2009; *ver = 0x0001;
        *name = "Pro Controller"; *report_size = 49;
        return 0;
    case UK_DS4:
        *desc = desc_ds4; *len = sizeof(desc_ds4);
        *bus = 0x03; /* BUS_USB，USB 分支不做 CRC 校验 */
        *vid = 0x054C; *pid = 0x05C4; *ver = 0x0100;
        *name = "Wireless Controller"; *report_size = 64;
        return 0;
    case UK_GENERIC:
    default:
        *desc = desc_generic; *len = sizeof(desc_generic);
        *bus = 0x03; *vid = 0x1234; *pid = 0x5678; *ver = 0x0100;
        *name = "GyroPad Virtual Gamepad"; *report_size = 14;
        return 0;
    }
}

int profile_has_imu(int kind) { return kind == UK_SWITCH || kind == UK_DS4; }

/* ============================ 工具 ============================ */

static inline int16_t f2i16(float v, float scale)
{
    float x = v * scale;
    if (x > 32767.f) x = 32767.f;
    if (x < -32768.f) x = -32768.f;
    return (int16_t)x;
}

static inline uint8_t f2u8_center(float v)
{
    int x = (int)(128.f + v * 127.f);
    if (x < 0) x = 0;
    if (x > 255) x = 255;
    return (uint8_t)x;
}

static inline uint8_t f2u8(float v)
{
    int x = (int)(v * 255.f + 0.5f);
    if (x < 0) x = 0;
    if (x > 255) x = 255;
    return (uint8_t)x;
}

/* 12-bit 摇杆编码：0..4095，中心 2048 */
static uint16_t stick12(float v)
{
    int x = (int)lrintf(2048.f + v * 2047.f);
    if (x < 0) x = 0;
    if (x > 4095) x = 4095;
    return (uint16_t)x;
}

static int hat_nibble(int hx, int hy)
{
    if (hx == 0 && hy == -1) return 0;
    if (hx == 1 && hy == -1) return 1;
    if (hx == 1 && hy == 0) return 2;
    if (hx == 1 && hy == 1) return 3;
    if (hx == 0 && hy == 1) return 4;
    if (hx == -1 && hy == 1) return 5;
    if (hx == -1 && hy == 0) return 6;
    if (hx == -1 && hy == -1) return 7;
    return 8; /* 中心 */
}

static void put16(uint8_t *p, int v) { p[0] = v & 0xFF; p[1] = (v >> 8) & 0xFF; }

/* ============================ 通用手柄 ============================ */

/* 内部位 -> HID Button usage（1 起）。
 * hid-input 对 application=GamePad 的按钮会映射成 BTN_GAMEPAD + (usage-1)，
 * 正好是 BTN_SOUTH / BTN_EAST / BTN_C / BTN_NORTH / BTN_WEST / BTN_Z / BTN_TL ...
 * 所以这里不能按位直接塞，必须查表。 */
static const uint8_t generic_btn_map[PB_COUNT] = {
    1,  /* SOUTH -> BTN_SOUTH */
    2,  /* EAST  -> BTN_EAST  */
    4,  /* NORTH -> BTN_NORTH */
    5,  /* WEST  -> BTN_WEST  */
    7,  /* L1    -> BTN_TL    */
    8,  /* R1    -> BTN_TR    */
    9,  /* L2    -> BTN_TL2   */
    10, /* R2    -> BTN_TR2   */
    11, /* SELECT-> BTN_SELECT*/
    12, /* START -> BTN_START */
    13, /* MODE  -> BTN_MODE  */
    14, /* L3    -> BTN_THUMBL*/
    15, /* R3    -> BTN_THUMBR*/
    0, 0, 0, 0 /* 方向键走 HAT */
};

/* 十字键统一走 HID 的 HAT 字段。有些手柄把十字键报成 BTN_DPAD_* 按键，
 * hat_as_dpad=1 时把这些按键折算成 HAT 方向；HID 手柄布局里没有独立的
 * 十字键按钮位，绝对不能把它们塞进按钮位（那样会变成 L3/R3 等按键，
 * 手机上会表现为“方向键 + 确认/其它键”同时触发）。 */
static void effective_hat(const pad_state_t *st, int *hx, int *hy)
{
    *hx = st->hat_x;
    *hy = st->hat_y;
    if (!g_cfg.hat_as_dpad) return;
    if (*hx == 0) {
        if (st->buttons & (1u << PB_DL)) *hx = -1;
        else if (st->buttons & (1u << PB_DR)) *hx = 1;
    }
    if (*hy == 0) {
        if (st->buttons & (1u << PB_DU)) *hy = -1;
        else if (st->buttons & (1u << PB_DD)) *hy = 1;
    }
}

static int build_generic(const pad_state_t *st, uint8_t *out, size_t cap)
{
    (void)cap;
    memset(out, 0, 14);
    out[0] = 0x01;
    uint32_t b = 0;
    for (int i = 0; i < PB_COUNT; i++) {
        if ((st->buttons & (1u << i)) && generic_btn_map[i])
            b |= 1u << (generic_btn_map[i] - 1);
    }
    out[1] = b & 0xFF;
    out[2] = (b >> 8) & 0xFF;
    put16(out + 3, f2i16(st->lx, 32767.f));
    put16(out + 5, f2i16(-st->ly, 32767.f));
    put16(out + 7, f2i16(st->rx, 32767.f));
    put16(out + 9, f2i16(-st->ry, 32767.f));
    out[11] = f2u8(st->lt);
    out[12] = f2u8(st->rt);
    int hx, hy;
    effective_hat(st, &hx, &hy);
    out[13] = (uint8_t)(hat_nibble(hx, hy) | 0xF0);
    return 14;
}

/* ============================ DualShock 4 ============================ */

static int build_ds4(const pad_state_t *st, const gyro_sample_t *imu, int imu_n,
                     uint8_t *out, size_t cap, uint8_t *ts_counter)
{
    (void)cap; (void)imu_n;
    memset(out, 0, 64);
    out[0] = 0x01;
    out[1] = f2u8_center(st->lx);
    out[2] = f2u8_center(-st->ly);
    out[3] = f2u8_center(st->rx);
    out[4] = f2u8_center(-st->ry);

    uint8_t b0 = 0, b1 = 0, b2 = 0;
    if (st->buttons & (1u << PB_WEST))  b0 |= 0x10; /* square */
    if (st->buttons & (1u << PB_SOUTH)) b0 |= 0x20; /* cross */
    if (st->buttons & (1u << PB_EAST))  b0 |= 0x40; /* circle */
    if (st->buttons & (1u << PB_NORTH)) b0 |= 0x80; /* triangle */

    if (st->buttons & (1u << PB_L1)) b1 |= 0x01;
    if (st->buttons & (1u << PB_R1)) b1 |= 0x02;
    if ((st->buttons & (1u << PB_L2)) || st->lt > 0.5f) b1 |= 0x04;
    if ((st->buttons & (1u << PB_R2)) || st->rt > 0.5f) b1 |= 0x08;
    if (st->buttons & (1u << PB_SELECT)) b1 |= 0x10;
    if (st->buttons & (1u << PB_START))  b1 |= 0x20;
    if (st->buttons & (1u << PB_L3)) b1 |= 0x40;
    if (st->buttons & (1u << PB_R3)) b1 |= 0x80;

    if (st->buttons & (1u << PB_MODE)) b2 |= 0x01;

    int hx, hy;
    effective_hat(st, &hx, &hy);
    b0 |= (uint8_t)(hat_nibble(hx, hy) & 0x0F);
    out[5] = b0;
    out[6] = b1;
    out[7] = b2;
    out[8] = f2u8(st->lt);
    out[9] = f2u8(st->rt);
    put16(out + 10, (*ts_counter)++);
    out[12] = 0;

    const gyro_sample_t *s = imu_n > 0 ? &imu[imu_n - 1] : NULL;
    for (int i = 0; i < 3; i++) {
        int16_t g = 0, a = 0;
        if (s) {
            float rad = (i == 0) ? s->gx : (i == 1) ? s->gy : s->gz;
            float acc = (i == 0) ? s->ax : (i == 1) ? s->ay : s->az;
            g = (int16_t)lrintf(rad * 57.2957795f * 1024.f); /* 1024 LSB/(deg/s) */
            a = (int16_t)lrintf(acc * 8192.f);               /* 8192 LSB/g */
        }
        put16(out + 13 + i * 2, g);
        put16(out + 19 + i * 2, a);
    }
    out[33] = 0; /* 触摸点数 */
    return 64;
}

static const uint8_t ds4_calib[37] = {
    0x02,
    0x00, 0x00, /* pitch bias */
    0x00, 0x00, /* yaw bias */
    0x00, 0x00, /* roll bias */
    0x00, 0x08, /* pitch plus +2048 */
    0x00, 0xF8, /* pitch minus -2048 */
    0x00, 0x08, /* yaw plus */
    0x00, 0xF8, /* yaw minus */
    0x00, 0x08, /* roll plus */
    0x00, 0xF8, /* roll minus */
    0x02, 0x00, /* speed plus */
    0x02, 0x00, /* speed minus */
    0x00, 0x20, /* acc x plus +8192 */
    0x00, 0xE0, /* acc x minus -8192 */
    0x00, 0x20, 0x00, 0xE0,
    0x00, 0x20, 0x00, 0xE0,
};

/* ============================ Switch Pro ============================ */

static uint32_t switch_buttons(const pad_state_t *st)
{
    uint32_t b = 0;
    if (st->buttons & (1u << PB_WEST))  b |= 1u << 0;  /* Y */
    if (st->buttons & (1u << PB_NORTH)) b |= 1u << 1;  /* X */
    if (st->buttons & (1u << PB_SOUTH)) b |= 1u << 2;  /* B */
    if (st->buttons & (1u << PB_EAST))  b |= 1u << 3;  /* A */
    if (st->buttons & (1u << PB_R1)) b |= 1u << 6;
    if (st->buttons & (1u << PB_R2)) b |= 1u << 7;
    if (st->buttons & (1u << PB_SELECT)) b |= 1u << 8;
    if (st->buttons & (1u << PB_START))  b |= 1u << 9;
    if (st->buttons & (1u << PB_R3)) b |= 1u << 10;
    if (st->buttons & (1u << PB_L3)) b |= 1u << 11;
    if (st->buttons & (1u << PB_MODE)) b |= 1u << 12;
    if (st->buttons & (1u << PB_L1)) b |= 1u << 22;
    if (st->buttons & (1u << PB_L2)) b |= 1u << 23;

    if (st->hat_y < 0 || (st->buttons & (1u << PB_DU))) b |= 1u << 17;
    if (st->hat_y > 0 || (st->buttons & (1u << PB_DD))) b |= 1u << 16;
    if (st->hat_x < 0 || (st->buttons & (1u << PB_DL))) b |= 1u << 19;
    if (st->hat_x > 0 || (st->buttons & (1u << PB_DR))) b |= 1u << 18;
    return b;
}

static void switch_stick(uint8_t *p, float x, float y)
{
    uint16_t sx = stick12(x), sy = stick12(-y);
    p[0] = sx & 0xFF;
    p[1] = ((sx >> 8) & 0x0F) | ((sy & 0x0F) << 4);
    p[2] = (sy >> 4) & 0xFF;
}

static void switch_header(uint8_t *out, const pad_state_t *st, uint8_t timer)
{
    out[0] = 0x30;
    out[1] = timer;
    out[2] = 0x8E; /* USB 供电 + 满电 */
    uint32_t b = switch_buttons(st);
    out[3] = b & 0xFF;
    out[4] = (b >> 8) & 0xFF;
    out[5] = (b >> 16) & 0xFF;
    switch_stick(out + 6, st->lx, st->ly);
    switch_stick(out + 9, st->rx, st->ry);
    out[12] = 0;
}

static int build_switch(const pad_state_t *st, const gyro_sample_t *imu, int imu_n,
                        uint8_t *out, size_t cap, uint8_t *timer)
{
    (void)cap;
    memset(out, 0, 49);
    switch_header(out, st, (*timer)++);
    /* 3 帧 IMU，每帧 12 字节：accel xyz + gyro xyz */
    for (int k = 0; k < 3; k++) {
        const gyro_sample_t *s = NULL;
        if (imu_n > 0) {
            int idx = imu_n - 3 + k;
            if (idx < 0) idx = 0;
            if (idx >= imu_n) idx = imu_n - 1;
            s = &imu[idx];
        }
        uint8_t *p = out + 13 + k * 12;
        if (s) {
            put16(p + 0, (int)lrintf(s->ax * 4096.f));
            put16(p + 2, (int)lrintf(s->ay * 4096.f));
            put16(p + 4, (int)lrintf(s->az * 4096.f));
            /* gyro 单位 14.247 LSB/(deg/s) */
            put16(p + 6, (int)lrintf(s->gx * 57.2957795f * 14.247f));
            put16(p + 8, (int)lrintf(s->gy * 57.2957795f * 14.247f));
            put16(p + 10, (int)lrintf(s->gz * 57.2957795f * 14.247f));
        }
    }
    return 49;
}

/* 6 个 12-bit 值打包成 9 字节 */
static void pack12(uint8_t *b, int v0, int v1, int v2, int v3, int v4, int v5)
{
    b[0] = v0 & 0xFF;
    b[1] = ((v0 >> 8) & 0x0F) | ((v1 & 0x0F) << 4);
    b[2] = (v1 >> 4) & 0xFF;
    b[3] = v2 & 0xFF;
    b[4] = ((v2 >> 8) & 0x0F) | ((v3 & 0x0F) << 4);
    b[5] = (v3 >> 4) & 0xFF;
    b[6] = v4 & 0xFF;
    b[7] = ((v4 >> 8) & 0x0F) | ((v5 & 0x0F) << 4);
    b[8] = (v5 >> 4) & 0xFF;
}

/* 回复一个 Switch 子命令。返回报文长度（49），0 表示不回复 */
static int switch_subcmd_reply(const uint8_t *req, size_t len,
                               const pad_state_t *st, uint8_t *out, size_t cap,
                               uint8_t *timer)
{
    (void)cap;
    if (len < 11) return 0;
    uint8_t sub = req[10];
    const uint8_t *data = req + 11;
    size_t dlen = len - 11;

    uint8_t payload[64];
    int plen = 0;
    int ack = 1;

    switch (sub) {
    case 0x02: { /* 设备信息 */
        payload[0] = 0x03; payload[1] = 0x00; /* 固件版本 */
        payload[2] = 0x03;                    /* 0x03 = Pro Controller */
        payload[3] = 0x02;
        static const uint8_t mac[6] = { 0x02, 0x47, 0x59, 0x52, 0x4F, 0x01 };
        memcpy(payload + 4, mac, 6);
        payload[10] = 0x01; payload[11] = 0x01;
        plen = 12;
        break;
    }
    case 0x03: /* 输入报文模式 */
        ack = (dlen >= 1 && data[0] == 0x30) ? 1 : 1;
        plen = 0;
        break;
    case 0x40: /* 启用 IMU */
    case 0x48: /* 启用震动 */
    case 0x01: /* 蓝牙配对 */
    case 0x08: /* 休眠 */
    case 0x04: /* 扳机计时 */
    case 0x11:
        plen = 0;
        break;
    case 0x30: /* 玩家灯 */
        payload[0] = 0x01;
        plen = 1;
        break;
    case 0x38: /* Home 灯 */
        payload[0] = 0x00;
        plen = 1;
        break;
    case 0x10: { /* SPI 读 */
        if (dlen < 5) { ack = 0; break; }
        uint32_t addr = data[0] | (data[1] << 8) | (data[2] << 16) | ((uint32_t)data[3] << 24);
        uint8_t rlen = data[4];
        memcpy(payload, data, 5);
        plen = 5;
        uint8_t tmp[64];
        memset(tmp, 0, sizeof(tmp));
        int n = 0;
        if (addr == 0x603D && rlen <= 9) { /* 左摇杆工厂校准 */
            pack12(tmp, 2047, 2047, 2048, 2048, 2048, 2048);
            n = 9;
        } else if (addr == 0x6046 && rlen <= 9) { /* 右摇杆工厂校准 */
            pack12(tmp, 2048, 2048, 2048, 2048, 2047, 2047);
            n = 9;
        } else if (addr == 0x6020 && rlen <= 24) { /* IMU 工厂校准 */
            /* accel offset 0，scale 16384；gyro offset 0，scale 13371 */
            put16(tmp + 0, 0); put16(tmp + 2, 0); put16(tmp + 4, 0);
            put16(tmp + 6, 16384); put16(tmp + 8, 16384); put16(tmp + 10, 16384);
            put16(tmp + 12, 0); put16(tmp + 14, 0); put16(tmp + 16, 0);
            put16(tmp + 18, 13371); put16(tmp + 20, 13371); put16(tmp + 22, 13371);
            n = 24;
        } else if ((addr == 0x8010 || addr == 0x801B || addr == 0x8026) && rlen <= 2) {
            n = 2; /* 无用户校准魔数 */
        } else {
            ack = 0;
            break;
        }
        int copy = n < rlen ? n : rlen;
        memcpy(payload + 5, tmp, (size_t)copy);
        plen = 5 + copy;
        break;
    }
    default:
        ack = 0;
        break;
    }

    memset(out, 0, 49);
    switch_header(out, st, (*timer)++);
    out[0] = 0x21; /* 子命令回复报文，不是 0x30 */
    out[13] = ack ? 0x80 : 0x00;
    out[14] = sub;
    if (plen > 0) {
        int max = 49 - 15;
        memcpy(out + 15, payload, (size_t)(plen > max ? max : plen));
    }
    return 49;
}

/* ============================ 对外接口 ============================ */

int profile_build(int kind, const pad_state_t *st,
                  const gyro_sample_t *imu, int imu_n,
                  uint8_t *out, size_t cap)
{
    static uint8_t timer = 0;
    static uint8_t ds4_ts = 0;
    switch (kind) {
    case UK_SWITCH: return build_switch(st, imu, imu_n, out, cap, &timer);
    case UK_DS4:    return build_ds4(st, imu, imu_n, out, cap, &ds4_ts);
    case UK_GENERIC:
    default:        return build_generic(st, out, cap);
    }
}

int profile_handle_output(int kind, const uint8_t *data, size_t len,
                          const pad_state_t *st, uint8_t *reply, size_t cap)
{
    static uint8_t switch_timer = 0;
    if (kind != UK_SWITCH || len < 11) return 0;
    uint8_t out_id = data[0];
    if (out_id == 0x01) { /* rumble + subcommand */
        return switch_subcmd_reply(data, len, st, reply, cap, &switch_timer);
    }
    return 0;
}

int profile_handle_get_report(int kind, uint8_t rnum, uint8_t rtype,
                              uint8_t *out, size_t cap)
{
    (void)rtype;
    if (kind == UK_DS4) {
        size_t n = 0;
        if (rnum == 0x02) { n = sizeof(ds4_calib); if (n > cap) return -1; memcpy(out, ds4_calib, n); return (int)n; }
        if (rnum == 0x12) { n = 16; if (n > cap) return -1; memset(out, 0, n); out[0] = 0x12;
            out[1]=0x02; out[2]=0x47; out[3]=0x59; out[4]=0x52; out[5]=0x4F; out[6]=0x01;
            return (int)n; }
        if (rnum == 0xA3) { n = 49; if (n > cap) return -1; memset(out, 0, n); out[0] = 0xA3;
            out[35] = 0x01; out[36] = 0x00; /* hw version */
            out[41] = 0x01; out[42] = 0x00; /* fw version */
            return (int)n; }
    }
    return -1;
}
