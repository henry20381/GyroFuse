package com.henry.gyrofuse;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/**
 * 图标回归：确保自适应图标/前景矢量/旧版图标都能被解析，
 * 避免 VectorDrawable 语法错误导致桌面启动器加载图标时崩溃。
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class IconTest {

    private void inflateAndDraw(int id) {
        Context ctx = RuntimeEnvironment.getApplication();
        Drawable d = ctx.getDrawable(id);
        assertNotNull("drawable 未解析: " + id, d);
        Bitmap bmp = Bitmap.createBitmap(108, 108, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        d.setBounds(0, 0, 108, 108);
        d.draw(canvas); // 解析/绘制过程不应抛异常
        assertTrue(bmp.getWidth() == 108);
    }

    @Test
    public void adaptiveIconInflates() {
        inflateAndDraw(R.mipmap.ic_launcher);
        inflateAndDraw(R.mipmap.ic_launcher_round);
    }

    @Test
    public void foregroundAndLegacyIconInflate() {
        inflateAndDraw(R.drawable.ic_launcher_foreground);
    }

    /** 绿色手柄必须离开图标边缘，不能像 1.2.4 那样撑满整个前景层 */
    @Test
    public void foregroundIsInsetFromIconEdges() {
        Context ctx = RuntimeEnvironment.getApplication();
        Drawable d = ctx.getDrawable(R.drawable.ic_launcher_foreground);
        assertNotNull(d);
        assertTrue("前景应为内缩(inset)绘制，留出图标边距", d instanceof android.graphics.drawable.InsetDrawable);

        android.graphics.Rect pad = new android.graphics.Rect();
        assertTrue("内缩 drawable 应报告 padding", d.getPadding(pad));
        int expected = Math.round(12 * ctx.getResources().getDisplayMetrics().density);
        assertTrue("左右内缩应约为 12dp，实际 " + pad.left + "/" + pad.right,
                Math.abs(pad.left - expected) <= 1 && Math.abs(pad.right - expected) <= 1);
        assertTrue("上下内缩应相同", Math.abs(pad.top - pad.left) <= 1);
    }
}
