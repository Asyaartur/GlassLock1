package com.glasslock;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.View;

/** Row of small dots: dim placeholders, bright when a digit has been typed. */
class GlassDotsView extends View {
    private final float dp;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int count = 0;
    private long changedAt = 0;

    GlassDotsView(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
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
        setMeasuredDimension(resolveSize((int) (200 * dp), wSpec),
                resolveSize((int) (28 * dp), hSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int total = Math.max(6, count);
        float gap = 18f * dp;
        float startX = (getWidth() - gap * (total - 1)) / 2f;
        float cy = getHeight() / 2f;
        float pop = Math.min(1f, (SystemClock.uptimeMillis() - changedAt) / 140f);
        for (int i = 0; i < total; i++) {
            boolean filled = i < count;
            float r = (filled ? 4.6f : 3.4f) * dp;
            if (filled && i == count - 1) r *= 1f + 0.4f * (1f - pop);
            paint.setColor(filled ? 0xFFFFFFFF : 0x66FFFFFF);
            canvas.drawCircle(startX + i * gap, cy, r, paint);
        }
        if (pop < 1f) postInvalidateOnAnimation();
    }
}
