package com.henry.gyrofuse;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

/** 让弹窗在浅色/深色模式下都用当前主题的卡片色，并支持手柄 A/B 确认/返回 */
public final class Ui {

    private Ui() { }

    public static AlertDialog.Builder builder(Activity a) {
        return new AlertDialog.Builder(a);
    }

    /** 额外的按键处理（例如下拉对话框的方向键导航），返回 true 表示已消费 */
    public interface KeyHandler { boolean onKey(DialogInterface d, int keyCode, KeyEvent e); }

    public static void styleDialog(Activity a, Dialog d) {
        styleDialog(a, d, null);
    }

    public static void styleDialog(Activity a, Dialog d, final KeyHandler extra) {
        if (d == null) return;
        Window w = d.getWindow();
        if (w != null) {
            float den = a.getResources().getDisplayMetrics().density;
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(ThemeManager.card(a));
            bg.setCornerRadius(18 * den);
            // 保留内容内边距，否则文字会贴到对话框边缘
            bg.setPadding((int) (4 * den), (int) (8 * den), (int) (4 * den), (int) (4 * den));
            w.setBackgroundDrawable(bg);
            // 关掉系统强制深色：某些系统（如 HyperOS）在深色系统下会把对话框反色，
            // 白字 + 我们自定义的白色卡片背景 = 看不见。App 已经自己管理深浅色。
            if (Build.VERSION.SDK_INT >= 29) w.getDecorView().setForceDarkAllowed(false);
        }
        // 标题/正文跟随当前主题，不依赖系统对话框主题
        int titleId = a.getResources().getIdentifier("alertTitle", "id", "android");
        if (titleId != 0) {
            View t = d.findViewById(titleId);
            if (t instanceof TextView) ((TextView) t).setTextColor(ThemeManager.text(a));
        }
        View msg = d.findViewById(android.R.id.message);
        if (msg instanceof TextView) ((TextView) msg).setTextColor(ThemeManager.text(a));
        if (d instanceof AlertDialog) {
            AlertDialog ad = (AlertDialog) d;
            int accent = ThemeManager.accentColor(a);
            Button b1 = ad.getButton(DialogInterface.BUTTON_POSITIVE);
            Button b2 = ad.getButton(DialogInterface.BUTTON_NEGATIVE);
            Button b3 = ad.getButton(DialogInterface.BUTTON_NEUTRAL);
            if (b1 != null) b1.setTextColor(accent);
            if (b2 != null) b2.setTextColor(accent);
            if (b3 != null) b3.setTextColor(accent);
        }
        // 弹窗打开时按键事件由弹窗窗口处理，这里单独支持 A=确认 / B=返回（可交换）
        final boolean swap = Config.load(a).swapAB;
        d.setOnKeyListener((dlg, keyCode, ev) -> {
            if (extra != null && extra.onKey(dlg, keyCode, ev)) return true;
            boolean aOrB = keyCode == KeyEvent.KEYCODE_BUTTON_A
                    || keyCode == KeyEvent.KEYCODE_BUTTON_B;
            boolean center = keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                    || keyCode == KeyEvent.KEYCODE_ENTER;
            if (!aOrB && !center) return false;
            if (ev.getAction() != KeyEvent.ACTION_DOWN) return true;
            if (ev.getRepeatCount() > 0) return true;
            boolean back = aOrB && (swap
                    ? keyCode == KeyEvent.KEYCODE_BUTTON_A
                    : keyCode == KeyEvent.KEYCODE_BUTTON_B);
            if (back) {
                dlg.dismiss();
                return true;
            }
            Window dw = d.getWindow();
            View focus = dw == null ? null : dw.getDecorView().findFocus();
            performConfirm(a, focus);
            return true;
        });
    }

    // ------------------------------------------------------------
    // 手柄友好的下拉选择
    //
    // 系统 Spinner 的下拉弹层在触摸模式下用十字键上下移动时会被框架当成
    // 点击处理，一按方向键就直接选中。这里不用系统弹层，改成我们自己的
    // 单选对话框：方向键只移动焦点，A（或点击）才确认，B 取消。

    public interface ChoiceListener { void onChoice(int index); }

    /** Spinner → 对话框标题。AdapterView 禁止 setOnClickListener，确认键由这里分发。 */
    private static final java.util.WeakHashMap<View, CharSequence> choiceTitles =
            new java.util.WeakHashMap<>();

    /** 把 Spinner 的点击/确认交给自定义单选对话框（保留 Spinner 只做当前值显示） */
    public static void bindChoice(final Activity a, final Spinner sp, final CharSequence title) {
        bindChoice(a, sp, title, null);
    }

    public static void bindChoice(final Activity a, final Spinner sp, final CharSequence title,
                                  final ChoiceListener listener) {
        choiceTitles.put(sp, title);
        // 吃掉触摸事件，禁止系统 Spinner 弹层；抬起时打开自定义对话框
        sp.setOnTouchListener((v, e) -> {
            if (e.getAction() == MotionEvent.ACTION_UP) {
                showChoice(a, sp, title, listener);
            }
            return true;
        });
    }

    public static boolean hasChoice(View v) {
        return v instanceof Spinner && choiceTitles.containsKey(v);
    }

    /** 手柄 A/确认键：Spinner 打开自定义对话框，其它控件保持 performClick */
    public static void performConfirm(Activity a, View focus) {
        if (focus == null) return;
        if (focus instanceof Spinner && choiceTitles.containsKey(focus)) {
            showChoice(a, (Spinner) focus, choiceTitles.get(focus), null);
            return;
        }
        if (focus.isEnabled() && focus.isClickable()) focus.performClick();
    }

    public static void showChoice(final Activity a, final Spinner sp, final CharSequence title) {
        showChoice(a, sp, title, null);
    }

    public static void showChoice(final Activity a, final Spinner sp, final CharSequence title,
                                  final ChoiceListener listener) {
        if (!(sp.getAdapter() instanceof ArrayAdapter)) return;
        final ArrayAdapter<?> adapter = (ArrayAdapter<?>) sp.getAdapter();
        final int count = adapter.getCount();
        if (count == 0) return;
        CharSequence[] items = new CharSequence[count];
        for (int i = 0; i < count; i++) items[i] = String.valueOf(adapter.getItem(i));
        showList(a, title, items, sp.getSelectedItemPosition(), idx -> {
            if (listener != null) listener.onChoice(idx);
            else sp.setSelection(idx);
        });
    }

    /**
     * 通用单选列表（下拉菜单、横屏方向等）。自己画行，文字颜色不依赖系统对话框主题，
     * 避免浅色模式下被某些系统强制反色导致看不清。
     * 触摸：单击直接选中、可滑动；手柄：方向键移高亮、A 确认、B 取消。
     */
    public static void showList(final Activity a, final CharSequence title,
                                final CharSequence[] items, int selected,
                                final ChoiceListener listener) {
        final int count = items.length;
        if (count == 0) return;

        final float d = a.getResources().getDisplayMetrics().density;
        final int accent = ThemeManager.accentColor(a);
        final int textColor = ThemeManager.text(a);
        final int sel = Math.max(0, Math.min(count - 1, selected));

        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Math.round(10 * d), Math.round(6 * d),
                Math.round(10 * d), Math.round(6 * d));

        final AlertDialog dlg = builder(a)
                .setTitle(title)
                .setNegativeButton(R.string.btn_cancel, null)
                .create();

        final TextView[] rows = new TextView[count];
        for (int i = 0; i < count; i++) {
            TextView row = new TextView(a);
            row.setText(items[i]);
            row.setTextSize(16);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinHeight(Math.round(48 * d));
            row.setPadding(Math.round(16 * d), 0, Math.round(16 * d), 0);
            row.setFocusable(true);
            // 注意：不要 focusableInTouchMode。它为手柄设焦点，但触摸时第一次点击
            // 只会把焦点给这一行，需要再点一次才选中；触摸应该单击直接生效。
            row.setClickable(true);
            row.setTextColor(i == sel ? accent : textColor);
            row.setBackground(rowBackground(a, i == sel));
            final int idx = i;
            row.setOnClickListener(v -> {
                dlg.dismiss();
                if (listener != null) listener.onChoice(idx);
            });
            rows[i] = row;
            col.addView(row, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
        }

        ScrollView sc = new ScrollView(a);
        sc.setFillViewport(false);
        sc.addView(col);
        dlg.setView(sc);

        // 高亮用 state_selected 画，不依赖焦点是否成功（不同系统/测试环境焦点行为不一致）
        final int[] highlight = { sel };
        final Runnable paintHighlight = () -> {
            for (int i = 0; i < count; i++) rows[i].setSelected(i == highlight[0]);
            rows[highlight[0]].requestFocus();   // 尽量给焦点，键盘/无障碍更友好
        };

        KeyHandler nav = (dial, keyCode, ev) -> {
            boolean aOrB = keyCode == KeyEvent.KEYCODE_BUTTON_A
                    || keyCode == KeyEvent.KEYCODE_BUTTON_B;
            boolean center = keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                    || keyCode == KeyEvent.KEYCODE_ENTER;
            if (ev.getAction() != KeyEvent.ACTION_DOWN) {
                return aOrB || center;   // 抬起也吞掉，避免 Dialog 再处理一次
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                int idx = highlight[0] + (keyCode == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1);
                if (idx < 0) idx = 0;
                if (idx >= count) idx = count - 1;
                highlight[0] = idx;
                paintHighlight.run();
                return true;
            }
            if (!aOrB && !center) return false;
            if (ev.getRepeatCount() > 0) return true;
            boolean back = aOrB && (Config.load(a).swapAB
                    ? keyCode == KeyEvent.KEYCODE_BUTTON_A
                    : keyCode == KeyEvent.KEYCODE_BUTTON_B);
            if (back) {
                dlg.dismiss();
                return true;
            }
            int pick = highlight[0];
            dlg.dismiss();
            if (listener != null) listener.onChoice(pick);
            return true;
        };

        dlg.setOnShowListener(x -> rows[highlight[0]].post(paintHighlight));
        dlg.show();
        styleDialog(a, dlg, nav);
    }

    /** 选中行用强调色微底，焦点行用强调色描边，方向键移动时一眼能看出停在哪 */
    private static Drawable rowBackground(Activity a, boolean selected) {
        float d = a.getResources().getDisplayMetrics().density;
        int accent = ThemeManager.accentColor(a);

        GradientDrawable normal = new GradientDrawable();
        normal.setColor(selected
                ? Color.argb(38, Color.red(accent), Color.green(accent), Color.blue(accent))
                : Color.TRANSPARENT);
        normal.setCornerRadius(12 * d);

        GradientDrawable focused = new GradientDrawable();
        focused.setColor(ThemeManager.card(a));
        focused.setCornerRadius(12 * d);
        focused.setStroke(Math.round(2 * d), accent);

        StateListDrawable sl = new StateListDrawable();
        sl.addState(new int[]{android.R.attr.state_selected}, focused);
        sl.addState(new int[]{android.R.attr.state_focused}, focused);
        sl.addState(new int[]{}, normal);
        return sl;
    }
}
