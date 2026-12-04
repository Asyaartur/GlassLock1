package com.glasslock;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.util.DisplayMetrics;

/** 3x4 keypad drawn with a liquid-glass AGSL shader over the blurred lockscreen wallpaper. */
class GlassKeypadView extends View {

    interface Listener { void onKey(int keyCode); }

    // Cells: 0..8 = digits 1..9, 9 = confirm, 10 = digit 0, 11 = backspace
    private static final String AGSL =
            "uniform shader bg;\n" +
            "uniform float2 center;\n" +
            "uniform float radius;\n" +
            "uniform float press;\n" +
            "half4 main(float2 p) {\n" +
            "  float2 q = p - center;\n" +
            "  float d = length(q);\n" +
            "  float cov = clamp(radius - d + 0.5, 0.0, 1.0);\n" +
            "  if (cov <= 0.0) return half4(0.0);\n" +
            "  float t = clamp(d / radius, 0.0, 1.0);\n" +
            "  float2 dir = q / max(d, 0.001);\n" +
            "  float bend = t * t * t;\n" +
            "  float2 uv = p - dir * bend * radius * 0.45;\n" +
            "  float ca = bend * 2.5;\n" +
            "  float3 c;\n" +
            "  c.r = bg.eval(uv + dir * ca).r;\n" +
            "  c.g = bg.eval(uv).g;\n" +
            "  c.b = bg.eval(uv - dir * ca).b;\n" +
            "  c = mix(c, float3(1.0), 0.14 + 0.18 * press);\n" +
            "  c += 0.05 * (1.0 - t);\n" +
            "  float rim = smoothstep(radius - 4.0, radius - 0.5, d);\n" +
            "  float2 L = normalize(float2(-0.6, -0.8));\n" +
            "  float s1 = pow(max(dot(dir, L), 0.0), 3.0);\n" +
            "  float s2 = pow(max(dot(dir, -L), 0.0), 3.0);\n" +
            "  c += float3(1.0) * rim * (0.75 * s1 + 0.35 * s2 + 0.12);\n" +
            "  c -= 0.06 * smoothstep(0.55, 1.0, t) * (1.0 - s1);\n" +
            "  c = clamp(c, 0.0, 1.0);\n" +
            "  float a = cov * (0.85 + 0.15 * press);\n" +
            "  return half4(half3(c * a), half(a));\n" +
            "}\n";

    private final Listener listener;
    private final float dp;
    private final RuntimeShader[] shaders = new RuntimeShader[12];
    private final Paint[] paints = new Paint[12];
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint icon = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path iconPath = new Path();
    private final Matrix matrix = new Matrix();
    private final int[] loc = new int[2];
    private final float[] press = new float[12];
    private final float[] target = new float[12];
    private BitmapShader bgShader;
    private int downCell = -1;
    private int length = 0;
    private float cs, x0, y0, radius;

    GlassKeypadView(Context c, Listener l) {
        super(c);
        listener = l;
        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        dp = dm.density;
        text.setColor(0xFFFFFFFF);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        icon.setColor(0xFFFFFFFF);
        icon.setStyle(Paint.Style.STROKE);
        icon.setStrokeWidth(2f * dp);
        icon.setStrokeCap(Paint.Cap.ROUND);
        icon.setStrokeJoin(Paint.Join.ROUND);
        setClickable(true);
    }

    void setLength(int n) {
        if (n != length) { length = n; invalidate(); }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        Bitmap b = GlassBackdrop.get(getContext());
        bgShader = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        for (int i = 0; i < 12; i++) {
            if (i == 9 || i == 11) continue;
            RuntimeShader rs = new RuntimeShader(AGSL);
            rs.setInputShader("bg", bgShader);
            shaders[i] = rs;
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShader(rs);
            paints[i] = p;
        }
    }

    private void layoutGrid() {
        int w = getWidth(), h = getHeight();
        cs = Math.min(w / 3f, h / 4f);
        x0 = (w - cs * 3f) / 2f;
        y0 = (h - cs * 4f) / 2f;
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
        // Keep the shader's coordinate system aligned with the screen so the glass shows
        // the right slice of wallpaper.
        Bitmap b = GlassBackdrop.get(getContext());
        updateBackdropMatrix(b);

        boolean moving = false;
        for (int i = 0; i < 12; i++) {
            float diff = target[i] - press[i];
            if (Math.abs(diff) > 0.002f) {
                press[i] += diff * 0.32f;
                moving = true;
            } else {
                press[i] = target[i];
            }
        }

        for (int i = 0; i < 12; i++) {
            float cx = cx(i), cy = cy(i), p = press[i];
            if (i == 9) { drawCheck(canvas, cx, cy); continue; }
            if (i == 11) { drawBackspace(canvas, cx, cy); continue; }

            float r = radius * (1f + 0.12f * p);
            RuntimeShader rs = shaders[i];
            rs.setFloatUniform("center", cx, cy);
            rs.setFloatUniform("radius", r);
            rs.setFloatUniform("press", p);
            canvas.drawRect(cx - r - 2, cy - r - 2, cx + r + 2, cy + r + 2, paints[i]);

            String label = String.valueOf(i == 10 ? 0 : i + 1);
            text.setTextSize(cs * 0.36f * (1f + 0.18f * p));
            Paint.FontMetrics fm = text.getFontMetrics();
            canvas.drawText(label, cx, cy - (fm.ascent + fm.descent) / 2f, text);
        }
        if (moving) postInvalidateOnAnimation();
    }

    private void drawBackspace(Canvas c, float cx, float cy) {
        if (length <= 0) return;
        float u = cs * 0.16f;
        iconPath.reset();
        iconPath.moveTo(cx - u, cy);
        iconPath.lineTo(cx - u * 0.45f, cy - u * 0.7f);
        iconPath.lineTo(cx + u, cy - u * 0.7f);
        iconPath.lineTo(cx + u, cy + u * 0.7f);
        iconPath.lineTo(cx - u * 0.45f, cy + u * 0.7f);
        iconPath.close();
        iconPath.moveTo(cx - u * 0.1f, cy - u * 0.3f);
        iconPath.lineTo(cx + u * 0.5f, cy + u * 0.3f);
        iconPath.moveTo(cx + u * 0.5f, cy - u * 0.3f);
        iconPath.lineTo(cx - u * 0.1f, cy + u * 0.3f);
        c.drawPath(iconPath, icon);
    }

    private void drawCheck(Canvas c, float cx, float cy) {
        if (length < 4) return;
        float u = cs * 0.17f;
        iconPath.reset();
        iconPath.moveTo(cx - u * 0.8f, cy);
        iconPath.lineTo(cx - u * 0.2f, cy + u * 0.6f);
        iconPath.lineTo(cx + u * 0.8f, cy - u * 0.6f);
        c.drawPath(iconPath, icon);
    }

    private int hit(float x, float y) {
        if (cs <= 0) return -1;
        int col = (int) Math.floor((x - x0) / cs);
        int row = (int) Math.floor((y - y0) / cs);
        if (col < 0 || col > 2 || row < 0 || row > 3) return -1;
        int i = row * 3 + col;
        if (i == 9 && length < 4) return -1;
        if (i == 11 && length <= 0) return -1;
        return i;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                downCell = hit(e.getX(), e.getY());
                if (downCell >= 0) {
                    target[downCell] = 1f;
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    invalidate();
                }
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                int h = hit(e.getX(), e.getY());
                if (h != downCell && downCell >= 0) {
                    target[downCell] = 0f;
                    downCell = -1;
                    invalidate();
                }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                if (downCell >= 0) {
                    int cell = downCell;
                    target[cell] = 0f;
                    downCell = -1;
                    invalidate();
                    fire(cell);
                }
                return true;
            }
            case MotionEvent.ACTION_CANCEL: {
                if (downCell >= 0) target[downCell] = 0f;
                downCell = -1;
                invalidate();
                return true;
            }
        }
        return super.onTouchEvent(e);
    }

    private void fire(int cell) {
        int code;
        if (cell == 9) code = KeyEvent.KEYCODE_ENTER;
        else if (cell == 11) code = KeyEvent.KEYCODE_DEL;
        else if (cell == 10) code = KeyEvent.KEYCODE_0;
        else code = KeyEvent.KEYCODE_1 + cell;
        listener.onKey(code);
    }
}
