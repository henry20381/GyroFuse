package com.henry.gyrofuse;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import java.util.Locale;

/**
 * 自定义摇杆响应曲线编辑器：三个控制点（x 固定在 25%/50%/75%），上下拖动。
 * 端点固定为 (0,0) 与 (1,1)，保证静止=0、满偏=满偏。
 */
public class CurveView extends View {

    public interface Listener { void onCurveChanged(String points); }

    private static final float[] XS = {0.25f, 0.5f, 0.75f};

    private final float[] ys = {0.40f, 0.65f, 0.85f};
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint axisPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final float density;
    private int active = -1;
    private Listener listener;
    private boolean editable = true;
    private int gridColor = 0xFF262B36;
    private int axisColor = 0xFF3A4150;
    private int accentColor = 0xFF4ADE80;
    private int labelColor = 0xFF9AA4B2;

    public CurveView(Context c) { this(c, null); }

    public CurveView(Context c, AttributeSet a) {
        super(c, a);
        density = c.getResources().getDisplayMetrics().density;

        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(density);
        gridPaint.setColor(gridColor);

        axisPaint.setStyle(Paint.Style.STROKE);
        axisPaint.setStrokeWidth(1.5f * density);
        axisPaint.setColor(axisColor);

        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(2.5f * density);
        linePaint.setColor(accentColor);

        dotPaint.setStyle(Paint.Style.FILL);
        dotPaint.setColor(accentColor);

        textPaint.setColor(labelColor);
        textPaint.setTextSize(10 * density);
    }

    public void setListener(Listener l) { listener = l; }

    /** 由 Activity 按当前主题注入颜色 */
    public void setColors(int grid, int axis, int accent, int label) {
        gridColor = grid;
        axisColor = axis;
        accentColor = accent;
        labelColor = label;
        invalidate();
    }

    public void setEditable(boolean e) {
        editable = e;
        invalidate();
    }

    public void setPoints(String s) {
        if (s == null) return;
        try {
            float[] got = new float[3];
            int n = 0;
            for (String part : s.split(";")) {
                String[] xy = part.split(",");
                if (xy.length != 2) continue;
                float x = Float.parseFloat(xy[0].trim());
                float y = Float.parseFloat(xy[1].trim());
                if (x > 0.20f && x < 0.30f && n == 0) got[0] = y;
                else if (x > 0.45f && x < 0.55f && n <= 1) got[1] = y;
                else if (x > 0.70f && x < 0.80f && n <= 2) got[2] = y;
                else continue;
                n++;
            }
            if (n == 3) {
                for (int i = 0; i < 3; i++) ys[i] = clamp(got[i]);
                invalidate();
            }
        } catch (Exception ignored) { }
    }

    public String getPoints() {
        return String.format(Locale.US, "0,0;%.2f,%.2f;%.2f,%.2f;%.2f,%.2f;1,1",
                XS[0], ys[0], XS[1], ys[1], XS[2], ys[2]);
    }

    private float clamp(float v) {
        if (v < 0.02f) return 0.02f;
        if (v > 0.98f) return 0.98f;
        return v;
    }

    private float pad() { return 18 * density; }
    private float plotW() { return getWidth() - pad() * 2; }
    private float plotH() { return getHeight() - pad() * 2; }
    private float sx(float x) { return pad() + x * plotW(); }
    private float sy(float y) { return pad() + (1 - y) * plotH(); }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        gridPaint.setColor(gridColor);
        axisPaint.setColor(axisColor);
        linePaint.setColor(accentColor);
        dotPaint.setColor(accentColor);
        textPaint.setColor(labelColor);
        float l = pad(), t = pad(), r = getWidth() - pad(), b = getHeight() - pad();

        for (int i = 0; i <= 4; i++) {
            float x = l + (r - l) * i / 4f;
            float y = t + (b - t) * i / 4f;
            canvas.drawLine(x, t, x, b, gridPaint);
            canvas.drawLine(l, y, r, y, gridPaint);
        }
        canvas.drawRect(l, t, r, b, axisPaint);

        path.reset();
        path.moveTo(sx(0), sy(0));
        for (int i = 0; i < 3; i++) path.lineTo(sx(XS[i]), sy(ys[i]));
        path.lineTo(sx(1), sy(1));
        canvas.drawPath(path, linePaint);

        for (int i = 0; i < 3; i++) {
            canvas.drawCircle(sx(XS[i]), sy(ys[i]), 7 * density, dotPaint);
            canvas.drawCircle(sx(XS[i]), sy(ys[i]), 7 * density, axisPaint);
        }

        String out = getContext().getString(R.string.curve_y_output);
        String in = getContext().getString(R.string.curve_x_input);
        canvas.drawText(out, l, t - 6 * density, textPaint);
        canvas.drawText(in, r - 46 * density, b + 14 * density, textPaint);
        if (!editable) {
            String hint = getContext().getString(R.string.curve_drag_hint);
            canvas.drawText(hint, l + 40 * density, t - 6 * density, textPaint);
        }
    }

    private boolean insidePlot(float x, float y) {
        float l = pad(), t = pad();
        return x >= l - 6 * density && x <= getWidth() - l + 6 * density
                && y >= t - 6 * density && y <= getHeight() - t + 6 * density;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!editable) return false;
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                if (!insidePlot(x, y)) return false;   /* 网格外：交给父级滚动 */
                /* 网格内：这段时间不要让 ScrollView 抢走手势 */
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                active = -1;
                float best = 44 * density;
                for (int i = 0; i < 3; i++) {
                    float d = Math.abs(x - sx(XS[i]));
                    if (d < best) { best = d; active = i; }
                }
                if (active >= 0) update(y);
                return true;
            }
            case MotionEvent.ACTION_MOVE:
                if (active >= 0) { update(y); return true; }
                return insidePlot(x, y);
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                if (active >= 0) {
                    active = -1;
                    if (listener != null) listener.onCurveChanged(getPoints());
                    return true;
                }
                break;
            default:
                break;
        }
        return super.onTouchEvent(e);
    }

    private void update(float touchY) {
        float y = 1f - (touchY - pad()) / plotH();
        y = clamp(y);
        // 保持单调递增，避免曲线回折
        if (active == 0) y = Math.min(y, ys[1]);
        else if (active == 1) { y = Math.max(y, ys[0]); y = Math.min(y, ys[2]); }
        else if (active == 2) y = Math.max(y, ys[1]);
        ys[active] = y;
        invalidate();
        if (listener != null) listener.onCurveChanged(getPoints());
    }
}
