#include "padgyro.h"

#include <errno.h>
#include <fcntl.h>
#include <math.h>
#include <signal.h>
#include <stdarg.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <time.h>
#include <sys/epoll.h>
#include <sys/timerfd.h>

config_t g_cfg;
static volatile sig_atomic_t g_stop = 0;

static void on_signal(int sig) { (void)sig; g_stop = 1; }

/* ------------------------------ 日志 ------------------------------ */

static void logv(const char *lvl, const char *fmt, va_list ap)
{
    char buf[1024];
    int n = vsnprintf(buf, sizeof(buf), fmt, ap);
    if (n < 0) return;
    for (char *p = buf; *p; p++) if (*p == '\n' || *p == '\r') *p = ' ';
    printf("LOG %s %s\n", lvl, buf);
    fflush(stdout);
}

void logmsg(const char *fmt, ...)
{
    va_list ap; va_start(ap, fmt); logv("I", fmt, ap); va_end(ap);
}

static void logw(const char *fmt, ...)
{
    va_list ap; va_start(ap, fmt); logv("W", fmt, ap); va_end(ap);
}

uint64_t now_ns(void)
{
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (uint64_t)ts.tv_sec * 1000000000ull + (uint64_t)ts.tv_nsec;
}

double now_ms(void) { return (double)now_ns() / 1e6; }

/* ------------------------------ 配置 ------------------------------ */

static void cfg_defaults(void)
{
    memset(&g_cfg, 0, sizeof(g_cfg));
    g_cfg.kind = UK_SWITCH;
    g_cfg.grab = 1;
    g_cfg.rate_hz = 0;
    g_cfg.gyro_mode = GM_HOLD_L;
    g_cfg.gyro_out = GO_STICK;
    g_cfg.sens = 1.0f;
    g_cfg.sens_x = 1.0f;
    g_cfg.sens_y = 1.0f;
    g_cfg.max_rate_dps = 110.f;
    g_cfg.deadzone = 0.01f;
    g_cfg.expo = 1.0f;
    g_cfg.smooth = 0.05f;
    g_cfg.min_out = 0.f;
    g_cfg.yaw_axis = 0;
    g_cfg.pitch_axis = 1;
    g_cfg.invert_x = 0;
    g_cfg.invert_y = 0;
    g_cfg.swap_xy = 0;
    g_cfg.stick_override = 1;
    g_cfg.trigger_thresh = 350;
    g_cfg.home_action = 0;
    g_cfg.hat_as_dpad = 1;
    g_cfg.rumble = 1;
    snprintf(g_cfg.name, sizeof(g_cfg.name), "GyroPad");
    g_cfg.pad_path[0] = 0;
}

#define AXIS_AUTO 3

static int axis_from_str(const char *s)
{
    if (!s) return 0;
    if (!strcmp(s, "auto") || !strcmp(s, "AUTO")) return AXIS_AUTO;
    if (s[0] == 'x' || s[0] == 'X') return 0;
    if (s[0] == 'y' || s[0] == 'Y') return 1;
    if (s[0] == 'z' || s[0] == 'Z') return 2;
    return atoi(s);
}

static int g_curve_custom_flag = 0;

/* 解析 "0,0;0.25,0.4;..." 形式的自定义曲线 */
static void parse_curve_pts(const char *s)
{
    g_cfg.curve_n = 0;
    const char *p = s;
    while (*p && g_cfg.curve_n < 9) {
        char *e = NULL;
        float x = strtof(p, &e);
        if (e == p) break;
        p = e;
        while (*p == ' ' || *p == '\t') p++;
        if (*p != ',') break;
        p++;
        float y = strtof(p, &e);
        if (e == p) break;
        p = e;
        g_cfg.curve_px[g_cfg.curve_n] = x < 0 ? 0 : (x > 1 ? 1 : x);
        g_cfg.curve_py[g_cfg.curve_n] = y < 0 ? 0 : (y > 1 ? 1 : y);
        g_cfg.curve_n++;
        while (*p == ' ' || *p == '\t') p++;
        if (*p == ';') p++;
    }
    g_cfg.curve_custom = g_curve_custom_flag && g_cfg.curve_n >= 2;
}

static void set_curve_preset(const char *name)
{
    if (!strcmp(name, "custom")) {
        g_curve_custom_flag = 1;
    } else {
        g_curve_custom_flag = 0;
        if (!strcmp(name, "linear")) g_cfg.expo = 1.0f;
        else if (!strcmp(name, "steep")) g_cfg.expo = 0.6f;
        else if (!strcmp(name, "soft")) g_cfg.expo = 1.8f;
        /* "expo" / 其他：沿用 expo 数值 */
    }
    g_cfg.curve_custom = g_curve_custom_flag && g_cfg.curve_n >= 2;
}

static int load_config(const char *path)
{
    FILE *f = fopen(path, "r");
    if (!f) { logw("cannot open config %s: %s", path, strerror(errno)); return -1; }
    char line[512];
    while (fgets(line, sizeof(line), f)) {
        char *p = line;
        while (*p == ' ' || *p == '\t') p++;
        if (*p == '#' || *p == '\n' || *p == 0) continue;
        char *eq = strchr(p, '=');
        if (!eq) continue;
        *eq = 0;
        char *k = p, *v = eq + 1;
        char *nl = strpbrk(v, "\r\n");
        if (nl) *nl = 0;
        while (*k == ' ') k++;
        char *ke = k + strlen(k);
        while (ke > k && (ke[-1] == ' ' || ke[-1] == '\t')) *--ke = 0;

        if (!strcmp(k, "uhid_type")) {
            if (!strcmp(v, "switch")) g_cfg.kind = UK_SWITCH;
            else if (!strcmp(v, "ds4")) g_cfg.kind = UK_DS4;
            else g_cfg.kind = UK_GENERIC;
        } else if (!strcmp(k, "pad_path")) snprintf(g_cfg.pad_path, sizeof(g_cfg.pad_path), "%s", v);
        else if (!strcmp(k, "grab")) g_cfg.grab = atoi(v);
        else if (!strcmp(k, "rate_hz")) g_cfg.rate_hz = atoi(v);
        else if (!strcmp(k, "gyro_mode")) g_cfg.gyro_mode = atoi(v);
        else if (!strcmp(k, "gyro_output")) g_cfg.gyro_out = atoi(v);
        else if (!strcmp(k, "sens")) g_cfg.sens = (float)atof(v);
    else if (!strcmp(k, "sensx")) g_cfg.sens_x = (float)atof(v);
    else if (!strcmp(k, "sensy")) g_cfg.sens_y = (float)atof(v);
    else if (!strcmp(k, "curve")) set_curve_preset(v);
    else if (!strcmp(k, "pts")) { g_curve_custom_flag = 1; parse_curve_pts(v); }
        else if (!strcmp(k, "sens_x")) g_cfg.sens_x = (float)atof(v);
        else if (!strcmp(k, "sens_y")) g_cfg.sens_y = (float)atof(v);
        else if (!strcmp(k, "curve")) set_curve_preset(v);
        else if (!strcmp(k, "curve_pts")) parse_curve_pts(v);
        else if (!strcmp(k, "max_rate")) g_cfg.max_rate_dps = (float)atof(v);
        else if (!strcmp(k, "deadzone")) g_cfg.deadzone = (float)atof(v);
        else if (!strcmp(k, "expo")) g_cfg.expo = (float)atof(v);
        else if (!strcmp(k, "smooth")) g_cfg.smooth = (float)atof(v);
        else if (!strcmp(k, "min_out")) g_cfg.min_out = (float)atof(v);
        else if (!strcmp(k, "yaw_axis")) g_cfg.yaw_axis = axis_from_str(v);
        else if (!strcmp(k, "pitch_axis")) g_cfg.pitch_axis = axis_from_str(v);
        else if (!strcmp(k, "invert_x")) g_cfg.invert_x = atoi(v);
        else if (!strcmp(k, "invert_y")) g_cfg.invert_y = atoi(v);
        else if (!strcmp(k, "swap_xy")) g_cfg.swap_xy = atoi(v);
        else if (!strcmp(k, "stick_override")) g_cfg.stick_override = atoi(v);
        else if (!strcmp(k, "trigger_thresh")) g_cfg.trigger_thresh = atoi(v);
        else if (!strcmp(k, "home_action")) g_cfg.home_action = atoi(v);
        else if (!strcmp(k, "hat_as_dpad")) g_cfg.hat_as_dpad = atoi(v);
        else if (!strcmp(k, "debug")) g_cfg.debug = atoi(v);
        else if (!strcmp(k, "rumble")) g_cfg.rumble = atoi(v);
    }
    fclose(f);
    g_cfg.curve_custom = g_curve_custom_flag && g_cfg.curve_n >= 2;
    if (g_cfg.rate_hz <= 0)
        g_cfg.rate_hz = (g_cfg.kind == UK_SWITCH) ? 125 : 250;
    if (g_cfg.max_rate_dps < 20.f) g_cfg.max_rate_dps = 110.f;
    if (g_cfg.min_out < 0.f) g_cfg.min_out = 0.f;
    if (g_cfg.min_out > 0.9f) g_cfg.min_out = 0.9f;
    return 0;
}

static void apply_command(const char *s)
{
    if (!strcmp(s, "calibrate")) { /* 由主循环处理，见 calib_request */ }
    char k[64], v[64];
    if (sscanf(s, "%63[^=]=%63s", k, v) != 2) return;
    if (!strcmp(k, "mode")) g_cfg.gyro_mode = atoi(v);
    else if (!strcmp(k, "out")) g_cfg.gyro_out = atoi(v);
    else if (!strcmp(k, "sens")) g_cfg.sens = (float)atof(v);
    else if (!strcmp(k, "sensx")) g_cfg.sens_x = (float)atof(v);
    else if (!strcmp(k, "sensy")) g_cfg.sens_y = (float)atof(v);
    else if (!strcmp(k, "curve")) set_curve_preset(v);
    else if (!strcmp(k, "pts")) { g_curve_custom_flag = 1; parse_curve_pts(v); }
    else if (!strcmp(k, "max_rate")) g_cfg.max_rate_dps = (float)atof(v);
    else if (!strcmp(k, "dead")) g_cfg.deadzone = (float)atof(v);
    else if (!strcmp(k, "expo")) g_cfg.expo = (float)atof(v);
    else if (!strcmp(k, "smooth")) g_cfg.smooth = (float)atof(v);
    else if (!strcmp(k, "yaw")) g_cfg.yaw_axis = axis_from_str(v);
    else if (!strcmp(k, "pitch")) g_cfg.pitch_axis = axis_from_str(v);
    else if (!strcmp(k, "invx")) g_cfg.invert_x = atoi(v);
    else if (!strcmp(k, "invy")) g_cfg.invert_y = atoi(v);
    else if (!strcmp(k, "swap")) g_cfg.swap_xy = atoi(v);
    else if (!strcmp(k, "override")) g_cfg.stick_override = atoi(v);
    else if (!strcmp(k, "thresh")) g_cfg.trigger_thresh = atoi(v);
    else if (!strcmp(k, "home")) g_cfg.home_action = atoi(v);
}

/* ------------------------------ 陀螺仪 ------------------------------ */

#define GYRO_RING 8
typedef struct {
    gyro_sample_t ring[GYRO_RING];
    int n;
    float bias[3];
    int calib_collect;
    int calib_n;
    double calib_sum[3];
    float w;             /* 体感权重 0..1，用于平滑开启/关闭 */
    float sx, sy;        /* 平滑后的输出 */
    int gate_x, gate_y;  /* 最小输出的迟滞门限（min_out>0 时才用） */
    int toggle;
    int prev_l2, prev_r2;
    int active;
    uint64_t samples;
} gstate_t;

static gstate_t gs;

static float axis_of(const gyro_sample_t *s, int axis, int is_accel)
{
    if (is_accel) return axis == 0 ? s->ax : axis == 1 ? s->ay : s->az;
    return axis == 0 ? s->gx : axis == 1 ? s->gy : s->gz;
}

static float third_axis(int a, int b)
{
    for (int i = 0; i < 3; i++) if (i != a && i != b) return (float)i;
    return 2.f;
}

/* 用加速度计估计"世界上方"在设备坐标系里的方向，用于自动横竖屏轴映射 */
static float g_up[3];
static int g_up_valid = 0;

static void update_up(const gyro_sample_t *s)
{
    float ax = s->ax, ay = s->ay, az = s->az;
    float m = sqrtf(ax * ax + ay * ay + az * az);
    if (m < 0.3f) return;                  /* 自由落体/数据异常 */
    ax /= m; ay /= m; az /= m;
    if (!g_up_valid) {
        g_up[0] = ax; g_up[1] = ay; g_up[2] = az;
        g_up_valid = 1;
        return;
    }
    g_up[0] += (ax - g_up[0]) * 0.02f;
    g_up[1] += (ay - g_up[1]) * 0.02f;
    g_up[2] += (az - g_up[2]) * 0.02f;
    m = sqrtf(g_up[0] * g_up[0] + g_up[1] * g_up[1] + g_up[2] * g_up[2]);
    if (m > 0.001f) { g_up[0] /= m; g_up[1] /= m; g_up[2] /= m; }
}

static void push_gyro(const gyro_sample_t *s)
{
    update_up(s);
    gs.ring[gs.n % GYRO_RING] = *s;
    gs.n++;
    gs.samples++;

    if (gs.calib_collect) {
        gs.calib_sum[0] += s->gx; gs.calib_sum[1] += s->gy; gs.calib_sum[2] += s->gz;
        if (++gs.calib_n >= 200) {
            gs.bias[0] = (float)(gs.calib_sum[0] / gs.calib_n);
            gs.bias[1] = (float)(gs.calib_sum[1] / gs.calib_n);
            gs.bias[2] = (float)(gs.calib_sum[2] / gs.calib_n);
            gs.calib_collect = 0;
            printf("CAL bias=%.5f,%.5f,%.5f\n", gs.bias[0], gs.bias[1], gs.bias[2]);
            fflush(stdout);
        }
    }
}

static int l2_pressed(const pad_state_t *st)
{
    return st->lt * 1000.f >= g_cfg.trigger_thresh || (st->buttons & (1u << PB_L2));
}
static int r2_pressed(const pad_state_t *st)
{
    return st->rt * 1000.f >= g_cfg.trigger_thresh || (st->buttons & (1u << PB_R2));
}

static int gyro_active(const pad_state_t *st)
{
    int l2 = l2_pressed(st), r2 = r2_pressed(st);
    int act = 0;
    switch (g_cfg.gyro_mode) {
    case GM_ALWAYS: act = 1; break;
    case GM_HOLD_L: act = l2; break;
    case GM_HOLD_R: act = r2; break;
    case GM_TOGGLE_L:
        if (l2 && !gs.prev_l2) gs.toggle = !gs.toggle;
        act = gs.toggle; break;
    case GM_TOGGLE_R:
        if (r2 && !gs.prev_r2) gs.toggle = !gs.toggle;
        act = gs.toggle; break;
    default: act = 0; break;
    }
    gs.prev_l2 = l2;
    gs.prev_r2 = r2;
    return act;
}

static float curve_eval(float a)
{
    if (g_cfg.curve_custom && g_cfg.curve_n >= 2) {
        if (a <= g_cfg.curve_px[0]) return g_cfg.curve_py[0];
        for (int i = 1; i < g_cfg.curve_n; i++) {
            if (a <= g_cfg.curve_px[i]) {
                float dx = g_cfg.curve_px[i] - g_cfg.curve_px[i - 1];
                if (dx <= 0.0001f) return g_cfg.curve_py[i];
                float t = (a - g_cfg.curve_px[i - 1]) / dx;
                return g_cfg.curve_py[i - 1] + t * (g_cfg.curve_py[i] - g_cfg.curve_py[i - 1]);
            }
        }
        return g_cfg.curve_py[g_cfg.curve_n - 1];
    }
    if (g_cfg.expo > 0.01f && fabsf(g_cfg.expo - 1.f) > 0.001f)
        return powf(a, g_cfg.expo);
    return a;
}

/* 死区 → 曲线 → 限幅 →（可选）最小输出。
 * min_out=0 时行为与旧版完全一致；>0 时把输出抬到至少 min_out，
 * 用来跨过游戏自己的摇杆死区（BotW 那种慢速微调跟手的关键）。
 * 同时用一个进入/退出不同的门限做迟滞，避免手静止时噪声让镜头抖。 */
static float apply_curve(float v, float mult, int *gate)
{
    float dz = g_cfg.deadzone;
    float a = fabsf(v * mult);
    int use_min = g_cfg.min_out > 0.001f;

    if (use_min) {
        float off = dz * 0.6f;
        if (*gate) {
            if (a < off) { *gate = 0; return 0.f; }
        } else {
            if (a <= dz) return 0.f;
            *gate = 1;
        }
    } else {
        *gate = 0;
        if (a <= dz) return 0.f;
    }

    a = (a - dz) / (1.f - dz);
    if (a > 1.f) a = 1.f;
    a = curve_eval(a);
    if (a < 0.f) a = 0.f;
    if (a > 1.f) a = 1.f;

    if (use_min) {
        float m = g_cfg.min_out;
        if (m > 0.9f) m = 0.9f;
        a = m + (1.f - m) * a;
    }
    return v < 0 ? -a : a;
}

static void build_output(const pad_state_t *phys, pad_state_t *out,
                         gyro_sample_t *imu_out, int *imu_n, double dt)
{
    *out = *phys;
    *imu_n = 0;
    if (imu_out) {
        /* 最近 3 个样本供 Switch 使用 */
        int cnt = gs.n < 3 ? gs.n : 3;
        for (int i = 0; i < cnt; i++) {
            int idx = (gs.n - cnt + i) % GYRO_RING;
            imu_out[i] = gs.ring[idx];
        }
        *imu_n = cnt;
    }
    if (gs.n == 0) return;

    int act = gyro_active(phys);
    gs.active = act;
    float target_w = act ? 1.f : 0.f;
    float tau = act ? 0.045f : 0.06f;
    float a = dt > 0 ? (float)(1.0 - exp(-dt / tau)) : 1.f;
    gs.w += (target_w - gs.w) * a;
    if (gs.w < 0.001f) gs.w = 0.f;

    gyro_sample_t *s = &gs.ring[(gs.n - 1) % GYRO_RING];
    const float dps = 57.2957795f;

    float gxr = s->gx - gs.bias[0];
    float gyr = s->gy - gs.bias[1];
    float gzr = s->gz - gs.bias[2];

    float yaw_rad, pitch_rad;
    if (g_cfg.yaw_axis == AXIS_AUTO && g_up_valid) {
        /* 偏航 = 绕"世界上方"的角速度；俯仰 = 绕屏幕水平轴的角速度。
         * 这样无论竖屏还是横屏，转身/抬头都对应同一个手感。 */
        float ux = g_up[0], uy = g_up[1], uz = g_up[2];
        float sx = uy, sy = -ux;          /* up × Z（Z 为屏幕法线） */
        float sm = sqrtf(sx * sx + sy * sy);
        if (sm < 0.25f) {
            /* 屏幕接近水平（放在桌上），退化回固定轴 */
            yaw_rad = gyr;
            pitch_rad = gxr;
        } else {
            sx /= sm; sy /= sm;
            yaw_rad = gxr * ux + gyr * uy + gzr * uz;
            pitch_rad = gxr * sx + gyr * sy;
        }
    } else {
        yaw_rad = axis_of(s, g_cfg.yaw_axis, 0) - gs.bias[g_cfg.yaw_axis];
        pitch_rad = axis_of(s, g_cfg.pitch_axis, 0) - gs.bias[g_cfg.pitch_axis];
    }

    float yaw = yaw_rad * dps;
    float pitch = pitch_rad * dps;

    float tx = apply_curve(yaw * g_cfg.sens / g_cfg.max_rate_dps, g_cfg.sens_x, &gs.gate_x);
    float ty = apply_curve(pitch * g_cfg.sens / g_cfg.max_rate_dps, g_cfg.sens_y, &gs.gate_y);
    if (g_cfg.invert_x) tx = -tx;
    if (g_cfg.invert_y) ty = -ty;
    if (g_cfg.swap_xy) { float t = tx; tx = ty; ty = t; }

    if (gs.w > 0.f) {
        float sm = 1.f - g_cfg.smooth;
        if (sm < 0.02f) sm = 0.02f;
        float alpha = 1.f - powf(1.f - sm, (float)(dt * 60.0));
        if (alpha > 1.f) alpha = 1.f;
        gs.sx += (tx - gs.sx) * alpha;
        gs.sy += (ty - gs.sy) * alpha;
    } else {
        gs.sx = 0.f; gs.sy = 0.f;
    }

    if (g_cfg.gyro_out == GO_STICK || g_cfg.gyro_out == GO_BOTH) {
        if (g_cfg.stick_override) {
            out->rx = phys->rx * (1.f - gs.w) + gs.sx * gs.w;
            out->ry = phys->ry * (1.f - gs.w) + gs.sy * gs.w;
        } else {
            out->rx = phys->rx + gs.sx * gs.w;
            out->ry = phys->ry + gs.sy * gs.w;
        }
        if (out->rx > 1.f) out->rx = 1.f;
        if (out->rx < -1.f) out->rx = -1.f;
        if (out->ry > 1.f) out->ry = 1.f;
        if (out->ry < -1.f) out->ry = -1.f;
    }

    if ((g_cfg.gyro_out == GO_NATIVE || g_cfg.gyro_out == GO_BOTH) && imu_out) {
        int remain = g_cfg.yaw_axis == AXIS_AUTO ? 2
                : (int)third_axis(g_cfg.yaw_axis, g_cfg.pitch_axis);
        float gx = axis_of(s, g_cfg.pitch_axis, 0) * (g_cfg.invert_y ? -1.f : 1.f);
        float gy = axis_of(s, g_cfg.yaw_axis, 0) * (g_cfg.invert_x ? -1.f : 1.f);
        float gz = axis_of(s, remain, 0);
        float ax = axis_of(s, g_cfg.pitch_axis, 1) * (g_cfg.invert_y ? -1.f : 1.f);
        float ay = axis_of(s, g_cfg.yaw_axis, 1) * (g_cfg.invert_x ? -1.f : 1.f);
        float az = axis_of(s, remain, 1);
        if (!act) { gx = gy = gz = 0.f; ax = ay = az = 0.f; }
        for (int i = 0; i < *imu_n; i++) {
            imu_out[i].gx = gx; imu_out[i].gy = gy; imu_out[i].gz = gz;
            imu_out[i].ax = ax; imu_out[i].ay = ay; imu_out[i].az = az;
        }
    } else if (imu_out) {
        for (int i = 0; i < *imu_n; i++)
            imu_out[i].gx = imu_out[i].gy = imu_out[i].gz = 0.f,
            imu_out[i].ax = imu_out[i].ay = imu_out[i].az = 0.f;
    }
}

/* ------------------------------ 控制帧 ------------------------------ */

static uint8_t ctl_buf[4096];
static size_t ctl_len = 0;

static void handle_frame(uint16_t type, const uint8_t *p, uint16_t size)
{
    if (type == 1 && size >= 32) {
        gyro_sample_t s;
        int64_t ts;
        memcpy(&ts, p, 8);
        memcpy(&s.gx, p + 8, 4);
        memcpy(&s.gy, p + 12, 4);
        memcpy(&s.gz, p + 16, 4);
        memcpy(&s.ax, p + 20, 4);
        memcpy(&s.ay, p + 24, 4);
        memcpy(&s.az, p + 28, 4);
        s.ts_ns = ts;
        push_gyro(&s);
    } else if (type == 2 && size > 0) {
        char cmd[256];
        uint16_t n = size < sizeof(cmd) - 1 ? size : sizeof(cmd) - 1;
        memcpy(cmd, p, n);
        cmd[n] = 0;
        if (!strcmp(cmd, "calibrate")) {
            gs.calib_collect = 1; gs.calib_n = 0;
            gs.calib_sum[0] = gs.calib_sum[1] = gs.calib_sum[2] = 0;
            logmsg("gyro calibration started");
        } else if (!strcmp(cmd, "recenter")) {
            gs.sx = gs.sy = 0.f;
        } else {
            apply_command(cmd);
        }
    }
}

static void feed_ctl(const uint8_t *data, size_t n)
{
    if (ctl_len + n > sizeof(ctl_buf)) ctl_len = 0;
    memcpy(ctl_buf + ctl_len, data, n);
    ctl_len += n;
    size_t off = 0;
    while (ctl_len - off >= 8) {
        uint32_t magic;
        uint16_t type, size;
        memcpy(&magic, ctl_buf + off, 4);
        if (magic != PG_CTL_MAGIC) {
            /* 重新同步 */
            off++;
            continue;
        }
        memcpy(&type, ctl_buf + off + 4, 2);
        memcpy(&size, ctl_buf + off + 6, 2);
        if (ctl_len - off < 8 + (size_t)size) break;
        handle_frame(type, ctl_buf + off + 8, size);
        off += 8 + size;
    }
    if (off > 0) {
        memmove(ctl_buf, ctl_buf + off, ctl_len - off);
        ctl_len -= off;
    }
}

/* ------------------------------ 主循环 ------------------------------ */

/* 长按手柄 Home/Mode 键：模拟双击「最近任务」。
 * 多数系统会把第二次点击当成“切回上一个应用”；若不支持，至少会打开后台任务界面。
 * padgyrod 以 shell 身份运行，可以直接调用 input 注入按键。 */
static void trigger_app_switch(int action)
{
    if (action == 2) return;
    const char *cmd = action == 1
            ? "input keyevent 187"                                   /* 只打开后台任务 */
            : "input keyevent 187; sleep 0.12; input keyevent 187";  /* 双击最近任务=切回上一个应用 */
    pid_t pid = fork();
    if (pid == 0) {
        setsid();
        execl("/system/bin/sh", "sh", "-c", cmd, (char *)NULL);
        _exit(127);
    }
    logmsg("home long-press -> action=%d", action);
}

static int add_epoll(int ep, int fd, uint32_t events)
{
    struct epoll_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.events = events;
    ev.data.fd = fd;
    return epoll_ctl(ep, EPOLL_CTL_ADD, fd, &ev);
}

static void print_status(const pad_state_t *st, int grabbed, const char *pad,
                         long reports, double hz, const char *err)
{
    printf("STATUS {\"pad\":\"%s\",\"grabbed\":%d,\"reports\":%ld,\"hz\":%.1f,"
           "\"gyro\":%d,\"weight\":%.2f,\"samples\":%llu,"
           "\"lt\":%.2f,\"rt\":%.2f,\"rx\":%.2f,\"ry\":%.2f,\"err\":\"%s\"}\n",
           pad, grabbed, reports, hz, gs.active, gs.w,
           (unsigned long long)gs.samples, st->lt, st->rt, st->rx, st->ry,
           err ? err : "");
    fflush(stdout);
}

static int run(void)
{
    if (g_cfg.rate_hz <= 0) g_cfg.rate_hz = (g_cfg.kind == UK_SWITCH) ? 125 : 250;

    char pad_path[256];
    if (g_cfg.pad_path[0]) snprintf(pad_path, sizeof(pad_path), "%s", g_cfg.pad_path);
    else if (evdev_pick_gamepad(pad_path, sizeof(pad_path)) != 0) {
        printf("ERROR no_gamepad\n"); fflush(stdout);
        logw("no gamepad found under /dev/input");
        return 2;
    }

    evdev_dev_t *pad = evdev_open(pad_path, g_cfg.grab);
    if (!pad) { printf("ERROR open_pad_failed\n"); fflush(stdout); return 3; }

    if (uhid_open_device(g_cfg.kind) != 0) {
        printf("ERROR uhid_failed\n"); fflush(stdout);
        evdev_close(pad);
        return 4;
    }
    printf("READY pad=%s grabbed=%d rate=%d name=%s sens=%.2f x%.2f y%.2f curve=%s\n",
           pad_path, evdev_grab_state(pad), g_cfg.rate_hz, evdev_name(pad),
           g_cfg.sens, g_cfg.sens_x, g_cfg.sens_y,
           g_cfg.curve_custom ? "custom" : "expo");
    fflush(stdout);

    int ep = epoll_create1(EPOLL_CLOEXEC);
    int tfd = timerfd_create(CLOCK_MONOTONIC, TFD_NONBLOCK | TFD_CLOEXEC);
    struct itimerspec its;
    memset(&its, 0, sizeof(its));
    its.it_interval.tv_nsec = 1000000000L / g_cfg.rate_hz;
    its.it_value = its.it_interval;
    timerfd_settime(tfd, 0, &its, NULL);

    add_epoll(ep, uhid_fd(), EPOLLIN);
    add_epoll(ep, evdev_fd(pad), EPOLLIN);
    add_epoll(ep, 0, EPOLLIN);
    add_epoll(ep, tfd, EPOLLIN);

    pad_state_t st, out;
    memset(&st, 0, sizeof(st));
    memset(&out, 0, sizeof(out));
    uint8_t report[128];
    gyro_sample_t imu[8];
    int imu_n = 0;
    double last_tick = now_ms();
    double last_status = last_tick;
    long reports = 0, reports_window = 0;
    double window_start = last_tick;
    double hz = 0;
    char err[128] = "";
    int mode_prev = 0, mode_fired = 0;
    double mode_down = 0;
    double last_regrab = 0;

    while (!g_stop) {
        struct epoll_event evs[8];
        int n = epoll_wait(ep, evs, 8, 200);
        if (n < 0 && errno != EINTR) break;

        for (int i = 0; i < n; i++) {
            int fd = evs[i].data.fd;
            if (fd == tfd) {
                uint64_t exp;
                while (read(tfd, &exp, sizeof(exp)) == (ssize_t)sizeof(exp)) {}
                double now = now_ms();
                double dt = (now - last_tick) / 1000.0;
                last_tick = now;
                if (dt < 0 || dt > 0.5) dt = 1.0 / g_cfg.rate_hz;

                build_output(&st, &out, imu, &imu_n, dt);
                int rl = profile_build(g_cfg.kind, &out, imu, imu_n, report, sizeof(report));
                if (rl > 0 && uhid_send_input(report, (size_t)rl) == 0) {
                    reports++; reports_window++;
                } else if (rl > 0) {
                    snprintf(err, sizeof(err), "uhid write failed");
                }
            } else if (fd == evdev_fd(pad)) {
                evdev_read_events(pad, &st);
            } else if (fd == uhid_fd()) {
                uhid_pump(&st);
            } else if (fd == 0) {
                uint8_t buf[2048];
                ssize_t r = read(0, buf, sizeof(buf));
                if (r > 0) feed_ctl(buf, (size_t)r);
                else if (r == 0) { g_stop = 1; } /* 父进程退出 */
            }
        }

        double now = now_ms();
        /* Home/Mode 长按 ≥ 0.9s：切后台（双击最近任务） */
        int mode_btn = (st.buttons & (1u << PB_MODE)) ? 1 : 0;
        if (mode_btn && !mode_prev) { mode_down = now; mode_fired = 0; }
        if (mode_btn && !mode_fired && now - mode_down >= 900.0) {
            mode_fired = 1;
            trigger_app_switch(g_cfg.home_action);
        }
        if (!mode_btn) mode_fired = 0;
        mode_prev = mode_btn;
        if (g_cfg.grab && !evdev_grab_state(pad) && now - last_regrab > 2000.0) {
            last_regrab = now;
            evdev_regrab(pad);
        }

        if (now - last_status >= 500) {
            double span = (now - window_start) / 1000.0;
            hz = span > 0 ? reports_window / span : 0;
            reports_window = 0;
            window_start = now;
            last_status = now;
            print_status(&st, evdev_grab_state(pad), pad_path, reports, hz, err);
        }
    }

    logmsg("shutting down");
    uhid_close();
    evdev_close(pad);
    close(tfd);
    close(ep);
    printf("EXIT\n");
    fflush(stdout);
    return 0;
}

int main(int argc, char **argv)
{
    signal(SIGINT, on_signal);
    signal(SIGTERM, on_signal);
    signal(SIGPIPE, SIG_IGN);
    setvbuf(stdout, NULL, _IOLBF, 0);

    if (argc >= 2 && !strcmp(argv[1], "--version")) {
        printf("padgyrod %s\n", "1.0");
        return 0;
    }
    if (argc >= 2 && !strcmp(argv[1], "--list")) {
        evdev_list();
        return 0;
    }
    if (argc >= 3 && !strcmp(argv[1], "--dump-config")) {
        cfg_defaults();
        if (load_config(argv[2]) != 0) return 1;
        printf("sens=%.3f sens_x=%.3f sens_y=%.3f\n",
               g_cfg.sens, g_cfg.sens_x, g_cfg.sens_y);
        printf("curve_custom=%d expo=%.3f n=%d\n",
               g_cfg.curve_custom, g_cfg.expo, g_cfg.curve_n);
        for (int i = 0; i < g_cfg.curve_n; i++)
            printf("  pt[%d] = %.3f -> %.3f\n", i, g_cfg.curve_px[i], g_cfg.curve_py[i]);
        printf("yaw=%d pitch=%d deadzone=%.3f max_rate=%.0f\n",
               g_cfg.yaw_axis, g_cfg.pitch_axis, g_cfg.deadzone, g_cfg.max_rate_dps);
        return 0;
    }

    if (argc >= 2 && !strcmp(argv[1], "--diag")) {
        /* 自检：只验证 /dev/uhid 能否注册设备，不碰物理手柄 */
        cfg_defaults();
        if (argc >= 3) {
            if (!strcmp(argv[2], "switch")) g_cfg.kind = UK_SWITCH;
            else if (!strcmp(argv[2], "ds4")) g_cfg.kind = UK_DS4;
            else g_cfg.kind = UK_GENERIC;
        }
        printf("DIAG uid=%d kind=%d\n", (int)getuid(), g_cfg.kind);
        fflush(stdout);
        int r = uhid_open_device(g_cfg.kind);
        printf("DIAG uhid=%s\n", r == 0 ? "ok" : "FAILED");
        fflush(stdout);
        if (r == 0) {
            /* 发一帧空报文，确认 write 通道正常 */
            uint8_t rep[64];
            memset(rep, 0, sizeof(rep));
            int n = profile_build(g_cfg.kind, &(pad_state_t){0}, NULL, 0, rep, sizeof(rep));
            int wr = n > 0 ? uhid_send_input(rep, (size_t)n) : -1;
            printf("DIAG report_write=%s\n", wr == 0 ? "ok" : "FAILED");
            uhid_close();
        }
        printf("DIAG devices:\n");
        fflush(stdout);
        evdev_list();
        return r == 0 ? 0 : 5;
    }
    if (argc >= 3 && !strcmp(argv[1], "--run")) {
        cfg_defaults();
        if (load_config(argv[2]) != 0) return 1;
        return run();
    }
    fprintf(stderr,
            "usage: padgyrod --list\n"
            "       padgyrod --run <config>\n"
            "       padgyrod --version\n");
    return 1;
}
