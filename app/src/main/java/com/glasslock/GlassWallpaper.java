package com.glasslock;

import android.app.WallpaperManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.os.ParcelFileDescriptor;

import de.robv.android.xposed.XposedBridge;

/** The lockscreen wallpaper as the glass sees it: slightly soft and more saturated (like OneGlass). */
final class GlassWallpaper {
    private static Bitmap cached;
    private static long cachedAt;

    private GlassWallpaper() { }

    static synchronized Bitmap get(Context ctx) {
        long now = System.currentTimeMillis();
        if (cached != null && now - cachedAt < 20_000) return cached;
        Bitmap src = null;
        try {
            WallpaperManager wm = WallpaperManager.getInstance(ctx);
            src = read(wm, WallpaperManager.FLAG_LOCK);
            if (src == null) src = read(wm, WallpaperManager.FLAG_SYSTEM);
        } catch (Throwable t) {
            XposedBridge.log("GlassLock: wallpaper read failed: " + t);
        }
        Bitmap out;
        if (src == null) {
            out = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
            out.eraseColor(Color.rgb(40, 44, 50));
            XposedBridge.log("GlassLock: no wallpaper picture, using plain colour");
        } else {
            // ~400px wide: the upscale on screen gives a light blur (sigma ~ 2% of a key)
            int w = 400;
            int h = Math.max(1, Math.round(w * (src.getHeight() / (float) src.getWidth())));
            Bitmap small = Bitmap.createScaledBitmap(src, w, h, true);
            out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            ColorMatrix sat = new ColorMatrix();
            sat.setSaturation(1.37f);
            Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
            p.setColorFilter(new ColorMatrixColorFilter(sat));
            new Canvas(out).drawBitmap(small, 0, 0, p);
            XposedBridge.log("GlassLock: wallpaper picture " + src.getWidth() + "x" + src.getHeight());
        }
        cached = out;
        cachedAt = now;
        return out;
    }

    private static Bitmap read(WallpaperManager wm, int which) throws Exception {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        try (ParcelFileDescriptor p = wm.getWallpaperFile(which)) {
            if (p == null) return null;
            BitmapFactory.decodeFileDescriptor(p.getFileDescriptor(), null, o);
        }
        if (o.outWidth <= 0 || o.outHeight <= 0) return null;
        int sample = 1;
        while (Math.min(o.outWidth, o.outHeight) / (sample * 2) >= 720) sample *= 2;
        BitmapFactory.Options d = new BitmapFactory.Options();
        d.inSampleSize = sample;
        try (ParcelFileDescriptor p = wm.getWallpaperFile(which)) {
            if (p == null) return null;
            return BitmapFactory.decodeFileDescriptor(p.getFileDescriptor(), null, d);
        }
    }
}
