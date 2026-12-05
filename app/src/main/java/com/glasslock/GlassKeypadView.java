package com.glasslock;

import android.content.Context;
import android.graphics.BitmapShader;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Shader;
import android.hardware.display.DisplayManager;
import android.graphics.Point;
import android.animation.ValueAnimator;
import android.graphics.Paint;
import android.graphics.RuntimeShader;
import android.graphics.Typeface;
import de.robv.android.xposed.XposedBridge;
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

    // Lens shader taken from OneGlass (LiquidGlass.LENS_SHADER), unchanged.
    private static final String LENS = """
uniform shader content;
uniform float2 size;
uniform float2 offset;
uniform float4 cornerRadii;
uniform float refractionHeight;
uniform float refractionAmount;
uniform float depthEffect;
uniform float4 toContent;
uniform float2 toContentT;
uniform float4 edge;
uniform float4 light;
uniform float4 glow;
uniform float4 dir;
uniform float3 face;
uniform float2 adapt;
uniform float lensK;
uniform float lensSide;
uniform float litPow;
uniform float2 cornerShape;
uniform float hairPow;
uniform float milk;
layout(color) uniform half4 tint;
float radiusAt(float2 coord, float4 radii) {
    if (coord.x >= 0.0) {
        if (coord.y <= 0.0) return radii.y;
        else return radii.z;
    } else {
        if (coord.y <= 0.0) return radii.x;
        else return radii.w;
    }
}
float sdRoundedRect(float2 coord, float2 halfSize, float radius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
    float outside = length(max(cornerCoord, 0.0)) - radius;
    float inside = min(max(cornerCoord.x, cornerCoord.y), 0.0);
    return outside + inside;
}
float2 gradSdRoundedRect(float2 coord, float2 halfSize, float radius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
    if (cornerCoord.x >= 0.0 || cornerCoord.y >= 0.0) {
        return sign(coord) * normalize(max(cornerCoord, 0.0));
    } else {
        float gradX = step(cornerCoord.y, cornerCoord.x);
        return sign(coord) * float2(gradX, 1.0 - gradX);
    }
}
float circleMap(float x) {
    if (lensK < 0.5) return 1.0 - sqrt(1.0 - x * x);
    return 1.0 - pow(max(1.0 - pow(x, lensK), 0.0), 1.0 / lensK);
}
half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 centeredCoord = (coord + offset) - halfSize;
    float radius = radiusAt(coord, cornerRadii);
    float sd = sdRoundedRect(centeredCoord, halfSize, radius);
    if (cornerShape.x > 2.01) {
        float cr = min(radius * cornerShape.y, min(halfSize.x, halfSize.y));
        float2 cq = abs(centeredCoord) - (halfSize - float2(cr));
        if (cq.x > 0.0 && cq.y > 0.0) {
            float cn = cornerShape.x;
            float cl = pow(pow(cq.x, cn) + pow(cq.y, cn), 1.0 / cn);
            float cg = sqrt(pow(cq.x, 2.0 * cn - 2.0) + pow(cq.y, 2.0 * cn - 2.0))
                    / pow(cl, cn - 1.0);
            sd = (cl - cr) / max(cg, 0.001);
        } else {
            sd = max(cq.x, cq.y) - cr;
        }
    }
    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
    float2 sdGrad = gradSdRoundedRect(centeredCoord, halfSize, gradRadius);
    float2 toMiddle = normalize(centeredCoord + float2(0.0001, 0.0001));
    float2 n = normalize(sdGrad + 0.5 * depthEffect * toMiddle);
    float lit = pow(abs(dot(n, dir.xy)), litPow > 0.5 ? litPow : 4.0);
    float side = pow(abs(n.x * dir.y - n.y * dir.x), hairPow > 0.5 ? hairPow : 4.0);
    float dl = glow.z * side * clamp(1.0 - abs(sd - edge.z) / max(edge.w, 0.001), 0.0, 1.0);
    if (sd > 0.5) return half4(0.0, 0.0, 0.0, half(dl));
    float t = max(-sd, 0.0);
    float2 p = halfSize - offset + centeredCoord / face.x;
    float sideK = lensSide > 0.5 ? mix(1.0, lensSide, abs(sdGrad.x)) : 1.0;
    float rh = refractionHeight * sideK;
    if (t < rh) {
        float d = circleMap(1.0 - t / rh) * refractionAmount * sideK;
        p += d * normalize(sdGrad + depthEffect * toMiddle);
    }
    half4 c = content.eval(float2(toContent.x * p.x + toContent.y * p.y + toContentT.x, toContent.z * p.x + toContent.w * p.y + toContentT.y));
    float ag = face.y * (1.0 + adapt.x);
    float ao = face.z * (1.0 + adapt.x) + adapt.y;
    c.rgb = half3(clamp(float3(c.rgb) * ag + ao * float(c.a), 0.0, float(c.a)));
    c.rgb = mix(c.rgb, tint.rgb * c.a, tint.a);
    float inside = clamp(0.5 - sd, 0.0, 1.0);
    if (t > glow.w) {
        c.rgb = mix(c.rgb, half3(c.a), half(milk));
        return c;
    }
    float g = glow.x * lit * exp(-t / max(glow.y, 0.001)) * light.w;
    c.rgb = c.a - (c.a - c.rgb) * half(1.0 - g);
    float w = mix(light.x, 1.0, lit) * clamp(1.0 - abs(t - edge.x) / max(edge.y, 0.001), 0.0, 1.0) * light.w;
    half3 bright = half3(clamp(float3(c.rgb) * light.y + light.z * float(c.a), 0.0, float(c.a)));
    c.rgb = mix(c.rgb, bright, half(w));
    c.rgb *= half(1.0 - dl);
    c.rgb = mix(c.rgb, half3(c.a), half(milk));
    return mix(half4(0.0, 0.0, 0.0, half(dl)), c, half(inside));
}
""";

    private static final String[] LAT = {"ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ"};
    private static final String[] RU = {"АБВГ", "ДЕЖЗ", "ИЙКЛ", "МНОП", "РСТУ", "ФХЦЧ", "ШЩЪЫ", "ЬЭЮЯ"};

    private final Listener listener;
    private final Paint letters = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final boolean ruLocale;
    private final RuntimeShader[] shaders = new RuntimeShader[12];
    private final Paint[] paints = new Paint[12];
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] pos = new float[12];
    private final float[] vel = new float[12];
    private final float[] target = new float[12];
    private final String cancelLabel, deleteLabel;
    private BitmapShader content;
    private float scaleS = 1f, transX, transY, px = 2.75f;
    private final int[] loc = new int[2];

    // dots (drawn here, right above the keys, so they never overlap the stock message text)
    private int dotCount = 0, dotTotal = 0;
    private long dotPopAt = 0;
    private float shakeX = 0f;
    private long lastFrame = 0;
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float density = 1f;

    private int downCell = -1;
    private int length = 0;
    private float cs, x0, y0, radius;

    GlassKeypadView(Context c, Listener l) {
        super(c);
        listener = l;
        density = c.getResources().getDisplayMetrics().density;
        boolean ru = "ru".equals(Locale.getDefault().getLanguage());
        ruLocale = ru;
        letters.setColor(0xFFFFFFFF);
        letters.setTextAlign(Paint.Align.CENTER);
        letters.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        letters.setLetterSpacing(0.14f);
        cancelLabel = ru ? "Отменить" : "Cancel";
        deleteLabel = ru ? "Удалить" : "Delete";
        text.setColor(0xFFFFFFFF);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        setClickable(true);
    }

    void setLength(int n) {
        if (n != length) {
            length = n;
            if (n != dotCount) { dotCount = n; dotPopAt = android.os.SystemClock.uptimeMillis(); }
            invalidate();
        }
    }

    void setTotal(int t) {
        if (t != dotTotal) { dotTotal = t; invalidate(); }
    }

    /** Wrong PIN: shake the dots sideways like iOS. */
    void shake() {
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(420);
        a.addUpdateListener(v -> {
            float t = (float) v.getAnimatedValue();
            shakeX = (float) Math.sin(t * Math.PI * 6) * (1f - t) * 12f * density;
            invalidate();
        });
        a.start();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        setAlpha(0f);
        animate().alpha(1f).setDuration(200).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        Bitmap pic = GlassWallpaper.get(getContext());
        content = new BitmapShader(pic, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);

        // picture -> screen mapping: centre-crop onto the real display (same as OneGlass)
        Point real = new Point();
        DisplayManager dmgr = (DisplayManager) getContext().getSystemService(Context.DISPLAY_SERVICE);
        dmgr.getDisplay(0).getRealSize(real);
        float sw = Math.min(real.x, real.y), sh = Math.max(real.x, real.y);
        scaleS = Math.max(sw / pic.getWidth(), sh / pic.getHeight());
        transX = (sw - pic.getWidth() * scaleS) / 2f;
        transY = (sh - pic.getHeight() * scaleS) / 2f;
        px = sw / 393f; // "iOS point" in pixels

        for (int i = 0; i < 11; i++) {
            RuntimeShader rs = new RuntimeShader(LENS);
            rs.setInputShader("content", content);
            // OneGlass iosLook() values
            rs.setFloatUniform("offset", 0f, 0f);
            rs.setFloatUniform("depthEffect", 0f);
            rs.setFloatUniform("edge", 0.88f * px, Math.max(1f, 2.12f * px), 1.09f * px, Math.max(1f, 1.5f * px));
            rs.setFloatUniform("light", 0.52f, 1.03f, 0.19f, 1f);
            rs.setFloatUniform("glow", 0.39f, 3.57f * px, 0.6f, 16f * px + 1f);
            rs.setFloatUniform("dir", 0f, 1f, 1f, 1f);
            rs.setFloatUniform("face", 1f, 0.92f, 0.02f);
            rs.setFloatUniform("adapt", 0f, 0f);
            rs.setFloatUniform("lensK", 1.73f);
            rs.setFloatUniform("lensSide", 0f);
            rs.setFloatUniform("litPow", 4.6f);
            rs.setFloatUniform("cornerShape", 0f, 0f);
            rs.setFloatUniform("hairPow", 0f);
            rs.setFloatUniform("milk", 0f);
            shaders[i] = rs;
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShader(rs);
            paints[i] = p;
        }
    }

    private float dotsH() { return 34f * density; }

    private void layoutGrid() {
        float availH = getHeight() - dotsH();
        cs = Math.min(getWidth() / 3f, availH / 4f);
        x0 = (getWidth() - cs * 3f) / 2f;
        y0 = dotsH() + (availH - cs * 4f) / 2f;
        radius = cs * 0.5f * 0.80f;
    }

    private float cx(int i) { return x0 + (i % 3) * cs + cs / 2f; }
    private float cy(int i) { return y0 + (i / 3) * cs + cs / 2f; }

    @Override
    protected void onDraw(Canvas canvas) {
        if (shaders[0] == null || content == null) return;
        layoutGrid();

        // iOS-like press: lights up almost instantly, fades out slowly, no size change
        long now = System.nanoTime();
        float dt = lastFrame == 0 ? 0.016f : Math.min(0.05f, (now - lastFrame) / 1e9f);
        lastFrame = now;
        boolean moving = false;
        for (int i = 0; i < 12; i++) {
            float tau = target[i] > pos[i] ? 0.030f : 0.160f;
            pos[i] += (target[i] - pos[i]) * (1f - (float) Math.exp(-dt / tau));
            if (Math.abs(target[i] - pos[i]) < 0.01f) pos[i] = target[i]; else moving = true;
        }

        getLocationOnScreen(loc);
        for (int i = 0; i < 11; i++) {
            float cx = cx(i), cy = cy(i);
            float p = Math.max(0f, Math.min(1f, pos[i]));
            float r = radius;
            float size = 2f * r;
            float left = cx - r, top = cy - r;
            RuntimeShader rs = shaders[i];
            rs.setFloatUniform("size", size, size);
            rs.setFloatUniform("cornerRadii", r, r, r, r);
            rs.setFloatUniform("refractionHeight", size * 0.16f);
            rs.setFloatUniform("refractionAmount", -size * 0.483f);
            // glass-local pixel -> wallpaper picture pixel
            rs.setFloatUniform("toContent", 1f / scaleS, 0f, 0f, 1f / scaleS);
            rs.setFloatUniform("toContentT", (loc[0] + left - transX) / scaleS, (loc[1] + top - transY) / scaleS);
            rs.setColorUniform("tint", Color.argb((int) (255 * (0.36f + 0.30f * p)), 255, 255, 255));
            float reach = 4f * px;
            canvas.save();
            canvas.translate(left, top);
            canvas.drawRoundRect(-reach, -reach, size + reach, size + reach, r + reach, r + reach, paints[i]);
            canvas.restore();

            if (i == 9) {
                text.setTextSize(cs * 0.26f);
                drawCentered(canvas, "OK", cx, cy, text);
            } else {
                String digit = String.valueOf(i == 10 ? 0 : i + 1);
                boolean hasLetters = i >= 1 && i <= 8;
                float d = 2f * r;
                float k = 1f;
                text.setTextSize(cs * 0.36f * k);
                drawCentered(canvas, digit, cx, cy - (hasLetters ? 0.175f * d : 0f), text);
                if (hasLetters) {
                    letters.setTextSize(d * 0.105f * k);
                    if (ruLocale) {
                        drawCentered(canvas, RU[i - 1], cx, cy + 0.10f * d, letters);
                        drawCentered(canvas, LAT[i - 1], cx, cy + 0.235f * d, letters);
                    } else {
                        drawCentered(canvas, LAT[i - 1], cx, cy + 0.17f * d, letters);
                    }
                }
            }
        }

        drawDots(canvas);

        // bottom-right: Cancel when nothing typed, Delete once a digit is typed
        text.setTextSize(cs * 0.20f);
        Paint.FontMetrics fm = text.getFontMetrics();
        canvas.drawText(length > 0 ? deleteLabel : cancelLabel, cx(11),
                cy(11) - (fm.ascent + fm.descent) / 2f, text);

        if (moving) postInvalidateOnAnimation();
    }

    private void drawDots(Canvas canvas) {
        int n = dotTotal > 0 ? Math.max(dotTotal, dotCount) : dotCount;
        if (n == 0) return;
        float gap = Math.min(22f * density, getWidth() * 0.8f / n);
        float startX = getWidth() / 2f - gap * (n - 1) / 2f + shakeX;
        float cy = dotsH() * 0.5f;
        float pop = Math.min(1f, (android.os.SystemClock.uptimeMillis() - dotPopAt) / 160f);
        for (int i = 0; i < n; i++) {
            float x = startX + i * gap;
            if (i < dotCount) {
                float r = 5f * density;
                if (i == dotCount - 1) r *= 1f + 0.40f * (1f - pop);
                dotPaint.setStyle(Paint.Style.FILL);
                dotPaint.setColor(0xFFFFFFFF);
                canvas.drawCircle(x, cy, r, dotPaint);
            } else {
                dotPaint.setStyle(Paint.Style.STROKE);
                dotPaint.setStrokeWidth(1.6f * density);
                dotPaint.setColor(0xFFFFFFFF);
                canvas.drawCircle(x, cy, 4.4f * density, dotPaint);
            }
        }
        if (pop < 1f) postInvalidateOnAnimation();
    }

    private static void drawCentered(Canvas c, String t, float x, float yCenter, Paint p) {
        Paint.FontMetrics fm = p.getFontMetrics();
        c.drawText(t, x, yCenter - (fm.ascent + fm.descent) / 2f, p);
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
