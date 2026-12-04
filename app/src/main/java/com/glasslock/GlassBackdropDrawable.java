package com.glasslock;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.util.DisplayMetrics;
import android.view.View;

/** Blurred, slightly dimmed lockscreen wallpaper, aligned to the screen like the glass keys expect. */
class GlassBackdropDrawable extends Drawable {
    private final View host;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Matrix m = new Matrix();
    private final int[] loc = new int[2];

    GlassBackdropDrawable(View host) { this.host = host; }

    @Override
    public void draw(Canvas c) {
        Bitmap b = GlassBackdrop.blur(host.getContext());
        host.getLocationOnScreen(loc);
        DisplayMetrics dm = host.getResources().getDisplayMetrics();
        float sw = dm.widthPixels, sh = dm.heightPixels;
        float s = Math.max(sw / b.getWidth(), sh / b.getHeight());
        m.setScale(s, s);
        m.postTranslate((sw - b.getWidth() * s) / 2f - loc[0], (sh - b.getHeight() * s) / 2f - loc[1]);
        c.save();
        c.clipRect(getBounds());
        c.drawBitmap(b, m, paint);
        c.drawColor(0x55000000); // dim so white digits stay readable
        c.restore();
    }

    @Override public void setAlpha(int alpha) { }
    @Override public void setColorFilter(ColorFilter cf) { }
    @Override public int getOpacity() { return PixelFormat.OPAQUE; }
}
