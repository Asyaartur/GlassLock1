package com.glasslock;

import android.app.WallpaperManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.os.ParcelFileDescriptor;

import de.robv.android.xposed.XposedBridge;

/**
 * Loads the lockscreen wallpaper once and keeps two copies:
 *  - blur():   heavily blurred, used as the bouncer background
 *  - detail(): much sharper, seen *through* the glass keys (lens effect)
 */
final class GlassBackdrop {
    private static Bitmap blur, detail;
    private static long loadedAt;

    private GlassBackdrop() { }

    static Bitmap blur(Context c) { load(c); return blur; }
    static Bitmap detail(Context c) { load(c); return detail; }

    private static synchronized void load(Context ctx) {
        long now = System.currentTimeMillis();
        if (blur != null && now - loadedAt < 30_000) return;

        Bitmap src = null;
        try {
            WallpaperManager wm = WallpaperManager.getInstance(ctx);
            src = decode(wm, WallpaperManager.FLAG_LOCK);
            if (src == null) src = decode(wm, WallpaperManager.FLAG_SYSTEM);
        } catch (Throwable t) {
            XposedBridge.log("GlassLock: wallpaper load failed: " + t);
        }

        if (src != null) {
            detail = scaleTo(src, 170);
            // two-step downscale averages pixels -> smooth blur, then bilinear upscale on draw
            blur = scaleTo(scaleTo(src, 90), 48);
            if (src != detail && src != blur) src.recycle();
        } else {
            blur = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
            blur.eraseColor(Color.rgb(30, 34, 40));
            detail = blur;
        }
        loadedAt = now;
    }

    private static Bitmap scaleTo(Bitmap src, int w) {
        int h = Math.max(1, Math.round(w * (src.getHeight() / (float) src.getWidth())));
        return Bitmap.createScaledBitmap(src, w, h, true);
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
        while (o.outWidth / (sample * 2) >= 360) sample *= 2;
        BitmapFactory.Options d = new BitmapFactory.Options();
        d.inSampleSize = sample;
        try (ParcelFileDescriptor p = wm.getWallpaperFile(which)) {
            if (p == null) return null;
            return BitmapFactory.decodeFileDescriptor(p.getFileDescriptor(), null, d);
        }
    }
}
