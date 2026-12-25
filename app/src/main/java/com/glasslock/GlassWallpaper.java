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

/** The wallpaper as the glass sees it: softened and more saturated (like OneGlass). */
final class GlassWallpaper {
    /** Set by the settings app to show a fake wallpaper in its preview. */
    static Bitmap rawOverride;

    private static Bitmap cached;
    private static String cachedKey = "";
    private static long cachedAt;

    private GlassWallpaper() { }

    static synchronized Bitmap get(Context ctx, GlassConfig c) {
        int w = Math.max(64, (int) c.f("softness"));
        float sat = c.f("saturation");
        String key = w + "/" + sat + "/" + (rawOverride != null);
        long now = System.currentTimeMillis();
        if (cached != null && key.equals(cachedKey) && (rawOverride != null || now - cachedAt < 20_000)) {
            return cached;
        }
        Bitmap src = rawOverride;
        boolean mine = false;
        if (src == null) {
            try {
                WallpaperManager wm = WallpaperManager.getInstance(ctx);
                src = read(wm, WallpaperManager.FLAG_LOCK);
                if (src == null) src = read(wm, WallpaperManager.FLAG_SYSTEM);
                mine = src != null;
            } catch (Throwable t) {
                GlassLog.log("wallpaper read failed: " + t);
            }
        }
        Bitmap out;
        if (src == null) {
            out = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
            out.eraseColor(Color.rgb(40, 44, 50));
            GlassLog.log("no wallpaper picture, using plain colour");
        } else {
            int h = Math.max(1, Math.round(w * (src.getHeight() / (float) src.getWidth())));
            Bitmap small = Bitmap.createScaledBitmap(src, w, h, true);
            out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            ColorMatrix cm = new ColorMatrix();
            cm.setSaturation(sat);
            Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
            p.setColorFilter(new ColorMatrixColorFilter(cm));
            new Canvas(out).drawBitmap(small, 0, 0, p);
            if (small != src) small.recycle();
            if (mine) src.recycle();
        }
        cached = out;
        cachedKey = key;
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
