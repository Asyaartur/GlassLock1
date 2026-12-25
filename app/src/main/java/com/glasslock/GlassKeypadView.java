package com.glasslock;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Point;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.hardware.display.DisplayManager;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/**
 * Liquid-glass keypad.
 * Cells: 0..8 = digits 1..9, 9 = OK (left of 0), 10 = digit 0,
 *        12 = SOS (bottom-left), 13 = Cancel / Delete (bottom-right).
 * Dots are drawn in a strip on top. Everything is driven by GlassConfig.
 */
class GlassKeypadView extends View {

    interface Listener { void onKey(int keyCode); }

    static final int KEY_SOS = -1000;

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
    private final RuntimeShader[] shaders = new RuntimeShader[11];
    private final Paint[] paints = new Paint[11];
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint letters = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] pos = new float[14];
    private final float[] target = new float[14];
    private final int[] loc = new int[2];
    private final float density;

    private BitmapShader content;
    private String contentKey = "";
    private float scaleS = 1f, transX, transY, px = 2.75f;
    private float cs, x0, y0, radius, stripH;

    private int length = 0, dotCount = 0, dotTotal = 0;
    private long dotPopAt = 0, lastFrameNs = 0;
    private float shakeX = 0f;
    private boolean preview = false;

    // touch + stretch (spring) state
    private int downCell = -1, stretchCell = -1;
    private float touchX, touchY, sx, sy, vx, vy;

    GlassKeypadView(Context c, Listener l) {
        super(c);
        listener = l;
        density = c.getResources().getDisplayMetrics().density;
        text.setColor(0xFFFFFFFF);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        letters.setColor(0xFFFFFFFF);
        letters.setTextAlign(Paint.Align.CENTER);
        letters.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        letters.setLetterSpacing(0.14f);
        setClickable(true);
    }

    /** The settings app uses the keypad as a live preview and feeds it config itself. */
    void setPreview(boolean p) { preview = p; }

    void setLength(int n) {
        if (n != length) {
            length = n;
            if (n != dotCount) { dotCount = n; dotPopAt = SystemClock.uptimeMillis(); }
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

    /** OK is not needed for a 6-digit PIN (it unlocks by itself). */
    private boolean okVisible() { return dotTotal != 6; }

    // ------------------------------------------------------------------ setup

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        setAlpha(0f);
        animate().alpha(1f).setDuration(200).setInterpolator(new DecelerateInterpolator()).start();
        if (!preview) GlassConfig.refresh(getContext());

        Point real = new Point();
        DisplayManager dmgr = (DisplayManager) getContext().getSystemService(Context.DISPLAY_SERVICE);
        dmgr.getDisplay(0).getRealSize(real);
        float sw = Math.min(real.x, real.y);
        px = sw / 393f; // "iOS point" in pixels

        for (int i = 0; i < 11; i++) {
            RuntimeShader rs = new RuntimeShader(LENS);
            // fixed OneGlass iosLook() values; the tweakable ones are set every frame
            rs.setFloatUniform("offset", 0f, 0f);
            rs.setFloatUniform("depthEffect", 0f);
            rs.setFloatUniform("glow", 0.39f, 3.57f * px, 0.6f, 16f * px + 1f);
            rs.setFloatUniform("dir", 0f, 1f, 1f, 1f);
            rs.setFloatUniform("adapt", 0f, 0f);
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
        contentKey = "";
        ensureContent(GlassConfig.current);
    }

    /** (Re)loads the wallpaper picture when softness / colour boost change. */
    private void ensureContent(GlassConfig c) {
        String key = c.f("softness") + "/" + c.f("saturation");
        if (key.equals(contentKey) || shaders[0] == null) return;
        contentKey = key;
        Bitmap pic = GlassWallpaper.get(getContext(), c);
        content = new BitmapShader(pic, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        for (RuntimeShader rs : shaders) rs.setInputShader("content", content);

        // picture -> screen mapping: centre-crop onto the real display (same as OneGlass)
        Point real = new Point();
        DisplayManager dmgr = (DisplayManager) getContext().getSystemService(Context.DISPLAY_SERVICE);
        dmgr.getDisplay(0).getRealSize(real);
        float sw = Math.min(real.x, real.y), sh = Math.max(real.x, real.y);
        scaleS = Math.max(sw / pic.getWidth(), sh / pic.getHeight());
        transX = (sw - pic.getWidth() * scaleS) / 2f;
        transY = (sh - pic.getHeight() * scaleS) / 2f;
    }

    // ------------------------------------------------------------------ layout

    private float dotsH() { return 34f * density; }

    private void layoutGrid(GlassConfig c) {
        // dots strip on top, 4 rows of keys, then a strip for SOS / Cancel
        float availH = getHeight() - dotsH();
        cs = Math.min(getWidth() / 3f, availH / 4.55f);
        x0 = (getWidth() - cs * 3f) / 2f;
        y0 = dotsH() + (availH - cs * 4.55f) / 2f;
        stripH = cs * 0.55f;
        radius = cs * 0.5f * c.f("keyScale");
    }

    private float cx(int i) { return x0 + (i % 3) * cs + cs / 2f; }
    private float cy(int i) { return y0 + (i / 3) * cs + cs / 2f; }
    private float stripCy() { return y0 + 4f * cs + stripH * 0.5f; }

    // ------------------------------------------------------------------ drawing

    @Override
    protected void onDraw(Canvas canvas) {
        GlassConfig c = GlassConfig.current;
        if (shaders[0] == null) return;
        ensureContent(c);
        if (content == null) return;
        layoutGrid(c);
        getLocationOnScreen(loc);

        long now = System.nanoTime();
        float dt = lastFrameNs == 0 ? 0.016f : Math.min(0.05f, (now - lastFrameNs) / 1e9f);
        lastFrameNs = now;
        boolean moving = stepAnimations(dt);

        int last = stretchCell >= 0 ? stretchCell : -1;
        for (int i = 0; i <= 10; i++) {
            if (i == 9 && !okVisible()) continue;
            if (i == last) continue;
            drawKey(canvas, i, c);
        }
        if (last >= 0) drawKey(canvas, last, c);

        drawBottomLabels(canvas, c);
        drawDots(canvas, c);
        if (moving) postInvalidateOnAnimation();
    }

    private boolean stepAnimations(float dt) {
        boolean moving = false;
        // iOS-like press: lights up almost instantly, fades out slowly
        for (int i = 0; i < 14; i++) {
            float tau = target[i] > pos[i] ? 0.030f : 0.160f;
            pos[i] += (target[i] - pos[i]) * (1f - (float) Math.exp(-dt / tau));
            if (Math.abs(target[i] - pos[i]) < 0.01f) pos[i] = target[i]; else moving = true;
        }
        // stretch: damped spring that follows the finger, wobbles back on release
        if (stretchCell >= 0) {
            float tx = 0f, ty = 0f;
            if (downCell >= 0) {
                tx = touchX - cx(stretchCell);
                ty = touchY - cy(stretchCell);
                float len = (float) Math.hypot(tx, ty), max = 2.4f * cs;
                if (len > max) { tx *= max / len; ty *= max / len; }
            }
            int sub = Math.max(1, (int) Math.ceil(dt / 0.008f));
            float h = dt / sub;
            for (int k = 0; k < sub; k++) {
                vx += (420f * (tx - sx) - 24f * vx) * h;
                vy += (420f * (ty - sy) - 24f * vy) * h;
                sx += vx * h;
                sy += vy * h;
            }
            if (downCell < 0 && Math.abs(sx) < 0.4f && Math.abs(sy) < 0.4f
                    && Math.abs(vx) < 2f && Math.abs(vy) < 2f) {
                sx = sy = vx = vy = 0f;
                stretchCell = -1;
            } else {
                moving = true;
            }
        }
        return moving;
    }

    private static float soft(float v, float max) {
        return Math.signum(v) * max * (1f - (float) Math.exp(-Math.abs(v) / max));
    }

    private void drawKey(Canvas canvas, int i, GlassConfig c) {
        float p = Math.max(0f, Math.min(1f, pos[i]));
        float r = radius * (1f + c.f("pressGrow") * pos[i]);
        float cxk = cx(i), cyk = cy(i);

        // liquid stretch toward the finger
        float ex = 0f, ey = 0f;
        if (i == stretchCell) {
            float maxE = Math.max(1f, c.f("stretchMax") * r);
            ex = soft(sx, maxE) * c.f("stretch");
            ey = soft(sy, maxE) * c.f("stretch");
        }
        // grows toward the finger; the far side follows a little too (oval, like the iPhone reference)
        final float back = 0.35f;
        float left = cxk - r + (ex < 0f ? ex : -back * ex);
        float right = cxk + r + (ex > 0f ? ex : -back * ex);
        float top = cyk - r + (ey < 0f ? ey : -back * ey);
        float bottom = cyk + r + (ey > 0f ? ey : -back * ey);
        float w = right - left, h = bottom - top;
        float rx = Math.min(1f, Math.abs(ex) / r), ry = Math.min(1f, Math.abs(ey) / r);
        float ws = w * (1f - 0.10f * ry), hs = h * (1f - 0.10f * rx); // keep the "volume"
        float mx = (left + right) / 2f, my = (top + bottom) / 2f;
        left = mx - ws / 2f; top = my - hs / 2f;
        float minDim = Math.min(ws, hs);

        RuntimeShader rs = shaders[i];
        rs.setFloatUniform("size", ws, hs);
        rs.setFloatUniform("cornerRadii", minDim / 2f, minDim / 2f, minDim / 2f, minDim / 2f);
        rs.setFloatUniform("refractionHeight", minDim * c.f("lensHeight"));
        rs.setFloatUniform("refractionAmount", -minDim * c.f("lensAmount"));
        rs.setFloatUniform("lensK", c.f("lensK"));
        rs.setFloatUniform("edge", 0.88f * px, Math.max(1f, 2.12f * px * c.f("edgeScale")),
                1.09f * px, Math.max(1f, 1.5f * px));
        rs.setFloatUniform("light", 0.52f, 1.03f, 0.19f, c.f("rim"));
        rs.setFloatUniform("face", 1f, c.f("gain"), 0.02f);
        rs.setFloatUniform("toContent", 1f / scaleS, 0f, 0f, 1f / scaleS);
        rs.setFloatUniform("toContentT", (loc[0] + left - transX) / scaleS, (loc[1] + top - transY) / scaleS);
        rs.setColorUniform("tint", Color.argb(
                (int) (255 * Math.min(1f, c.f("tint") + c.f("tintPress") * p)), 255, 255, 255));

        float reach = 4f * px;
        canvas.save();
        canvas.translate(left, top);
        canvas.drawRoundRect(-reach, -reach, ws + reach, hs + reach,
                minDim / 2f + reach, minDim / 2f + reach, paints[i]);
        canvas.restore();

        // label
        if (i == 9) {
            text.setTextSize(cs * 0.26f);
            drawCentered(canvas, c.s("ok"), mx, my, text);
            return;
        }
        String digit = String.valueOf(i == 10 ? 0 : i + 1);
        boolean hasLetters = c.b("letters") && i >= 1 && i <= 8;
        text.setTextSize(cs * 0.36f);
        drawCentered(canvas, digit, mx, my - (hasLetters ? 0.175f * minDim : 0f), text);
        if (hasLetters) {
            letters.setTextSize(minDim * 0.105f);
            if (c.b("lettersRu")) {
                drawCentered(canvas, RU[i - 1], mx, my + 0.10f * minDim, letters);
                drawCentered(canvas, LAT[i - 1], mx, my + 0.235f * minDim, letters);
            } else {
                drawCentered(canvas, LAT[i - 1], mx, my + 0.17f * minDim, letters);
            }
        }
    }

    private void drawBottomLabels(Canvas canvas, GlassConfig c) {
        text.setTextSize(cs * 0.20f);
        float cy = stripCy();
        text.setAlpha((int) (255 * (1f - 0.5f * pos[12])));
        drawCentered(canvas, c.s("sos"), cx(0), cy, text);
        text.setAlpha((int) (255 * (1f - 0.5f * pos[13])));
        drawCentered(canvas, length > 0 ? c.s("del") : c.s("cancel"), cx(2), cy, text);
        text.setAlpha(255);
    }

    private void drawDots(Canvas canvas, GlassConfig c) {
        int n = dotTotal > 0 ? Math.max(dotTotal, dotCount) : dotCount;
        if (n == 0) return;
        float gap = Math.min(c.f("dotGap") * density, getWidth() * 0.85f / n);
        float startX = getWidth() / 2f - gap * (n - 1) / 2f + shakeX;
        float cy = dotsH() * 0.5f;
        float rad = c.f("dotRadius") * density;
        float stroke = Math.min(c.f("dotStroke") * density, rad * 1.6f);
        float pop = Math.min(1f, (SystemClock.uptimeMillis() - dotPopAt) / 160f);
        for (int i = 0; i < n; i++) {
            float x = startX + i * gap;
            if (i < dotCount) {
                float r = rad;
                if (i == dotCount - 1) r *= 1f + 0.40f * (1f - pop);
                dotPaint.setStyle(Paint.Style.FILL);
                dotPaint.setColor(0xFFFFFFFF);
                canvas.drawCircle(x, cy, r, dotPaint);
            } else {
                // thick donut like the iOS reference
                dotPaint.setStyle(Paint.Style.STROKE);
                dotPaint.setStrokeWidth(stroke);
                dotPaint.setColor(0xFFFFFFFF);
                canvas.drawCircle(x, cy, rad - stroke / 2f, dotPaint);
            }
        }
        if (pop < 1f) postInvalidateOnAnimation();
    }

    private static void drawCentered(Canvas c, String t, float x, float yCenter, Paint p) {
        Paint.FontMetrics fm = p.getFontMetrics();
        c.drawText(t, x, yCenter - (fm.ascent + fm.descent) / 2f, p);
    }

    // ------------------------------------------------------------------ touch

    private int hit(float x, float y) {
        if (cs <= 0) return -1;
        int col = (int) Math.floor((x - x0) / cs);
        if (col < 0 || col > 2) return -1;
        float rowF = (y - y0) / cs;
        if (rowF >= 4f && rowF <= 4f + 0.75f) {          // SOS / Cancel strip
            if (col == 0) return 12;
            if (col == 2) return 13;
            return -1;
        }
        int row = (int) Math.floor(rowF);
        if (row < 0 || row > 3) return -1;
        int i = row * 3 + col;
        if (i == 9 && !okVisible()) return -1;
        if (i == 11) return -1;
        return i;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        touchX = e.getX();
        touchY = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                int h = hit(touchX, touchY);
                if (h < 0) return true;
                downCell = h;
                target[h] = 1f;
                if (h <= 10) {
                    if (stretchCell != h) { sx = sy = vx = vy = 0f; }
                    stretchCell = h;
                }
                if (GlassConfig.current.b("haptics")) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_MOVE:
                if (downCell >= 0) invalidate();
                return true;
            case MotionEvent.ACTION_UP: {
                if (downCell < 0) return true;
                int cell = downCell;
                downCell = -1;
                target[cell] = 0f;
                boolean within = cell <= 10
                        ? Math.hypot(touchX - cx(cell), touchY - cy(cell)) <= cs * 0.8f
                        : hit(touchX, touchY) == cell;
                invalidate();
                if (within) fire(cell);
                return true;
            }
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
        else if (cell == 12) code = KEY_SOS;
        else if (cell == 13) code = length > 0 ? KeyEvent.KEYCODE_DEL : KeyEvent.KEYCODE_BACK;
        else if (cell == 10) code = KeyEvent.KEYCODE_0;
        else code = KeyEvent.KEYCODE_1 + cell;
        listener.onKey(code);
    }
}
