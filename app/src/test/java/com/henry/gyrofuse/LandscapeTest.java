package com.henry.gyrofuse;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ScrollView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "land")
public class LandscapeTest {

    @Test
    public void landscapeUsesTabsWithOnePageVisible() {
        Activity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        assertNotNull(a.findViewById(R.id.spCurve));
        assertNotNull(a.findViewById(R.id.btnAbout));
        assertNotNull("横屏应有页签", a.findViewById(R.id.tabStatus));
        View root = a.findViewById(android.R.id.content);
        int scrolls = countScrollViews(root);
        assertTrue("six tab pages should each be scrollable, got " + scrolls, scrolls >= 6);

        assertEquals(View.VISIBLE, a.findViewById(R.id.pageStatus).getVisibility());
        assertEquals(View.GONE, a.findViewById(R.id.pagePad).getVisibility());
        assertEquals(View.GONE, a.findViewById(R.id.pageDiag).getVisibility());
    }

    @Test
    public void shoulderKeysCycleTabsBothWays() {
        Activity a = Robolectric.buildActivity(MainActivity.class).setup().get();

        press(a, KeyEvent.KEYCODE_BUTTON_R1);
        assertEquals(View.VISIBLE, a.findViewById(R.id.pagePad).getVisibility());

        for (int i = 0; i < 4; i++) press(a, KeyEvent.KEYCODE_BUTTON_R1);
        assertEquals("5 次 R1 应到最右页签", View.VISIBLE, a.findViewById(R.id.pageDiag).getVisibility());

        press(a, KeyEvent.KEYCODE_BUTTON_R1);
        assertEquals("最右再按 R1 应循环到最左", View.VISIBLE, a.findViewById(R.id.pageStatus).getVisibility());

        press(a, KeyEvent.KEYCODE_BUTTON_L1);
        assertEquals("最左按 L1 应循环到最右", View.VISIBLE, a.findViewById(R.id.pageDiag).getVisibility());
    }

    @Test
    public void duplicateShoulderEventsDoNotSkipTabs() {
        Activity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        // 物理 + 虚拟手柄重复上报同一按键：两次紧挨着的 R1 只应前进一个页签
        send(a, KeyEvent.KEYCODE_BUTTON_R1);
        send(a, KeyEvent.KEYCODE_BUTTON_R1);
        assertEquals(View.VISIBLE, a.findViewById(R.id.pagePad).getVisibility());
        assertEquals(View.GONE, a.findViewById(R.id.pageGyro).getVisibility());
    }

    @Test
    public void ghostConfirmAfterDpadIsSuppressed() {
        Activity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        long now = android.os.SystemClock.uptimeMillis();
        a.dispatchKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_DPAD_DOWN, 0));
        // 方向键之后紧跟的“幽灵确认”要由界面吃掉
        boolean ghost = a.dispatchKeyEvent(new KeyEvent(now, now + 10, KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_BUTTON_A, 0));
        assertTrue(ghost);
    }

    @Test
    public void landscapeSidePaddingIsSymmetricAndRoomy() {
        Activity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        View root = a.findViewById(R.id.rootLand);
        assertNotNull("横屏根布局应有 id rootLand", root);
        int dp = Math.round(28 * a.getResources().getDisplayMetrics().density);
        assertEquals("左右留白必须一致", root.getPaddingLeft(), root.getPaddingRight());
        assertTrue("左右留白至少 28dp", root.getPaddingLeft() >= dp);
    }

    private void press(Activity a, int code) {
        // 真机上两次按键间隔远大于 250ms 去重窗口，这里推进虚拟时钟模拟
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(400));
        send(a, code);
    }

    private void send(Activity a, int code) {
        long now = android.os.SystemClock.uptimeMillis();
        a.dispatchKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0));
        a.dispatchKeyEvent(new KeyEvent(now, now + 1, KeyEvent.ACTION_UP, code, 0));
    }

    private int countScrollViews(View v) {
        if (v instanceof ScrollView) return 1;
        if (v instanceof ViewGroup) {
            int n = 0;
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) n += countScrollViews(g.getChildAt(i));
            return n;
        }
        return 0;
    }
}
