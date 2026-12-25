package com.glasslock;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.InputEvent;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** Swaps the stock PIN keypad/dots for the glass versions, keeping the stock logic alive. */
final class GlassInstaller {

    private static final Map<View, Boolean> DONE = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Handler UI = new Handler(Looper.getMainLooper());

    private GlassInstaller() { }

    // ---------------------------------------------------------------- PIN

    static void installPin(final ViewGroup root) {
        if (DONE.put(root, Boolean.TRUE) != null) return;
        if (root.isLaidOut() && root.getHeight() > 0) {
            doInstallPin(root);
        } else {
            root.getViewTreeObserver().addOnGlobalLayoutListener(
                    new ViewTreeObserver.OnGlobalLayoutListener() {
                        @Override public void onGlobalLayout() {
                            if (root.getHeight() <= 0) return;
                            root.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                            try { doInstallPin(root); }
                            catch (Throwable t) { XposedBridge.log(t); }
                        }
                    });
        }
    }

    private static void doInstallPin(final ViewGroup root) {
        GlassConfig.refresh(root.getContext());
        StringBuilder sb = new StringBuilder("GlassLock: PIN view tree for " + root.getClass().getName() + "\n");
        dump(root, 0, sb);
        XposedBridge.log(sb.toString());

        // 1) the stock keys
        List<View> keys = new ArrayList<>();
        collect(root, keys);
        if (keys.size() < 10) {
            XposedBridge.log("GlassLock: found " + keys.size() + " NumPad keys (<10), leaving stock UI alone");
            return;
        }

        // 2) the stock password entry (the dots)
        final View entry = findEntry(root);

        // 3) lowest common ancestor of all keys
        ViewGroup lca = lowestCommonAncestor(keys);
        if (lca == null) { XposedBridge.log("GlassLock: no LCA"); return; }
        if (entry != null && isDescendant(lca, entry)) {
            XposedBridge.log("GlassLock: key container also holds the entry, aborting");
            return;
        }

        // 4) direct children of the LCA that hold keys = the "rows"
        List<View> rows = new ArrayList<>();
        for (View k : keys) {
            View r = k;
            while (r.getParent() != lca) r = (View) r.getParent();
            if (!rows.contains(r)) rows.add(r);
        }
        int top = Integer.MAX_VALUE, bottom = Integer.MIN_VALUE;
        for (View r : rows) { top = Math.min(top, r.getTop()); bottom = Math.max(bottom, r.getBottom()); }
        int unionH = bottom - top;
        int firstIdx = lca.getChildCount();
        for (View r : rows) firstIdx = Math.min(firstIdx, lca.indexOfChild(r));

        // 5) the keypad
        final PinState st = new PinState();
        st.pinLen = pinLength(root.getContext());
        XposedBridge.log("GlassLock: PIN length = " + st.pinLen);
        final GlassKeypadView pad = new GlassKeypadView(root.getContext(), new GlassKeypadView.Listener() {
            @Override public void onKey(int keyCode) { sendKey(root, entry, st, keyCode); }
        });
        ViewGroup.LayoutParams lp;
        if (lca instanceof LinearLayout) {
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, unionH);
            l.weight = 0;
            lp = l;
        } else if (rows.size() == 1) {
            lp = copyParams(rows.get(0).getLayoutParams());
        } else {
            XposedBridge.log("GlassLock: unsupported key container " + lca.getClass().getName());
            return;
        }
        for (View r : rows) r.setVisibility(View.GONE);
        lca.addView(pad, firstIdx, lp);

        // 6) hide the stock dots/entry; the keypad draws its own dots in a strip above the keys
        if (entry != null) entry.setVisibility(View.INVISIBLE);

        // 7) keep the keypad in sync with the real entry (or our own counter if it is unreadable)
        pad.setTotal(st.pinLen);
        final int[] prev = {0};
        final Runnable poll = new Runnable() {
            @Override public void run() {
                int real = readLength(entry);
                if (real > 0) st.entryReadable = true;
                int n = st.entryReadable ? real : st.local;
                // typed digits suddenly gone (we only ever delete one at a time) = wrong PIN
                if (prev[0] >= 4 && n == 0) pad.shake();
                prev[0] = n;
                pad.setLength(n);
                if (pad.isAttachedToWindow()) UI.postDelayed(this, 40);
            }
        };
        pad.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) { UI.post(poll); }
            @Override public void onViewDetachedFromWindow(View v) { UI.removeCallbacks(poll); }
        });
        UI.post(poll);
        XposedBridge.log("GlassLock: glass keypad installed (" + keys.size() + " keys, " + rows.size() + " rows)");
    }

    private static final class PinState {
        int local = 0;            // our own digit counter (fallback)
        int pinLen = -1;          // real PIN length, -1 unknown
        boolean entryReadable = false;
        Runnable resetTask;
    }

    private static void scheduleReset(final PinState st, long delay) {
        if (st.resetTask != null) UI.removeCallbacks(st.resetTask);
        st.resetTask = new Runnable() { @Override public void run() { st.local = 0; } };
        UI.postDelayed(st.resetTask, delay);
    }

    private static void sendKey(ViewGroup root, View entry, PinState st, int keyCode) {
        if (keyCode == GlassKeypadView.KEY_SOS) {
            sos(root);
            return;
        }
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            st.local = 0;
            cancel(root);
            return;
        }
        long t = android.os.SystemClock.uptimeMillis();
        KeyEvent down = new KeyEvent(t, t, KeyEvent.ACTION_DOWN, keyCode, 0);
        KeyEvent up = new KeyEvent(t, t, KeyEvent.ACTION_UP, keyCode, 0);
        boolean handled = root.onKeyDown(keyCode, down);
        root.onKeyUp(keyCode, up);

        boolean digit = keyCode >= KeyEvent.KEYCODE_0 && keyCode <= KeyEvent.KEYCODE_9;
        if (digit) {
            if (!handled && entry != null) {
                try { XposedHelpers.callMethod(entry, "append", (char) ('0' + (keyCode - KeyEvent.KEYCODE_0))); }
                catch (Throwable ignored) { }
            }
            st.local++;
            // a full auto-confirm PIN gets submitted by the stock code; a wrong one clears the entry
            if (st.pinLen > 0 && st.local >= st.pinLen) scheduleReset(st, 600);
        } else if (keyCode == KeyEvent.KEYCODE_DEL) {
            if (!handled && entry != null) {
                try { XposedHelpers.callMethod(entry, "deleteLastChar"); } catch (Throwable ignored) { }
            }
            st.local = Math.max(0, st.local - 1);
        } else if (keyCode == KeyEvent.KEYCODE_ENTER) {
            if (!handled) {
                try { XposedHelpers.callMethod(root, "verifyPasswordAndUnlock"); } catch (Throwable ignored) { }
            }
            scheduleReset(st, 600);
        }
    }

    /** Opens the emergency dialer: presses the stock Emergency call button, else starts the dialer. */
    private static void sos(ViewGroup root) {
        try {
            View stock = findEmergency(root.getRootView());
            if (stock != null && stock.performClick()) return;
            Intent i = new Intent("com.android.phone.EmergencyDialer.DIAL");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            root.getContext().startActivity(i);
        } catch (Throwable t) {
            XposedBridge.log("GlassLock: SOS failed: " + t);
        }
    }

    private static View findEmergency(View v) {
        try {
            if (v.getId() != View.NO_ID && v.isClickable()
                    && v.getResources().getResourceEntryName(v.getId()).toLowerCase().contains("emergency")) {
                return v;
            }
        } catch (Throwable ignored) { }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View r = findEmergency(g.getChildAt(i));
                if (r != null) return r;
            }
        }
        return null;
    }

    /** Goes back to the lockscreen (same as the system Back gesture). */
    private static void cancel(ViewGroup root) {
        long t = android.os.SystemClock.uptimeMillis();
        KeyEvent d = new KeyEvent(t, t, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0);
        KeyEvent u = new KeyEvent(t, t, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, 0);
        if (inject(d) && inject(u)) return;
        try {
            root.getRootView().dispatchKeyEvent(d);
            root.getRootView().dispatchKeyEvent(u);
        } catch (Throwable th) { XposedBridge.log(th); }
    }

    private static boolean inject(InputEvent e) {
        try { // Android 14+
            Class<?> g = Class.forName("android.hardware.input.InputManagerGlobal");
            Object inst = XposedHelpers.callStaticMethod(g, "getInstance");
            try { return (Boolean) XposedHelpers.callMethod(inst, "injectInputEvent", e, 0, -1); }
            catch (Throwable x) { return (Boolean) XposedHelpers.callMethod(inst, "injectInputEvent", e, 0); }
        } catch (Throwable ignored) { }
        try { // Android 13
            Object im = XposedHelpers.callStaticMethod(android.hardware.input.InputManager.class, "getInstance");
            return (Boolean) XposedHelpers.callMethod(im, "injectInputEvent", e, 0);
        } catch (Throwable th) {
            XposedBridge.log("GlassLock: inject failed: " + th);
            return false;
        }
    }

    /** Real PIN length from the lock settings, or -1 if unknown (then only typed dots are shown). */
    private static int pinLength(Context c) {
        try {
            Class<?> k = Class.forName("com.android.internal.widget.LockPatternUtils");
            Object lpu = XposedHelpers.newInstance(k, c);
            int uid = (Integer) XposedHelpers.callStaticMethod(ActivityManager.class, "getCurrentUser");
            Object r = XposedHelpers.callMethod(lpu, "getPinLength", uid);
            int n = (Integer) r;
            return n > 0 ? n : -1;
        } catch (Throwable t) {
            XposedBridge.log("GlassLock: getPinLength failed: " + t);
            return -1;
        }
    }

    private static int readLength(View entry) {
        if (entry == null) return 0;
        try {
            if (entry instanceof TextView) return ((TextView) entry).length();
            Object s = XposedHelpers.callMethod(entry, "getText");
            if (s instanceof CharSequence) return ((CharSequence) s).length();
        } catch (Throwable ignored) { }
        try {
            Object s = XposedHelpers.getObjectField(entry, "mText");
            if (s instanceof CharSequence) return ((CharSequence) s).length();
        } catch (Throwable ignored) { }
        return 0;
    }

    // ---------------------------------------------------------------- Password

    static void installPassword(ViewGroup root) {
        if (DONE.put(root, Boolean.TRUE) != null) return;
        EditText et = findEditText(root);
        if (et == null) return;
        float dp = root.getResources().getDisplayMetrics().density;
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(0x33FFFFFF);
        pill.setCornerRadius(200 * dp);
        pill.setStroke((int) Math.max(1, dp), 0x66FFFFFF);
        et.setBackground(pill);
        et.setTextColor(0xFFFFFFFF);
        et.setHintTextColor(0x99FFFFFF);
        XposedBridge.log("GlassLock: styled password field");
    }

    private static EditText findEditText(View v) {
        if (v instanceof EditText) return (EditText) v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                EditText e = findEditText(g.getChildAt(i));
                if (e != null) return e;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- helpers

    private static void collect(View v, List<View> out) {
        String n = v.getClass().getSimpleName().toLowerCase();
        if (n.contains("numpadkey") || n.contains("numpadbutton")) { out.add(v); return; }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), out);
        }
    }

    private static View findEntry(ViewGroup root) {
        try {
            Object o = XposedHelpers.getObjectField(root, "mPasswordEntry");
            if (o instanceof View) return (View) o;
        } catch (Throwable ignored) { }
        return findByName(root, "passwordtextview");
    }

    private static View findByName(View v, String lower) {
        if (v.getClass().getSimpleName().toLowerCase().contains(lower)) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View r = findByName(g.getChildAt(i), lower);
                if (r != null) return r;
            }
        }
        return null;
    }

    private static ViewGroup lowestCommonAncestor(List<View> vs) {
        ViewParent p = vs.get(0).getParent();
        while (p instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) p;
            boolean all = true;
            for (View v : vs) if (!isDescendant(g, v)) { all = false; break; }
            if (all) return g;
            p = g.getParent();
        }
        return null;
    }

    private static boolean isDescendant(ViewGroup g, View v) {
        ViewParent p = v.getParent();
        while (p != null) { if (p == g) return true; p = p.getParent(); }
        return false;
    }

    private static ViewGroup.LayoutParams copyParams(ViewGroup.LayoutParams src) {
        try {
            return src.getClass().getConstructor(src.getClass()).newInstance(src);
        } catch (Throwable t) {
            return new ViewGroup.LayoutParams(src.width, src.height);
        }
    }

    private static void dump(View v, int depth, StringBuilder sb) {
        for (int i = 0; i < depth; i++) sb.append("  ");
        String id = "";
        try { if (v.getId() != View.NO_ID) id = " #" + v.getResources().getResourceEntryName(v.getId()); }
        catch (Throwable ignored) { }
        sb.append(v.getClass().getName()).append(id)
          .append(" [").append(v.getWidth()).append('x').append(v.getHeight()).append("]\n");
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) dump(g.getChildAt(i), depth + 1, sb);
        }
    }
}
