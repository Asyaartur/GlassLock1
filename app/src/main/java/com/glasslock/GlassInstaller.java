package com.glasslock;

import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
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
        final GlassKeypadView pad = new GlassKeypadView(root.getContext(), new GlassKeypadView.Listener() {
            @Override public void onKey(int keyCode) { sendKey(root, entry, keyCode); }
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

        // 6) the dots
        final GlassDotsView dots = new GlassDotsView(root.getContext());
        if (entry != null && entry.getParent() instanceof ViewGroup) {
            ViewGroup ep = (ViewGroup) entry.getParent();
            ViewGroup.LayoutParams dlp = copyParams(entry.getLayoutParams());
            entry.setVisibility(View.INVISIBLE);
            ep.addView(dots, ep.indexOfChild(entry) + 1, dlp);
        }

        // 7) keep dots/keypad in sync with the real entry
        final Runnable poll = new Runnable() {
            @Override public void run() {
                int n = readLength(entry);
                dots.setCount(n);
                pad.setLength(n);
                if (pad.isAttachedToWindow()) UI.postDelayed(this, 50);
            }
        };
        pad.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) { UI.post(poll); }
            @Override public void onViewDetachedFromWindow(View v) { UI.removeCallbacks(poll); }
        });
        UI.post(poll);
        XposedBridge.log("GlassLock: glass keypad installed (" + keys.size() + " keys, " + rows.size() + " rows)");
    }

    private static void sendKey(ViewGroup root, View entry, int keyCode) {
        long t = android.os.SystemClock.uptimeMillis();
        KeyEvent down = new KeyEvent(t, t, KeyEvent.ACTION_DOWN, keyCode, 0);
        KeyEvent up = new KeyEvent(t, t, KeyEvent.ACTION_UP, keyCode, 0);
        boolean handled = root.onKeyDown(keyCode, down);
        root.onKeyUp(keyCode, up);
        if (!handled && entry != null && keyCode >= KeyEvent.KEYCODE_0 && keyCode <= KeyEvent.KEYCODE_9) {
            try {
                XposedHelpers.callMethod(entry, "append", (char) ('0' + (keyCode - KeyEvent.KEYCODE_0)));
            } catch (Throwable ignored) { }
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
