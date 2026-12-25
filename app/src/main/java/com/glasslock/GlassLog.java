package com.glasslock;

/** Logs to the LSPosed log inside SystemUI, and to logcat inside the settings app. */
final class GlassLog {
    private GlassLog() { }

    static void log(String msg) {
        try {
            Class<?> c = Class.forName("de.robv.android.xposed.XposedBridge");
            c.getMethod("log", String.class).invoke(null, "GlassLock: " + msg);
        } catch (Throwable t) {
            android.util.Log.i("GlassLock", msg);
        }
    }
}
