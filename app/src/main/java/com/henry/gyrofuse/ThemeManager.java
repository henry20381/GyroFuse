package com.henry.gyrofuse;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Build;
import android.util.TypedValue;
import android.view.View;
import android.view.Window;

/** 颜色模式 / 预设主题 / 强调色 */
public final class ThemeManager {

    public static final int MODE_SYSTEM = 0;
    public static final int MODE_LIGHT = 1;
    public static final int MODE_DARK = 2;

    private static final String PREFS = "gyropad_theme";

    public static final String[] PRESET_NAMES = {"夜焰", "深空", "石墨", "暖砂", "青岚"};
    public static final String[] ACCENT_NAMES = {"绿", "蓝", "紫", "橙", "粉", "青"};
    public static final String[] MODE_NAMES = {"跟随系统", "浅色", "深色"};
    public static final int[] ACCENT_COLORS = {
            0xFF4ADE80, 0xFF60A5FA, 0xFFA78BFA, 0xFFFB923C, 0xFFF472B6, 0xFF22D3EE
    };

    private static final int[] DARK = {
            R.style.Theme_GyroPad_P0D, R.style.Theme_GyroPad_P1D, R.style.Theme_GyroPad_P2D,
            R.style.Theme_GyroPad_P3D, R.style.Theme_GyroPad_P4D
    };
    private static final int[] LIGHT = {
            R.style.Theme_GyroPad_P0L, R.style.Theme_GyroPad_P1L, R.style.Theme_GyroPad_P2L,
            R.style.Theme_GyroPad_P3L, R.style.Theme_GyroPad_P4L
    };
    private static final int[] ACCENTS = {
            R.style.Theme_GyroPad_A0, R.style.Theme_GyroPad_A1, R.style.Theme_GyroPad_A2,
            R.style.Theme_GyroPad_A3, R.style.Theme_GyroPad_A4, R.style.Theme_GyroPad_A5
    };

    public static int mode = MODE_SYSTEM;
    public static int preset = 0;
    public static int accent = 0;
    /** 打勾才使用上面选的强调色；不打勾强调色跟随预设主题 */
    public static boolean customAccent = false;

    private ThemeManager() { }

    public static void load(Context c) {
        SharedPreferences sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        mode = sp.getInt("mode", MODE_SYSTEM);
        preset = Math.max(0, Math.min(PRESET_NAMES.length - 1, sp.getInt("preset", 0)));
        accent = Math.max(0, Math.min(ACCENT_NAMES.length - 1, sp.getInt("accent", 0)));
        customAccent = sp.getBoolean("customAccent", false);
    }

    public static void save(Context c) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putInt("mode", mode).putInt("preset", preset).putInt("accent", accent)
                .putBoolean("customAccent", customAccent).apply();
    }

    public static boolean isDark(Context c) {
        if (mode == MODE_DARK) return true;
        if (mode == MODE_LIGHT) return false;
        int ui = c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return ui == Configuration.UI_MODE_NIGHT_YES;
    }

    /** 必须在 setContentView 之前调用 */
    public static void apply(Activity a) {
        load(a);
        a.setTheme(isDark(a) ? DARK[preset] : LIGHT[preset]);
        if (customAccent) a.getTheme().applyStyle(ACCENTS[accent], true);

        // 状态栏 / 导航栏：浅色主题必须把图标反成深色，否则白字在浅色底上看不见
        int bg = color(a, R.attr.gpBg);
        Window w = a.getWindow();
        if (w != null) {
            w.setStatusBarColor(bg);
            w.setNavigationBarColor(bg);
            int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
            if (!isDark(a)) {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                if (Build.VERSION.SDK_INT >= 26) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
            w.getDecorView().setSystemUiVisibility(flags);
        }
    }

    public static int color(Context c, int attr) {
        TypedValue tv = new TypedValue();
        if (c.getTheme().resolveAttribute(attr, tv, true)) {
            if (tv.type >= TypedValue.TYPE_FIRST_COLOR_INT && tv.type <= TypedValue.TYPE_LAST_COLOR_INT)
                return tv.data;
            if (tv.resourceId != 0) return c.getResources().getColor(tv.resourceId, c.getTheme());
        }
        return 0xFF888888;
    }

    public static int accentColor(Context c) { return color(c, R.attr.gpAccent); }
    public static int bg(Context c) { return color(c, R.attr.gpBg); }
    public static int card(Context c) { return color(c, R.attr.gpCard); }
    public static int text(Context c) { return color(c, R.attr.gpText); }
    public static int textDim(Context c) { return color(c, R.attr.gpTextDim); }
    public static int stroke(Context c) { return color(c, R.attr.gpStroke); }
}
