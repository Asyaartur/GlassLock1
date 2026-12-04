package com.glasslock;

import android.app.WallpaperManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.os.ParcelFileDescriptor;

import de.robv.android.xposed.XposedBridge;

/** Loads the lockscreen wallpaper and returns a tiny, already-blurred copy. */
final class GlassBackdrop {
    private static Bitmap cached;
    private static long cachedAt;

    private GlassBackdrop() { }

    static synchronized Bitmap get(Context ctx) {
        long now = System.currentTimeMillis();
        if (cached != null && now - cachedAt < 30_000) return cached;

        Bitmap src = null;
        try {
            WallpaperManager wm = WallpaperManager.getInstance(ctx);
            src = decode(wm, WallpaperManager.FLAG_LOCK);
            if (src == null) src = decode(wm, WallpaperManager.FLAG_SYSTEM);
        } catch (Throwable t) {
            XposedBridge.log("GlassLock: wallpaper load failed: " + t);
        }

        Bitmap out;
        if (src != null) {
            int w = 110;
            int h = Math.max(1, Math.round(w * (src.getHeight() / (float) src.getWidth())));
            out = Bitmap.createScaledBitmap(src, w, h, true); // downscale == cheap blur
            if (out != src) src.recycle();
        } else {
            out = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
            out.eraseColor(Color.rgb(30, 34, 40));
        }
        cached = out;
        cachedAt = now;
        return out;
    }

    private static Bitmap decode(WallpaperManager wm, int which) throws Exception {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        try (ParcelFileDescriptor p = wm.getWallpaperFile(which)) {
            if (p == null) return null;
            BitmapFactory.decodeFileDescriptor(p.getFileDescriptor(), null, o);
        }
        if (o.outWidth <= 0) return null;
        int sample = 1;
        while (o.outWidth / (sample * 2) >= 320) sample *= 2;
        BitmapFactory.Options d = new BitmapFactory.Options();
        d.inSampleSize = sample;
        try (ParcelFileDescriptor p = wm.getWallpaperFile(which)) {
            if (p == null) return null;
            return BitmapFactory.decodeFileDescriptor(p.getFileDescriptor(), null, d);
        }
    }
}
