package com.henry.gyrofuse;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

import java.util.Locale;

/** 应用内语言：默认中文，可切换 English（不改系统语言） */
public final class Lang {

    public static final int ZH = 0;
    public static final int EN = 1;

    private static final String PREFS = "gyropad_lang";

    public static int lang = ZH;

    private Lang() { }

    public static void load(Context c) {
        SharedPreferences sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        lang = sp.getInt("lang", ZH) == EN ? EN : ZH;
    }

    public static void save(Context c) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("lang", lang).apply();
    }

    /** 在 attachBaseContext 里包一层，让资源按选定语言解析 */
    public static Context wrap(Context base) {
        SharedPreferences sp = base.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int l = sp.getInt("lang", ZH);
        Locale locale = l == EN ? Locale.ENGLISH : Locale.SIMPLIFIED_CHINESE;
        Configuration cfg = new Configuration(base.getResources().getConfiguration());
        cfg.setLocale(locale);
        return base.createConfigurationContext(cfg);
    }
}
