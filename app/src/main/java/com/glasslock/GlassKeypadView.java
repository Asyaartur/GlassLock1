package com.glasslock;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RuntimeShader;
import android.graphics.drawable.Drawable;
import android.graphics.Typeface;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import java.lang.reflect.Method;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import java.util.Locale;

/**
 * 3x4 liquid-glass keypad.
 * Cells: 0..8 = digits 1..9, 9 = OK (bottom-left), 10 = digit 0, 11 = Cancel/Delete (bottom-right).
 */
class GlassKeypadView extends View {

    interface Listener { void onKey(int keyCode); }

    private static final String AGSL =
            "uniform float2 center;\n" +
            "uniform float radius;\n" +
            "uniform float press;\n" +
            "uniform float darken;\n" +
            "half4 main(float2 p) {\n" +
            "  float2 q = p - center;\n" +
            "  float d = length(q);\n" +
            "  if (d > radius + 16.0) return half4(0.0);\n" +
            "  float sh = (1.0 - smoothstep(radius - 4.0, radius + 14.0, length(q - float2(0.0, 6.0)))) * 0.22;\n" +
            "  float cov = clamp(radius - d + 0.5, 0.0, 1.0);\n" +
            "  float aw = 0.0;\n" +
            "  float ab = 0.0;\n" +
            "  if (cov > 0.0) {\n" +
            "    float t = clamp(d / radius, 0.0, 1.0);\n" +
            "    float2 dir = q / max(d, 0.001);\n" +
            "    float2 L = normalize(float2(-0.5, -0.85));\n" +
            "    float s1 = pow(max(dot(dir, L), 0.0), 2.0);\n" +
            "    float s2 = pow(max(dot(dir, -L), 0.0), 2.0);\n" +
            "    float ty = clamp(q.y / radius * 0.5 + 0.5, 0.0, 1.0);\n" +
            "    aw = 0.05 + 0.10 * (1.0 - ty);\n" +
            "    float band = smoothstep(0.78, 1.0, t);\n" +
            "    aw += band * (0.10 + 0.22 * s1 + 0.10 * s2);\n" +
            "    float rw = max(1.3, radius * 0.03);\n" +
            "    float rim = smoothstep(radius - rw * 2.0, radius - rw * 0.4, d);\n" +
            "    aw += rim * (0.10 + 0.50 * s1 + 0.25 * s2);\n" +
            "    float2 hc = (q - float2(-0.28, -0.40) * radius) / (radius * 0.50);\n" +
            "    aw += 0.12 * exp(-dot(hc, hc));\n" +
            "    aw += 0.22 * press;\n" +
            "    aw = clamp(aw, 0.0, 0.95);\n" +
            "    ab = clamp((0.08 + 0.10 * smoothstep(0.55, 1.0, t) * (1.0 - s1)) * (1.0 - rim) + darken, 0.0, 0.6);\n" +
            "  }\n" +
            "  float a1 = aw * cov;\n" +
            "  float a2 = ab * cov;\n" +
            "  float ga = a1 + a2 * (1.0 - a1);\n" +
            "  float oa = ga + sh * (1.0 - ga);\n" +
            "  return half4(half3(float3(a1)), half(oa));\n" +
            "}\n";

    private final Listener listener;
    private final RuntimeShader[] shaders = new RuntimeShader[12];
    private final Paint[] paints = new Paint[12];
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] pos = new float[12];
    private final float[] vel = new float[12];
    private final float[] target = new float[12];
    private final String cancelLabel, deleteLabel;
    // real backdrop blur (ViewRootImpl#createBackgroundBlurDrawable), one per key
    private final Drawable[] blur = new Drawable[12];
    private final float[] blurR = new float[12];
    private Method mRadius, mCorner, mColor;
    private boolean blurOk = false;
    private int downCell = -1;
    private int length = 0;
    private float cs, x0, y0, radius;

    GlassKeypadView(Context c, Listener l) {
        super(c);
        listener = l;
        boolean ru = "ru".equals(Locale.getDefault().getLanguage());
        cancelLabel = ru ? "Отменить" : "Cancel";
        deleteLabel = ru ? "Удалить" : "Delete";
        text.setColor(0xFFFFFFFF);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        setClickable(true);
    }

    void setLength(int n) {
        if (n != length) { length = n; invalidate(); }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        try {
            Object vri = XposedHelpers.callMethod(this, "getViewRootImpl");
            for (int i = 0; i < 11; i++) {
                Object d = XposedHelpers.callMethod(vri, "createBackgroundBlurDrawable");
                if (!(d instanceof Drawable)) continue;
                blur[i] = (Drawable) d;
                if (mRadius == null) {
                    mRadius = d.getClass().getMethod("setBlurRadius", int.class);
                    mCorner = d.getClass().getMethod("setCornerRadius", float.class);
                    mColor = d.getClass().getMethod("setColor", int.class);
                }
                mRadius.invoke(d, (int) (22 * getResources().getDisplayMetrics().density));
                mColor.invoke(d, 0x30000000);
            }
            blurOk = blur[0] != null;
        } catch (Throwable t) {
            blurOk = false;
            XposedBridge.log("GlassLock: backdrop blur unavailable: " + t);
        }
        XposedBridge.log("GlassLock: backdrop blur " + (blurOk ? "OK" : "NOT available (using plain glass)"));

        for (int i = 0; i < 11; i++) {
            RuntimeShader rs = new RuntimeShader(AGSL);
            rs.setFloatUniform("darken", blurOk ? 0f : 0.22f);
            shaders[i] = rs;
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShader(rs);
            paints[i] = p;
        }
    }

    private void layoutGrid() {
        cs = Math.min(getWidth() / 3f, getHeight() / 4f);
        x0 = (getWidth() - cs * 3f) / 2f;
        y0 = (getHeight() - cs * 4f) / 2f;
        radius = cs * 0.5f * 0.80f;
    }

    private float cx(int i) { return x0 + (i % 3) * cs + cs / 2f; }
    private float cy(int i) { return y0 + (i / 3) * cs + cs / 2f; }

    @Override
    protected void onDraw(Canvas canvas) {
        if (shaders[0] == null) return;
        layoutGrid();

        // spring animation: slight overshoot gives the "liquid" feel
        boolean moving = false;
        for (int i = 0; i < 12; i++) {
            float force = (target[i] - pos[i]) * 0.20f;
            vel[i] = (vel[i] + force) * 0.74f;
            pos[i] += vel[i];
            if (Math.abs(vel[i]) < 0.002f && Math.abs(target[i] - pos[i]) < 0.002f) {
                pos[i] = target[i];
                vel[i] = 0f;
            } else {
                moving = true;
            }
        }

        for (int i = 0; i < 11; i++) {
            float cx = cx(i), cy = cy(i);
            float p = Math.max(0f, Math.min(1.3f, pos[i]));
            float r = radius * (1f + 0.10f * pos[i]);
            RuntimeShader rs = shaders[i];
            rs.setFloatUniform("center", cx, cy);
            rs.setFloatUniform("radius", r);
            rs.setFloatUniform("press", Math.min(1f, p));
            drawBlur(canvas, i, cx, cy, r, Math.min(1f, p));
            canvas.drawRect(cx - r - 16, cy - r - 16, cx + r + 16, cy + r + 16, paints[i]);

            String label = i == 9 ? "OK" : String.valueOf(i == 10 ? 0 : i + 1);
            text.setTextSize(cs * (i == 9 ? 0.26f : 0.36f) * (1f + 0.16f * pos[i]));
            Paint.FontMetrics fm = text.getFontMetrics();
            canvas.drawText(label, cx, cy - (fm.ascent + fm.descent) / 2f, text);
        }

        // bottom-right: Cancel when nothing typed, Delete once a digit is typed
        text.setTextSize(cs * 0.20f * (1f + 0.10f * pos[11]));
        Paint.FontMetrics fm = text.getFontMetrics();
        canvas.drawText(length > 0 ? deleteLabel : cancelLabel, cx(11),
                cy(11) - (fm.ascent + fm.descent) / 2f, text);

        if (moving) postInvalidateOnAnimation();
    }

    private void drawBlur(Canvas canvas, int i, float cx, float cy, float r, float p) {
        Drawable d = blur[i];
        if (!blurOk || d == null) return;
        try {
            d.setBounds(Math.round(cx - r), Math.round(cy - r), Math.round(cx + r), Math.round(cy + r));
            if (Math.abs(blurR[i] - r) > 0.5f) { mCorner.invoke(d, r); blurR[i] = r; }
            mColor.invoke(d, ((int) (0x30 + 0x20 * p) << 24) | 0x101010);
            d.draw(canvas);
        } catch (Throwable t) {
            blurOk = false;
            XposedBridge.log("GlassLock: blur draw failed: " + t);
        }
    }

    private int hit(float x, float y) {
        if (cs <= 0) return -1;
        int col = (int) Math.floor((x - x0) / cs);
        int row = (int) Math.floor((y - y0) / cs);
        if (col < 0 || col > 2 || row < 0 || row > 3) return -1;
        return row * 3 + col;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downCell = hit(e.getX(), e.getY());
                if (downCell >= 0) {
                    target[downCell] = 1f;
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                if (downCell >= 0 && hit(e.getX(), e.getY()) != downCell) {
                    target[downCell] = 0f;
                    downCell = -1;
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (downCell >= 0) {
                    int cell = downCell;
                    target[cell] = 0f;
                    downCell = -1;
                    invalidate();
                    fire(cell);
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (downCell >= 0) target[downCell] = 0f;
                downCell = -1;
                invalidate();
                return true;
        }
        return super.onTouchEvent(e);
    }

    private void fire(int cell) {
        int code;
        if (cell == 9) code = KeyEvent.KEYCODE_ENTER;
        else if (cell == 11) code = length > 0 ? KeyEvent.KEYCODE_DEL : KeyEvent.KEYCODE_BACK;
        else if (cell == 10) code = KeyEvent.KEYCODE_0;
        else code = KeyEvent.KEYCODE_1 + cell;
        listener.onKey(code);
    }
}
