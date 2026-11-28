package com.henry.gyrofuse;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.util.concurrent.TimeUnit;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class LaunchTest {

    private void assertCommon(Activity a) {
        assertNotNull(a.findViewById(R.id.btnToggle));
        assertNotNull(a.findViewById(R.id.spMode));
        assertNotNull(a.findViewById(R.id.btnSelfTest));
        assertNotNull(a.findViewById(R.id.btnAbout));
        assertNotNull(a.findViewById(R.id.spCurve));
        assertNotNull(a.findViewById(R.id.curveView));
        assertNotNull(a.findViewById(R.id.sbSensX));
        assertNotNull(a.findViewById(R.id.sbSensY));
        assertNotNull(a.findViewById(R.id.tvLive));
        Spinner kind = a.findViewById(R.id.spKind);
        assertEquals(3, kind.getAdapter().getCount());
        assertEquals(4, ((Spinner) a.findViewById(R.id.spCurve)).getAdapter().getCount());
        assertEquals(480, ((SeekBar) a.findViewById(R.id.sbSens)).getMax());
        assertEquals(500, ((SeekBar) a.findViewById(R.id.sbSensX)).getMax());
    }

    @Test
    public void portraitStarts() {
        Activity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        assertCommon(a);
    }

    @Test
    public void pollerDoesNotCrash() {
        Activity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(3, TimeUnit.SECONDS);
        TextView tv = a.findViewById(R.id.tvShizuku);
        assertTrue(tv.getText().toString().startsWith("Shizuku："));
    }

    @Test
    public void configSerializes() {
        com.henry.gyrofuse.Config c = new com.henry.gyrofuse.Config();
        String cfg = c.toNativeConfig();
        assertTrue(cfg.contains("uhid_type=generic"));
        assertTrue(cfg.contains("gyro_mode=" + com.henry.gyrofuse.Config.GYRO_HOLD_L));
        assertTrue(cfg.contains("sens_x="));
        assertTrue(cfg.contains("curve=linear"));
        assertTrue(cfg.contains("yaw_axis=auto"));
        assertTrue(cfg.contains("grab=1"));
        assertTrue(cfg.contains("home_action=0"));
    }


    @Test
    public void newDefaults() {
        com.henry.gyrofuse.Config c = new com.henry.gyrofuse.Config();
        assertEquals(com.henry.gyrofuse.Config.KIND_GENERIC, c.kind);
        assertEquals(1.0f, c.sens, 0.001f);
        assertEquals(1.0f, c.sensX, 0.001f);
        assertEquals(1.0f, c.sensY, 0.001f);
        assertEquals(110f, c.maxRate, 0.001f);
        assertEquals(0.01f, c.deadzone, 0.001f);
        assertEquals(0.05f, c.smooth, 0.001f);
        assertEquals(0f, c.minOut, 0.001f);
        assertTrue(c.invertX);
        assertTrue(!c.override);
    }

    @Test
    public void stepButtonsAdjustSensitivityBy001() {
        Activity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        SeekBar sb = a.findViewById(R.id.sbSens);
        assertEquals(80, sb.getProgress());
        a.findViewById(R.id.btnSensPlus).performClick();
        assertEquals(81, sb.getProgress());
        assertEquals("×1.01", ((TextView) a.findViewById(R.id.tvSens)).getText().toString());
        a.findViewById(R.id.btnSensMinus).performClick();
        assertEquals(80, sb.getProgress());

        SeekBar dead = a.findViewById(R.id.sbDead);
        int d0 = dead.getProgress();
        a.findViewById(R.id.btnDeadPlus).performClick();
        assertEquals("死区一次 +0.01", d0 + 10, dead.getProgress());
    }

    @Test
    public void gyroResetRestoresDefaults() {
        Activity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        // 先改几项，确认按钮能把它们拉回默认
        a.findViewById(R.id.btnSensPlus).performClick();
        a.findViewById(R.id.btnRatePlus).performClick();
        a.findViewById(R.id.btnMinOutPlus).performClick();
        com.henry.gyrofuse.Config changed = com.henry.gyrofuse.Config.load(a);
        assertEquals(1.01f, changed.sens, 0.001f);
        assertEquals(111f, changed.maxRate, 0.001f);
        assertEquals(0.01f, changed.minOut, 0.001f);

        a.findViewById(R.id.btnGyroReset).performClick();
        AlertDialog d = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotNull("应弹出确认对话框", d);
        assertTrue(d.isShowing());
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        // AlertDialog 的按钮点击经由 Handler 投递，Robolectric 里要手动跑一下主线程队列
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        com.henry.gyrofuse.Config r = com.henry.gyrofuse.Config.load(a);
        assertEquals(1.0f, r.sens, 0.001f);
        assertEquals(1.0f, r.sensX, 0.001f);
        assertEquals(1.0f, r.sensY, 0.001f);
        assertEquals(110f, r.maxRate, 0.001f);
        assertEquals(0.01f, r.deadzone, 0.001f);
        assertEquals(0.05f, r.smooth, 0.001f);
        assertEquals(0f, r.minOut, 0.001f);
        assertEquals("×1.00", ((TextView) a.findViewById(R.id.tvSens)).getText().toString());
        assertEquals("关闭", ((TextView) a.findViewById(R.id.tvMinOut)).getText().toString());
    }


    @Test
    public void padBackAndSwapWork() {
        Context c = RuntimeEnvironment.getApplication();
        com.henry.gyrofuse.Config cfg = com.henry.gyrofuse.Config.load(c);
        cfg.swapAB = false;
        cfg.save(c);
        Activity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        long now = SystemClock.uptimeMillis();
        a.dispatchKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_B, 0));
        assertTrue("默认 B 是返回", a.isFinishing());

        com.henry.gyrofuse.Config cfg2 = com.henry.gyrofuse.Config.load(c);
        cfg2.swapAB = true;
        cfg2.save(c);
        Activity b = Robolectric.buildActivity(MainActivity.class).setup().get();
        long t = SystemClock.uptimeMillis();
        b.dispatchKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A, 0));
        assertTrue("交换后 A 是返回", b.isFinishing());
    }

    @Test
    public void curveViewRoundTrip() {
        Activity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        CurveView cv = a.findViewById(R.id.curveView);
        cv.setPoints("0,0;0.25,0.3;0.5,0.6;0.75,0.9;1,1");
        String out = cv.getPoints();
        assertTrue(out.startsWith("0,0;"));
        assertTrue(out.endsWith(";1,1"));
        assertTrue(out.contains("0.30") && out.contains("0.60") && out.contains("0.90"));
    }
}
