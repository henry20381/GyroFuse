package com.henry.gyrofuse;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

/** 右上角齿轮：颜色模式 / 预设主题 / 强调色 / 语言 / 长按 Home / 界面按键 */
public final class SettingsDialog {

    private SettingsDialog() { }

    public static void show(final Activity a) {
        ThemeManager.load(a);
        Lang.load(a);
        final Config config = Config.load(a);
        final float d = a.getResources().getDisplayMetrics().density;
        int pad = (int) (20 * d);

        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad / 2, pad, pad / 2);

        root.addView(label(a, a.getString(R.string.label_color_mode)));
        final Spinner spMode = spinner(a, R.array.theme_modes, ThemeManager.mode);
        Ui.bindChoice(a, spMode, a.getString(R.string.label_color_mode));
        root.addView(spMode);

        root.addView(label(a, a.getString(R.string.label_preset_theme)));
        final Spinner spPreset = spinner(a, R.array.theme_presets, ThemeManager.preset);
        Ui.bindChoice(a, spPreset, a.getString(R.string.label_preset_theme));
        root.addView(spPreset);

        final CheckBox cbCustom = check(a, a.getString(R.string.cb_custom_accent));
        cbCustom.setChecked(ThemeManager.customAccent);
        cbCustom.setPadding(0, (int) (14 * d), 0, 0);
        root.addView(cbCustom);

        LinearLayout swatches = new LinearLayout(a);
        swatches.setOrientation(LinearLayout.HORIZONTAL);
        swatches.setPadding(0, (int) (8 * d), 0, (int) (4 * d));

        final View[] dots = new View[ThemeManager.ACCENT_COLORS.length];
        for (int i = 0; i < dots.length; i++) {
            final int idx = i;
            View v = new View(a);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    (int) (38 * d), (int) (38 * d));
            lp.rightMargin = (int) (12 * d);
            v.setLayoutParams(lp);
            v.setBackground(swatch(a, ThemeManager.ACCENT_COLORS[i],
                    ThemeManager.customAccent && i == ThemeManager.accent));
            v.setAlpha(ThemeManager.customAccent ? 1f : 0.35f);
            v.setOnClickListener(x -> {
                if (!ThemeManager.customAccent) {
                    ThemeManager.customAccent = true;
                    cbCustom.setChecked(true);
                }
                ThemeManager.accent = idx;
                ThemeManager.save(a);
                a.recreate();
            });
            dots[i] = v;
            swatches.addView(v);
        }
        root.addView(swatches);

        cbCustom.setOnCheckedChangeListener((v, checked) -> {
            if (checked == ThemeManager.customAccent) return;
            ThemeManager.customAccent = checked;
            ThemeManager.save(a);
            for (int i = 0; i < dots.length; i++) {
                dots[i].setAlpha(checked ? 1f : 0.35f);
                dots[i].setBackground(swatch(a, ThemeManager.ACCENT_COLORS[i],
                        checked && i == ThemeManager.accent));
            }
            a.recreate();
        });

        root.addView(label(a, a.getString(R.string.label_language)));
        final Spinner spLang = spinner(a, R.array.languages, Lang.lang);
        Ui.bindChoice(a, spLang, a.getString(R.string.label_language));
        root.addView(spLang);

        root.addView(label(a, a.getString(R.string.label_home_key)));
        final Spinner spHome = spinner(a, R.array.home_actions, config.homeAction);
        Ui.bindChoice(a, spHome, a.getString(R.string.label_home_key));
        root.addView(spHome);

        root.addView(label(a, a.getString(R.string.label_interface)));
        final CheckBox cbSwap = check(a,
                a.getString(R.string.cb_swap_ab, a.getString(R.string.app_name)));
        cbSwap.setChecked(config.swapAB);
        root.addView(cbSwap);

        TextView tip = new TextView(a);
        tip.setText(R.string.settings_tip);
        tip.setTextSize(12);
        tip.setTextColor(ThemeManager.textDim(a));
        tip.setPadding(0, (int) (12 * d), 0, 0);
        root.addView(tip);

        // 横屏时屏幕高度有限，内容放进 ScrollView，避免按钮被挤出屏幕
        ScrollView sc = new ScrollView(a);
        sc.setFillViewport(false);
        sc.addView(root);

        final AlertDialog dialog = Ui.builder(a)
                .setTitle(R.string.settings_title)
                .setView(sc)
                .setNegativeButton(R.string.btn_close, null)
                .create();

        spMode.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (pos == ThemeManager.mode) return;
                ThemeManager.mode = pos;
                ThemeManager.save(a);
                dialog.dismiss();
                a.recreate();
            }
            @Override public void onNothingSelected(AdapterView<?> p) { }
        });

        spPreset.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (pos == ThemeManager.preset) return;
                ThemeManager.preset = pos;
                ThemeManager.save(a);
                dialog.dismiss();
                a.recreate();
            }
            @Override public void onNothingSelected(AdapterView<?> p) { }
        });

        spLang.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (pos == Lang.lang) return;
                Lang.lang = pos;
                Lang.save(a);
                dialog.dismiss();
                a.recreate();
            }
            @Override public void onNothingSelected(AdapterView<?> p) { }
        });

        spHome.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (pos == config.homeAction) return;
                config.homeAction = pos;
                config.save(a);
                if (PadGyroForegroundService.padStarted) PadGyroForegroundService.reload(a);
            }
            @Override public void onNothingSelected(AdapterView<?> p) { }
        });

        cbSwap.setOnCheckedChangeListener((v, checked) -> {
            config.swapAB = checked;
            config.save(a);
        });

        dialog.show();
        Ui.styleDialog(a, dialog);
    }

    private static TextView label(Activity a, String s) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(13);
        t.setTextColor(ThemeManager.textDim(a));
        t.setPadding(0, (int) (14 * a.getResources().getDisplayMetrics().density), 0, (int) (2 * a.getResources().getDisplayMetrics().density));
        return t;
    }

    private static CheckBox check(Activity a, String s) {
        CheckBox c = new CheckBox(a);
        c.setText(s);
        c.setTextSize(14);
        c.setTextColor(ThemeManager.text(a));
        c.setPadding(0, (int) (12 * a.getResources().getDisplayMetrics().density), 0, 0);
        return c;
    }

    private static Spinner spinner(Activity a, int arrayRes, int sel) {
        Spinner sp = new Spinner(a);
        ArrayAdapter<String> ad = new ArrayAdapter<>(a, R.layout.spinner_item,
                a.getResources().getStringArray(arrayRes));
        ad.setDropDownViewResource(R.layout.spinner_dropdown_item);
        sp.setAdapter(ad);
        sp.setSelection(sel);
        sp.setMinimumHeight((int) (44 * a.getResources().getDisplayMetrics().density));
        sp.setPopupBackgroundDrawable(a.getResources().getDrawable(R.drawable.popup_bg, a.getTheme()));
        return sp;
    }

    private static GradientDrawable swatch(Activity a, int color, boolean selected) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        if (selected) {
            g.setStroke((int) (3 * a.getResources().getDisplayMetrics().density),
                    ThemeManager.text(a));
        }
        return g;
    }
}
