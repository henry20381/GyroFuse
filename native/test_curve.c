/*
 * 体感输出的纯数学离线测试：死区 / 曲线 / 最小输出（防游戏死区）/ 迟滞。
 * 直接包含 main.c，以便调用它的 static apply_curve（把 main 改名避开冲突）。
 */
#define main padgyrod_main
#include "main.c"
#undef main

#include <assert.h>

static int near(float a, float b) { return fabsf(a - b) < 1e-4f; }

int main(void)
{
    memset(&g_cfg, 0, sizeof(g_cfg));
    g_cfg.deadzone = 0.01f;
    g_cfg.expo = 1.f;
    g_cfg.curve_custom = 0;
    g_cfg.min_out = 0.f;

    int gate = 0;
    /* 关闭最小输出时：行为必须和旧版一致 */
    assert(near(apply_curve(0.005f, 1.f, &gate), 0.f));      /* 死区内 = 0 */
    assert(near(apply_curve(1.0f, 1.f, &gate), 1.f));        /* 满输入 = 1 */
    assert(near(apply_curve(-1.0f, 1.f, &gate), -1.f));      /* 方向保留 */
    assert(fabsf(apply_curve(0.5f, 1.f, &gate) - 0.494949f) < 1e-3f);

    /* 打开最小输出：越过死区后至少有 0.2，静止时不抖 */
    g_cfg.min_out = 0.2f;
    gate = 0;
    float o = apply_curve(0.02f, 1.f, &gate);
    assert(gate == 1);
    assert(o >= 0.2f && o <= 0.211f);
    float on = apply_curve(-0.02f, 1.f, &gate);
    assert(on <= -0.2f && on >= -0.211f);
    /* 迟滞：掉到 off(=0.006) 以下才归零 */
    assert(apply_curve(0.005f, 1.f, &gate) == 0.f && gate == 0);
    /* 静止噪声低于死区，不能触发最小输出 */
    assert(apply_curve(0.009f, 1.f, &gate) == 0.f && gate == 0);
    /* 满输入仍然是 1，不会被抬高超过满偏 */
    assert(near(apply_curve(1.0f, 1.f, &gate), 1.f));

    printf("curve/min_out OK\n");
    return 0;
}
