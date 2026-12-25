package com.glasslock;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * All tweakable values. The settings app stores them in SharedPreferences and serves them through
 * SettingsProvider; SystemUI loads them from there (async) every time the keypad opens.
 */
final class GlassConfig {

    static final Map<String, Object> DEF = new LinkedHashMap<>();
    static {
        // glass
        DEF.put("lensAmount", 0.483f);
        DEF.put("lensHeight", 0.16f);
        DEF.put("lensK", 1.73f);
        DEF.put("tint", 0.28f);
        DEF.put("tintPress", 0.42f);
        DEF.put("gain", 0.92f);
        DEF.put("rim", 1.0f);
        DEF.put("edgeScale", 1.0f);
        DEF.put("saturation", 1.37f);
        DEF.put("softness", 400f);
        // keys
        DEF.put("keyScale", 0.80f);
        DEF.put("pressGrow", 0.16f);
        DEF.put("stretch", 1.0f);
        DEF.put("stretchMax", 0.75f);
        // dots
        DEF.put("dotRadius", 5.2f);
        DEF.put("dotStroke", 2.4f);
        DEF.put("dotGap", 26f);
        // toggles
        DEF.put("letters", true);
        DEF.put("lettersRu", true);
        DEF.put("haptics", true);
        // labels
        DEF.put("sos", "SOS");
        DEF.put("ok", "OK");
        DEF.put("cancel", "Отменить");
        DEF.put("del", "Удалить");
    }

    static final Uri URI = Uri.parse("content://com.glasslock.settings");
    static volatile GlassConfig current = new GlassConfig();

    final Map<String, Object> v = new HashMap<>(DEF);

    float f(String k) { return ((Number) v.get(k)).floatValue(); }
    boolean b(String k) { return (Boolean) v.get(k); }
    String s(String k) { String s = (String) v.get(k); return s == null || s.isEmpty() ? (String) DEF.get(k) : s; }

    static GlassConfig fromPrefs(SharedPreferences sp) {
        GlassConfig c = new GlassConfig();
        for (Map.Entry<String, Object> e : DEF.entrySet()) {
            Object d = e.getValue();
            if (d instanceof Float) c.v.put(e.getKey(), sp.getFloat(e.getKey(), (Float) d));
            else if (d instanceof Boolean) c.v.put(e.getKey(), sp.getBoolean(e.getKey(), (Boolean) d));
            else c.v.put(e.getKey(), sp.getString(e.getKey(), (String) d));
        }
        return c;
    }

    Bundle toBundle() {
        Bundle b = new Bundle();
        for (Map.Entry<String, Object> e : v.entrySet()) {
            Object o = e.getValue();
            if (o instanceof Float) b.putFloat(e.getKey(), (Float) o);
            else if (o instanceof Boolean) b.putBoolean(e.getKey(), (Boolean) o);
            else b.putString(e.getKey(), (String) o);
        }
        return b;
    }

    static GlassConfig fromBundle(Bundle b) {
        GlassConfig c = new GlassConfig();
        for (Map.Entry<String, Object> e : DEF.entrySet()) {
            String k = e.getKey();
            if (!b.containsKey(k)) continue;
            Object d = e.getValue();
            if (d instanceof Float) c.v.put(k, b.getFloat(k));
            else if (d instanceof Boolean) c.v.put(k, b.getBoolean(k));
            else c.v.put(k, b.getString(k));
        }
        return c;
    }

    /** Loads the settings from the module app in the background; the keypad picks them up live. */
    static void refresh(final Context ctx) {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    ContentResolver cr = ctx.getContentResolver();
                    Bundle b = cr.call(URI, "get", null, null);
                    if (b != null) current = fromBundle(b);
                } catch (Throwable t) {
                    GlassLog.log("settings not loaded (using last/default): " + t);
                }
            }
        }, "GlassLock-config").start();
    }
}
