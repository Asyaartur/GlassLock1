package com.glasslock;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.View;

/** Dots for the PIN: one placeholder per PIN digit (when the length is known), filled as you type. */
class GlassDotsView extends View {
    private final float dp;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int count = 0;
    private int total = 0; // real PIN length, 0 = unknown
    private long changedAt = 0;

    GlassDotsView(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
    }

    void setTotal(int t) {
        if (t != total) { total = t; invalidate(); }
    }

    void setCount(int n) {
        if (n != count) {
            count = n;
            changedAt = SystemClock.uptimeMillis();
            invalidate();
        }
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        setMeasuredDimension(resolveSize((int) (240 * dp), wSpec),
                resolveSize((int) (28 * dp), hSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int n = total > 0 ? Math.max(total, count) : count;
        if (n == 0) return;
        float gap = Math.min(18f * dp, getWidth() * 0.9f / n);
        float startX = (getWidth() - gap * (n - 1)) / 2f;
        float cy = getHeight() / 2f;
        float pop = Math.min(1f, (SystemClock.uptimeMillis() - changedAt) / 160f);
        for (int i = 0; i < n; i++) {
            boolean filled = i < count;
            float x = startX + i * gap;
            if (filled) {
                float r = 5.0f * dp;
                if (i == count - 1) r *= 1f + 0.40f * (1f - pop);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xFFFFFFFF);
                canvas.drawCircle(x, cy, r, paint);
            } else {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(1.6f * dp);
                paint.setColor(0xFFFFFFFF);
                canvas.drawCircle(x, cy, 4.4f * dp, paint);
            }
        }
        if (pop < 1f) postInvalidateOnAnimation();
    }
}
