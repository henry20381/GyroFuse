package com.henry.gyrofuse;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.KeyEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

/**
 * 下拉菜单回归：十字键上下只移动焦点，不会自动确认；必须点选（A 键）才生效。
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ChoiceDialogTest {

    @Test
    public void dpadDoesNotConfirmButClickDoes() {
        Activity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        Spinner sp = a.findViewById(R.id.spKind);
        int before = sp.getSelectedItemPosition();

        // 手柄 A（确认）作用在当前焦点 Spinner 上：打开我们自己的单选对话框
        assertTrue("Spinner 应绑定自定义单选", Ui.hasChoice(sp));
        Ui.performConfirm(a, sp);
        AlertDialog dlg = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotNull("应弹出自定义单选对话框", dlg);
        assertTrue(dlg.isShowing());

        // 方向键只移动焦点，不能确认，也不能关闭对话框
        long now = android.os.SystemClock.uptimeMillis();
        dlg.dispatchKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_DPAD_DOWN, 0));
        assertTrue("方向键不应关闭对话框", dlg.isShowing());
        assertEquals("方向键不应改变当前值", before, sp.getSelectedItemPosition());

        // 明确点选第二项才生效
        LinearLayout col = findColumn(dlg.findViewById(android.R.id.custom));
        assertNotNull(col);
        int pick = before == 1 ? 0 : 1;
        col.getChildAt(pick).performClick();

        assertFalse("点选后对话框关闭", dlg.isShowing());
        assertEquals(pick, sp.getSelectedItemPosition());
        assertEquals(ORDER[pick], com.henry.gyrofuse.Config.load(a).kind);
    }

    @Test
    public void dpadMovesHighlightAndAConfirms() {
        Activity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        Spinner sp = a.findViewById(R.id.spKind);
        int before = sp.getSelectedItemPosition();

        Ui.performConfirm(a, sp);
        AlertDialog dlg = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotNull(dlg);
        LinearLayout col = findColumn(dlg.findViewById(android.R.id.custom));
        assertNotNull(col);

        // 触摸行不能是 focusableInTouchMode，否则手指第一次点只会给焦点、要再点一次
        for (int i = 0; i < col.getChildCount(); i++) {
            assertFalse("触摸应单击直接选中", col.getChildAt(i).isFocusableInTouchMode());
        }

        long now = android.os.SystemClock.uptimeMillis();
        dlg.dispatchKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_DPAD_UP, 0));
        assertTrue("方向键不应关闭对话框", dlg.isShowing());
        assertEquals("方向键不应改变当前值", before, sp.getSelectedItemPosition());
        assertTrue("高亮应上移一行", col.getChildAt(before - 1).isSelected());

        int pick = before - 1;
        dlg.dispatchKeyEvent(new KeyEvent(now, now + 1, KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_BUTTON_A, 0));
        assertFalse("A 确认后关闭", dlg.isShowing());
        assertEquals(pick, sp.getSelectedItemPosition());
        assertEquals(ORDER[pick], com.henry.gyrofuse.Config.load(a).kind);
    }

    @Test
    public void lightModeDialogUsesThemeColors() {
        android.content.Context c = org.robolectric.RuntimeEnvironment.getApplication();
        ThemeManager.mode = ThemeManager.MODE_LIGHT;
        ThemeManager.save(c);
        Activity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        assertFalse(ThemeManager.isDark(a));

        Spinner sp = a.findViewById(R.id.spKind);
        Ui.performConfirm(a, sp);
        AlertDialog dlg = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotNull(dlg);

        int text = ThemeManager.text(a);
        int accent = ThemeManager.accentColor(a);
        int titleId = a.getResources().getIdentifier("alertTitle", "id", "android");
        TextView title = dlg.findViewById(titleId);
        assertNotNull("标题应存在", title);
        assertEquals("浅色模式下标题必须是深色", text, title.getCurrentTextColor());

        LinearLayout col = findColumn(dlg.findViewById(android.R.id.custom));
        assertNotNull(col);
        int sel = sp.getSelectedItemPosition();
        for (int i = 0; i < col.getChildCount(); i++) {
            assertEquals("第 " + i + " 行文字颜色", i == sel ? accent : text,
                    ((TextView) col.getChildAt(i)).getCurrentTextColor());
        }
    }

    /** 对话框自定义视图里包了 ScrollView，递归找到装选项的纵向 LinearLayout */
    private static LinearLayout findColumn(View v) {
        if (v instanceof LinearLayout) return (LinearLayout) v;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                LinearLayout r = findColumn(g.getChildAt(i));
                if (r != null) return r;
            }
        }
        return null;
    }

    /** 与 MainActivity.KIND_ORDER 保持一致 */
    private static final int[] ORDER = {
            com.henry.gyrofuse.Config.KIND_SWITCH,
            com.henry.gyrofuse.Config.KIND_DS4,
            com.henry.gyrofuse.Config.KIND_GENERIC
    };
}
