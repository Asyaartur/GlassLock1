package com.glasslock;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.DisplayMetrics;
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
            "uniform shader bg;\n" +
            "uniform float2 center;\n" +
            "uniform float radius;\n" +
            "uniform float press;\n" +
            "float3 sat(float3 c, float s) {\n" +
            "  float l = dot(c, float3(0.299, 0.587, 0.114));\n" +
            "  return mix(float3(l), c, s);\n" +
            "}\n" +
            "half4 main(float2 p) {\n" +
            "  float2 q = p - center;\n" +
            "  float d = length(q);\n" +
            "  if (d > radius + 14.0) return half4(0.0);\n" +
            "  float sh = (1.0 - smoothstep(radius - 6.0, radius + 12.0, length(q - float2(0.0, 5.0)))) * 0.20;\n" +
            "  float cov = clamp(radius - d + 0.5, 0.0, 1.0);\n" +
            "  float3 gc = float3(0.0);\n" +
            "  float ga = 0.0;\n" +
            "  if (cov > 0.0) {\n" +
            "    float t = clamp(d / radius, 0.0, 1.0);\n" +
            "    float2 dir = q / max(d, 0.001);\n" +
            "    float t4 = t * t * t * t;\n" +
            "    float2 uv = center + q * (0.86 + 0.55 * t4);\n" +
            "    float disp = 1.0 + 7.0 * t4;\n" +
            "    float3 c;\n" +
            "    c.r = bg.eval(uv + dir * disp).r;\n" +
            "    c.g = bg.eval(uv).g;\n" +
            "    c.b = bg.eval(uv - dir * disp).b;\n" +
            "    c = sat(c, 1.35) * 1.10 + 0.03;\n" +
            "    c = mix(c, float3(1.0), 0.07 + 0.38 * press);\n" +
            "    float2 hc = (q - float2(-0.30, -0.38) * radius) / (radius * 0.55);\n" +
            "    c += 0.16 * exp(-dot(hc, hc));\n" +
            "    c += 0.10 * smoothstep(0.70, 1.0, t);\n" +
            "    float rw = max(1.4, radius * 0.035);\n" +
            "    float rim = smoothstep(radius - rw * 2.0, radius - rw * 0.5, d);\n" +
            "    float2 L = normalize(float2(-0.55, -0.83));\n" +
            "    float s1 = pow(max(dot(dir, L), 0.0), 2.0);\n" +
            "    float s2 = pow(max(dot(dir, -L), 0.0), 2.0);\n" +
            "    c += rim * (0.95 * s1 + 0.55 * s2 + 0.16);\n" +
            "    c -= 0.05 * smoothstep(0.5, 0.95, t) * (1.0 - s1) * (1.0 - rim);\n" +
            "    c = clamp(c, 0.0, 1.0);\n" +
            "    float a = 0.90 + 0.10 * press;\n" +
            "    gc = c * a * cov;\n" +
            "    ga = a * cov;\n" +
            "  }\n" +
            "  float oa = ga + sh * (1.0 - ga);\n" +
            "  return half4(half3(gc), half(oa));\n" +
            "}\n";

    private final Listener listener;
    private final RuntimeShader[] shaders = new RuntimeShader[12];
    private final Paint[] paints = new Paint[12];
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix matrix = new Matrix();
    private final int[] loc = new int[2];
    private final float[] pos = new float[12];
    private final float[] vel = new float[12];
    private final float[] target = new float[12];
    private final String cancelLabel, deleteLabel;
    private BitmapShader bgShader;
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
        Bitmap b = GlassBackdrop.detail(getContext());
        bgShader = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        for (int i = 0; i < 11; i++) {
            RuntimeShader rs = new RuntimeShader(AGSL);
            rs.setInputShader("bg", bgShader);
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

    private void updateBackdropMatrix(Bitmap b) {
        getLocationOnScreen(loc);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        float sw = dm.widthPixels, sh = dm.heightPixels;
        float s = Math.max(sw / b.getWidth(), sh / b.getHeight());
        matrix.reset();
        matrix.postScale(s, s);
        matrix.postTranslate((sw - b.getWidth() * s) / 2f - loc[0],
                (sh - b.getHeight() * s) / 2f - loc[1]);
        bgShader.setLocalMatrix(matrix);
    }

    private float cx(int i) { return x0 + (i % 3) * cs + cs / 2f; }
    private float cy(int i) { return y0 + (i / 3) * cs + cs / 2f; }

    @Override
    protected void onDraw(Canvas canvas) {
        if (bgShader == null) return;
        layoutGrid();
        updateBackdropMatrix(GlassBackdrop.detail(getContext()));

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
            float r = radius * (1f + 0.14f * pos[i]);
            RuntimeShader rs = shaders[i];
            rs.setFloatUniform("center", cx, cy);
            rs.setFloatUniform("radius", r);
            rs.setFloatUniform("press", Math.min(1f, p));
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
