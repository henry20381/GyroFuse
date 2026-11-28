#include "padgyro.h"
#include <stdio.h>
#include <string.h>
#include <math.h>
#include <assert.h>

config_t g_cfg;
void logmsg(const char *fmt, ...) { (void)fmt; }

/* 简易 HID 描述符解析：统计每个 report id 的输入位数 */
static void desc_report_sizes(const uint8_t *d, size_t n, int *out, int maxid) {
    int i = 0, rsize = 0, rcount = 0, rid = 0;
    memset(out, 0, sizeof(int) * (maxid + 1));
    while (i < n) {
        uint8_t b = d[i];
        if (b == 0xFE) { i += 3; continue; }
        uint8_t size = b & 3; if (size == 3) size = 4;
        uint8_t type = (b >> 2) & 3;
        uint8_t tag = (b >> 4) & 0xF;
        int val = 0;
        for (int k = 0; k < size; k++) val |= d[i + 1 + k] << (8 * k);
        if (type == 1) { /* global */
            if (tag == 7) rsize = val;
            else if (tag == 9) rcount = val;
            else if (tag == 8) rid = val;
        } else if (type == 0) { /* main */
            if (tag == 8) { /* input */
                if (rid <= maxid) out[rid] += rsize * rcount;
            }
        }
        i += 1 + size;
    }
}

static void put_btn(pad_state_t *st, int b) { st->buttons |= 1u << b; }

int main(void) {
    int fails = 0;
    int sizes[256];
    const uint8_t *desc; size_t len; uint16_t bus, vid, pid, ver; const char *name; int rs;
    int expect_data[3] = {13, 48, 63};
    int kinds[3] = {UK_GENERIC, UK_SWITCH, UK_DS4};
    for (int k = 0; k < 3; k++) {
        assert(profile_desc(kinds[k], &desc, &len, &bus, &vid, &pid, &ver, &name, &rs) == 0);
        desc_report_sizes(desc, len, sizes, 255);
        int rid = kinds[k] == UK_GENERIC ? 1 : kinds[k] == UK_SWITCH ? 0x30 : 1;
        int bits = sizes[rid];
        printf("%-8s desc=%zu bytes report_id=0x%02X bits=%d bytes=%d (expect %d) name='%s'\n",
               kinds[k]==UK_GENERIC?"generic":kinds[k]==UK_SWITCH?"switch":"ds4",
               len, rid, bits, bits/8, expect_data[k], name);
        if (bits / 8 != expect_data[k]) { printf("  !! 描述符长度不符 got=%d\n", bits/8); fails++; }
    }

    pad_state_t st; memset(&st, 0, sizeof(st));
    g_cfg.hat_as_dpad = 1;   /* 与 App 实际生成的配置一致 */
    st.lx = 0; st.ly = 0; st.rx = 0; st.ry = 0;
    st.lt = 0; st.rt = 0; st.hat_x = 0; st.hat_y = 0;
    uint8_t rep[128]; gyro_sample_t imu[3]; memset(imu, 0, sizeof(imu));

    /* 通用：中心值应为 0 */
    int rl = profile_build(UK_GENERIC, &st, imu, 0, rep, sizeof(rep));
    printf("generic report len=%d id=%d lx=%d ly=%d hat=%d\n", rl, rep[0],
           (int16_t)(rep[3] | (rep[4] << 8)), (int16_t)(rep[5] | (rep[6] << 8)), rep[13] & 0xF);
    if (rl != 14 || rep[13] != 0xF8) { printf("  !! 通用报文异常 rl=%d hat=%d\n", rl, rep[13]); fails++; }

    /* 通用：满左+上，A 键 */
    st.lx = 1; st.ly = 1; put_btn(&st, PB_SOUTH);
    rl = profile_build(UK_GENERIC, &st, imu, 0, rep, sizeof(rep));
    printf("generic full: X=%d Y=%d btn=%04X\n",
           (int16_t)(rep[3] | (rep[4] << 8)), (int16_t)(rep[5] | (rep[6] << 8)),
           (unsigned)(rep[1] | (rep[2] << 8)));
    if ((int16_t)(rep[3] | (rep[4] << 8)) != 32767) { printf("  !! X 满值错误\n"); fails++; }
    if ((int16_t)(rep[5] | (rep[6] << 8)) != -32767) { printf("  !! Y 方向错误\n"); fails++; }

    /* 通用：按键位置映射 */
    memset(&st, 0, sizeof(st));
    put_btn(&st, PB_NORTH); put_btn(&st, PB_L2); put_btn(&st, PB_R3);
    profile_build(UK_GENERIC, &st, imu, 0, rep, sizeof(rep));
    unsigned btns = (unsigned)(rep[1] | (rep[2] << 8));
    printf("generic buttons: 0x%04X (expect bit3|bit8|bit14 = 0x%04X)\n",
           btns, (1u<<3)|(1u<<8)|(1u<<14));
    if (btns != ((1u<<3)|(1u<<8)|(1u<<14))) { printf("  !! 通用按键映射错误\n"); fails++; }

    /* 十字键：不管是 HAT 还是 BTN_DPAD_*，都只能体现在 HAT 字段，
     * 绝不能多出按钮位（否则手机上会变成“方向 + 确认/其它键”双触发） */
    memset(&st, 0, sizeof(st));
    st.hat_y = -1;
    profile_build(UK_GENERIC, &st, imu, 0, rep, sizeof(rep));
    printf("generic hat-up: hat=%d btn=%04X\n", rep[13] & 0xF,
           (unsigned)(rep[1] | (rep[2] << 8)));
    if ((rep[13] & 0xF) != 0 || rep[1] != 0 || rep[2] != 0) {
        printf("  !! 方向键串到按钮位\n"); fails++;
    }

    memset(&st, 0, sizeof(st));
    put_btn(&st, PB_DD);
    profile_build(UK_GENERIC, &st, imu, 0, rep, sizeof(rep));
    printf("generic btn-dpad-down: hat=%d btn=%04X\n", rep[13] & 0xF,
           (unsigned)(rep[1] | (rep[2] << 8)));
    if ((rep[13] & 0xF) != 4 || rep[1] != 0 || rep[2] != 0) {
        printf("  !! BTN_DPAD 没有折算成 HAT\n"); fails++;
    }

    memset(&st, 0, sizeof(st));
    st.hat_y = 1;
    profile_build(UK_DS4, &st, imu, 0, rep, sizeof(rep));
    printf("ds4 hat-down: hat=%d\n", rep[5] & 0xF);
    if ((rep[5] & 0xF) != 4) { printf("  !! DS4 方向键错误\n"); fails++; }

    /* 通用：扳机字节（GAS/BRAKE），静止必须为 0 */
    memset(&st, 0, sizeof(st));
    st.lt = 0.f; st.rt = 0.f;
    profile_build(UK_GENERIC, &st, imu, 0, rep, sizeof(rep));
    printf("generic triggers idle: L2=%d R2=%d (expect 0 0)\n", rep[11], rep[12]);
    if (rep[11] != 0 || rep[12] != 0) { printf("  !! 扳机静止值不为 0\n"); fails++; }
    st.lt = 1.f; st.rt = 0.5f;
    profile_build(UK_GENERIC, &st, imu, 0, rep, sizeof(rep));
    printf("generic triggers full: L2=%d R2=%d (expect 255 128)\n", rep[11], rep[12]);
    if (rep[11] != 255 || rep[12] != 128) { printf("  !! 扳机映射错误\n"); fails++; }

    /* Switch 报文 */
    st.lx = 0; st.ly = 0; st.buttons = 0; put_btn(&st, PB_SOUTH); put_btn(&st, PB_EAST);
    rl = profile_build(UK_SWITCH, &st, imu, 0, rep, sizeof(rep));
    printf("switch len=%d id=0x%02X timer=%d bat=0x%02X buttons=%02X%02X%02X\n",
           rl, rep[0], rep[1], rep[2], rep[5], rep[4], rep[3]);
    if (rl != 49 || rep[0] != 0x30) { printf("  !! Switch 报文异常\n"); fails++; }
    if ((rep[3] & 0x0C) != 0x0C) { printf("  !! A/B 位错误 %02X\n", rep[3]); fails++; }
    /* 摇杆中心 12bit = 2048 */
    int lx12 = (rep[6] | ((rep[7] & 0x0F) << 8));
    int ly12 = ((rep[7] >> 4) | (rep[8] << 4));
    printf("  stick12=%d,%d\n", lx12, ly12);
    if (lx12 != 2048 || ly12 != 2048) { printf("  !! 摇杆中心错误 %d %d\n", lx12, ly12); fails++; }

    /* Switch 子命令回复 */
    uint8_t out1[64]; memset(out1, 0, sizeof(out1));
    out1[0] = 0x01; out1[10] = 0x02; /* 设备信息 */
    int n = profile_handle_output(UK_SWITCH, out1, 11, &st, rep, sizeof(rep));
    printf("switch subcmd 0x02 -> len=%d id=0x%02X ack=0x%02X sub=0x%02X type=0x%02X\n",
           n, n>0?rep[0]:0, n>0?rep[13]:0, n>0?rep[14]:0, n>0?rep[17]:0);
    if (n != 49 || rep[0] != 0x21 || rep[13] != 0x80 || rep[14] != 0x02 || rep[17] != 0x03) { printf("  !! subcmd 0x02 异常 n=%d id=%02X ack=%02X sub=%02X type=%02X\n",n,rep[0],rep[13],rep[14],rep[17]); fails++; }

    memset(out1, 0, sizeof(out1)); out1[0] = 0x01; out1[10] = 0x10;
    out1[11] = 0x3D; out1[12] = 0x60; out1[13] = 0; out1[14] = 0; out1[15] = 9; /* 左摇杆校准 */
    n = profile_handle_output(UK_SWITCH, out1, 16, &st, rep, sizeof(rep));
    printf("switch SPI 0x603D -> len=%d ack=0x%02X echo=%02X%02X data0..2=%02X %02X %02X\n",
           n, rep[13], rep[15], rep[16], rep[20], rep[21], rep[22]);
    if (n != 49 || rep[13] != 0x80) { printf("  !! SPI 回复异常 n=%d ack=%02X\n", n, rep[13]); fails++; }

    memset(out1, 0, sizeof(out1)); out1[0] = 0x01; out1[10] = 0x99;
    n = profile_handle_output(UK_SWITCH, out1, 11, &st, rep, sizeof(rep));
    printf("switch unknown subcmd -> ack=0x%02X (expect 0x00)\n", rep[13]);
    if (rep[13] != 0x00) fails++;

    /* DS4 */
    memset(&st, 0, sizeof(st)); st.lt = 1.f; put_btn(&st, PB_NORTH);
    rl = profile_build(UK_DS4, &st, imu, 0, rep, sizeof(rep));
    printf("ds4 len=%d id=0x%02X x=%d y=%d L2=%d btn0=%02X btn1=%02X\n",
           rl, rep[0], rep[1], rep[2], rep[8], rep[5], rep[6]);
    if (rl != 64 || rep[0] != 0x01) { printf("  !! DS4 报文长度异常\n"); fails++; }
    if ((rep[5] & 0xF0) != 0x80 || rep[6] != 0x04) { printf("  !! DS4 按键位错误\n"); fails++; }

    uint8_t fr[64];
    int l2 = profile_handle_get_report(UK_DS4, 0x02, 3, fr, sizeof(fr));
    int l3 = profile_handle_get_report(UK_DS4, 0xA3, 3, fr, sizeof(fr));
    int l4 = profile_handle_get_report(UK_DS4, 0x12, 3, fr, sizeof(fr));
    printf("ds4 feature reports: 0x02=%d 0xA3=%d 0x12=%d\n", l2, l3, l4);
    if (l2 != 37 || l3 != 49 || l4 != 16) { printf("  !! DS4 feature 长度异常\n"); fails++; }

    /* 判定 */
    if (fails) { printf("\nFAILED: %d 项\n", fails); return 1; }
    printf("\nALL OK\n");
    return 0;
}
