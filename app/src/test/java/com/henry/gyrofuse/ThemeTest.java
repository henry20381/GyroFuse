package com.henry.gyrofuse;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.view.View;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ThemeTest {

    private Context app() { return RuntimeEnvironment.getApplication(); }

    @Test
    public void everyPresetAndModeInflates() {
        Context c = app();
        for (int preset = 0; preset < ThemeManager.PRESET_NAMES.length; preset++) {
            for (int mode = ThemeManager.MODE_LIGHT; mode <= ThemeManager.MODE_DARK; mode++) {
                ThemeManager.mode = mode;
                ThemeManager.preset = preset;
                ThemeManager.accent = 0;
                ThemeManager.save(c);

                Activity a = Robolectric.buildActivity(MainActivity.class).setup().get();
                int bg = ThemeManager.bg(a);
                int text = ThemeManager.text(a);
                assertNotEquals("bg unresolved preset=" + preset, 0, bg);
                assertTrue("bg alpha", (bg >>> 24) == 0xFF);
                assertNotEquals("text unresolved preset=" + preset, 0, text);
                boolean dark = mode == ThemeManager.MODE_DARK;
                int bgLum = ((bg >> 16 & 0xFF) + (bg >> 8 & 0xFF) + (bg & 0xFF)) / 3;
                if (dark) assertTrue("dark preset " + preset + " bg too light", bgLum < 80);
                else assertTrue("light preset " + preset + " bg too dark", bgLum > 150);
            }
        }
    }

    @Test
    public void accentColorApplied() {
        Context c = app();
        ThemeManager.mode = ThemeManager.MODE_DARK;
        ThemeManager.preset = 0;
        ThemeManager.accent = 1;
        ThemeManager.customAccent = true;
        ThemeManager.save(c);
        Activity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        assertEquals(0xFF60A5FA, ThemeManager.accentColor(a));
    }


    @Test
    public void statusBarIconsFollowMode() {
        Context c = app();
        ThemeManager.preset = 0;
        ThemeManager.mode = ThemeManager.MODE_LIGHT;
        ThemeManager.save(c);
        Activity light = Robolectric.buildActivity(MainActivity.class).setup().get();
        int lf = light.getWindow().getDecorView().getSystemUiVisibility();
        assertTrue("浅色模式状态栏图标应反色", (lf & View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR) != 0);

        ThemeManager.mode = ThemeManager.MODE_DARK;
        ThemeManager.save(c);
        Activity dark = Robolectric.buildActivity(MainActivity.class).setup().get();
        int df = dark.getWindow().getDecorView().getSystemUiVisibility();
        assertTrue("深色模式状态栏图标不应反色", (df & View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR) == 0);
    }

    @Test
    public void languageSwitchWorks() {
        Context c = app();
        Lang.lang = Lang.EN;
        Lang.save(c);
        Context en = Lang.wrap(c);
        assertEquals("Status", en.getString(R.string.section_status));
        Lang.lang = Lang.ZH;
        Lang.save(c);
        Context zh = Lang.wrap(c);
        assertEquals("运行状态", zh.getString(R.string.section_status));
    }

    @Test
    public void settingsDialogOpens() {
        Context c = app();
        ThemeManager.mode = ThemeManager.MODE_DARK;
        ThemeManager.preset = 0;
        ThemeManager.accent = 0;
        ThemeManager.save(c);
        Activity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        SettingsDialog.show(a);
    }
}
