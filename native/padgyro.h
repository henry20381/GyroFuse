/*
 * padgyrod - 手柄 + 手机陀螺仪 融合为单一虚拟 HID 手柄
 *
 * 运行在 Shizuku 提供的 shell 进程里：
 *   - 打开 /dev/uhid 注册虚拟手柄（Switch Pro / DualShock 4 / 通用）
 *   - 打开物理手柄的 /dev/input/eventN，并用 EVIOCGRAB 独占，
 *     这样游戏只看得到融合后的虚拟手柄，不会出现两份输入
 *   - 陀螺仪数据由 App 通过 stdin 以定长帧送入
 */
#ifndef PADGYRO_H
#define PADGYRO_H

#include <stdint.h>
#include <stdbool.h>
#include <stddef.h>
#include <stdio.h>

#define PG_CTL_MAGIC 0x47524750u /* "GPRG" */

enum pad_btn {
    PB_SOUTH = 0, PB_EAST, PB_NORTH, PB_WEST,
    PB_L1, PB_R1, PB_L2, PB_R2,
    PB_SELECT, PB_START, PB_MODE,
    PB_L3, PB_R3,
    PB_DU, PB_DD, PB_DL, PB_DR,
    PB_COUNT
};

typedef struct {
    uint32_t buttons;      /* bitmask of enum pad_btn */
    float lx, ly;          /* -1..1 */
    float rx, ry;          /* -1..1 */
    float lt, rt;          /* 0..1 */
    int hat_x, hat_y;      /* -1..1 */
} pad_state_t;

enum uhid_kind { UK_GENERIC = 0, UK_SWITCH = 1, UK_DS4 = 2 };

enum gyro_mode {
    GM_OFF = 0, GM_ALWAYS, GM_HOLD_L, GM_HOLD_R, GM_TOGGLE_L, GM_TOGGLE_R
};

enum gyro_out { GO_STICK = 0, GO_NATIVE = 1, GO_BOTH = 2 };

typedef struct {
    int kind;                 /* enum uhid_kind */
    char pad_path[256];       /* /dev/input/eventN，空则自动挑第一个手柄 */
    int grab;                 /* EVIOCGRAB 独占物理手柄 */
    int rate_hz;              /* 上报频率 */
    int gyro_mode;            /* enum gyro_mode */
    int gyro_out;             /* enum gyro_out */
    float sens;               /* 体感灵敏度倍率（总） */
    float sens_x;             /* 水平方向额外倍率 */
    float sens_y;             /* 垂直方向额外倍率 */
    int curve_custom;         /* 1 = 使用 curve_px/py 自定义曲线 */
    float curve_px[9];
    float curve_py[9];
    int curve_n;
    float max_rate_dps;       /* 满摇杆对应的角速度 deg/s */
    float deadzone;           /* 摇杆死区 0..0.5 */
    float expo;               /* 1.0 = 线性 */
    float smooth;             /* 0..0.95 输出低通 */
    float min_out;            /* 最小输出（防游戏摇杆死区）0=关闭，0..0.9 */
    int yaw_axis;             /* 0=x 1=y 2=z */
    int pitch_axis;
    int invert_x, invert_y;
    int swap_xy;
    int stick_override;       /* 体感激活时覆盖物理右摇杆 */
    int trigger_thresh;       /* 0..1000，扳机触发阈值 */
    int home_action;          /* 长按 Home：0=上一个应用 1=后台任务 2=无 */
    int hat_as_dpad;          /* 有 HAT 时同时合成 dpad 按键 */
    int debug;
    int rumble;
    char name[128];
} config_t;

typedef struct {
    int64_t ts_ns;
    float gx, gy, gz;   /* rad/s */
    float ax, ay, az;   /* g */
} gyro_sample_t;

extern config_t g_cfg;

void logmsg(const char *fmt, ...);

/* evdev.c */
typedef struct evdev_dev evdev_dev_t;
evdev_dev_t *evdev_open(const char *path, int grab);
int evdev_fd(evdev_dev_t *d);
int evdev_read_events(evdev_dev_t *d, pad_state_t *st);
void evdev_close(evdev_dev_t *d);
void evdev_list(void);
void evdev_set_axis_override(int lx, int ly, int rx, int ry, int lt, int rt);
const char *evdev_path(evdev_dev_t *d);
const char *evdev_name(evdev_dev_t *d);
int evdev_grab_state(evdev_dev_t *d);
void evdev_regrab(evdev_dev_t *d);
int evdev_pick_gamepad(char *out, size_t cap);

/* uhid.c */
int uhid_open_device(int kind);
int uhid_fd(void);
int uhid_send_input(const uint8_t *data, size_t len);
int uhid_pump(const pad_state_t *st);
void uhid_close(void);

/* profiles.c */
int profile_desc(int kind, const uint8_t **desc, size_t *len,
                 uint16_t *bus, uint16_t *vid, uint16_t *pid, uint16_t *ver,
                 const char **name, int *report_size);
int profile_build(int kind, const pad_state_t *st,
                  const gyro_sample_t *imu, int imu_n, uint8_t *out, size_t cap);
/* Switch 子命令处理：返回需要立即发送的 0x21 回复长度，0 表示无 */
int profile_handle_output(int kind, const uint8_t *data, size_t len,
                          const pad_state_t *st, uint8_t *reply, size_t cap);
int profile_handle_get_report(int kind, uint8_t rnum, uint8_t rtype,
                              uint8_t *out, size_t cap);
/* 是否有 IMU 通道 */
int profile_has_imu(int kind);

double now_ms(void);
uint64_t now_ns(void);

#endif
