package com.glasslock;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Point;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.util.Locale;

/** Settings + live preview for the glass keypad. */
public class SettingsActivity extends Activity {

    private SharedPreferences sp;
    private GlassKeypadView pad;
    private LinearLayout list;
    private int typed = 0;
    private int previewLen = 6;
    private float dp;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        dp = getResources().getDisplayMetrics().density;
        sp = getSharedPreferences("glass", MODE_PRIVATE);
        GlassConfig.current = GlassConfig.fromPrefs(sp);
        GlassWallpaper.rawOverride = makePreviewPicture();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF0E0E12);
        root.setOnApplyWindowInsetsListener((v, ins) -> {
            v.setPadding(ins.getSystemWindowInsetLeft(), ins.getSystemWindowInsetTop(),
                    ins.getSystemWindowInsetRight(), ins.getSystemWindowInsetBottom());
            return ins;
        });

        // ---- live preview
        FrameLayout box = new FrameLayout(this);
        box.addView(new PreviewBackdrop(this), new FrameLayout.LayoutParams(-1, -1));
        pad = new GlassKeypadView(this, code -> onPreviewKey(code));
        pad.setPreview(true);
        pad.setTotal(previewLen);
        box.addView(pad, new FrameLayout.LayoutParams(-1, -1));
        root.addView(box, new LinearLayout.LayoutParams(-1, (int) (330 * dp)));

        // ---- controls
        ScrollView sv = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding((int) (16 * dp), (int) (8 * dp), (int) (16 * dp), (int) (40 * dp));
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);

        buildControls();
    }

    private void onPreviewKey(int code) {
        if (code >= KeyEvent.KEYCODE_0 && code <= KeyEvent.KEYCODE_9) {
            typed = Math.min(previewLen, typed + 1);
        } else if (code == KeyEvent.KEYCODE_DEL) {
            typed = Math.max(0, typed - 1);
        } else if (code == KeyEvent.KEYCODE_BACK) {
            typed = 0;
        }
        pad.setLength(typed);
    }

    // ------------------------------------------------------------ controls

    private void buildControls() {
        list.removeAllViews();

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(button("iOS look", v -> preset(false)), weight());
        row.addView(button("Old 5.0 look", v -> preset(true)), weight());
        row.addView(button("Reset", v -> { sp.edit().clear().apply(); applyAndRebuild(); }), weight());
        list.addView(row);
        list.addView(button("Preview: " + previewLen + "-digit PIN (tap to switch)", v -> {
            previewLen = previewLen == 6 ? 4 : 6;
            typed = 0;
            pad.setTotal(previewLen);
            pad.setLength(0);
            buildControls();
        }));

        header("Glass");
        slider("lensAmount", "Refraction strength", 0f, 1f);
        slider("lensHeight", "Refraction edge width", 0.02f, 0.40f);
        slider("lensK", "Lens curve", 0f, 4f);
        slider("tint", "Frost (gray veil)", 0f, 0.8f);
        slider("tintPress", "Extra light when pressed", 0f, 0.8f);
        slider("gain", "Brightness", 0.5f, 1.3f);
        slider("rim", "Rim light", 0f, 1f);
        slider("edgeScale", "Rim width", 0.3f, 3f);
        slider("saturation", "Wallpaper colour boost", 0.5f, 2.5f);
        slider("softness", "Wallpaper sharpness (higher = sharper)", 120f, 800f);

        header("Keys");
        slider("keyScale", "Key size", 0.55f, 0.95f);
        slider("pressGrow", "Grow when pressed", 0f, 0.2f);
        slider("stretch", "Stretch when dragging", 0f, 2f);
        slider("stretchMax", "Max stretch", 0.3f, 1.6f);
        toggle("letters", "Letters under digits");
        toggle("lettersRu", "Russian letters too");
        toggle("haptics", "Vibrate on tap");

        header("Dots");
        slider("dotRadius", "Dot size", 2f, 9f);
        slider("dotStroke", "Ring thickness", 1f, 5f);
        slider("dotGap", "Dot spacing", 14f, 40f);

        header("Texts");
        edit("sos", "SOS button");
        edit("ok", "OK button");
        edit("cancel", "Cancel button");
        edit("del", "Delete button");

        TextView hint = label("Changes are saved instantly. Lock the phone and open the keypad to see them: "
                + "they load when the keypad opens. OK is hidden automatically for 6-digit PINs.");
        hint.setTextColor(0xFF9A9AA5);
        hint.setPadding(0, (int) (16 * dp), 0, 0);
        list.addView(hint);
    }

    private void preset(boolean old) {
        SharedPreferences.Editor e = sp.edit().clear();
        if (old) {
            e.putFloat("tint", 0.12f).putFloat("tintPress", 0.40f).putFloat("gain", 0.97f)
             .putFloat("pressGrow", 0.10f).putFloat("stretch", 0f)
             .putBoolean("letters", false);
        }
        e.apply();
        applyAndRebuild();
    }

    private void applyAndRebuild() {
        GlassConfig.current = GlassConfig.fromPrefs(sp);
        pad.invalidate();
        buildControls();
    }

    private void changed() {
        GlassConfig.current = GlassConfig.fromPrefs(sp);
        pad.invalidate();
    }

    private void header(String t) {
        TextView v = label(t);
        v.setTextSize(18);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setPadding(0, (int) (22 * dp), 0, (int) (4 * dp));
        list.addView(v);
    }

    private void slider(final String key, String title, final float min, final float max) {
        final float cur = ((Number) GlassConfig.fromPrefs(sp).v.get(key)).floatValue();
        final TextView head = label("");
        final SeekBar sb = new SeekBar(this);
        sb.setMax(1000);
        sb.setProgress(Math.round((cur - min) / (max - min) * 1000f));
        head.setText(title + ": " + fmt(cur));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                float val = min + (max - min) * p / 1000f;
                head.setText(title + ": " + fmt(val));
                if (user) { sp.edit().putFloat(key, val).apply(); changed(); }
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        list.addView(head);
        list.addView(sb);
    }

    private void toggle(final String key, String title) {
        Switch sw = new Switch(this);
        sw.setText(title);
        sw.setTextColor(0xFFFFFFFF);
        sw.setChecked(GlassConfig.fromPrefs(sp).b(key));
        sw.setPadding(0, (int) (8 * dp), 0, (int) (8 * dp));
        sw.setOnCheckedChangeListener((v, on) -> { sp.edit().putBoolean(key, on).apply(); changed(); });
        list.addView(sw);
    }

    private void edit(final String key, String title) {
        list.addView(label(title));
        EditText et = new EditText(this);
        et.setTextColor(0xFFFFFFFF);
        et.setSingleLine(true);
        et.setText(GlassConfig.fromPrefs(sp).s(key));
        et.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                sp.edit().putString(key, s.toString()).apply();
                changed();
            }
        });
        list.addView(et);
    }

    private TextView label(String t) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextColor(0xFFFFFFFF);
        v.setTextSize(14);
        v.setPadding(0, (int) (10 * dp), 0, 0);
        return v;
    }

    private Button button(String t, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(t);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        return b;
    }

    private LinearLayout.LayoutParams weight() { return new LinearLayout.LayoutParams(0, -2, 1f); }

    private static String fmt(float v) {
        return Math.abs(v) >= 100 ? String.format(Locale.US, "%.0f", v) : String.format(Locale.US, "%.2f", v);
    }

    // ------------------------------------------------------------ fake wallpaper for the preview

    private Bitmap makePreviewPicture() {
        Bitmap bm = Bitmap.createBitmap(540, 1170, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bm);
        c.drawColor(0xFF050508);
        Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        glow.setShader(new RadialGradient(270, 760, 330, 0xDDFF5A1F, 0x00FF5A1F, Shader.TileMode.CLAMP));
        c.drawRect(0, 450, 540, 1170, glow);
        glow.setShader(new RadialGradient(120, 350, 260, 0x99FF7A3A, 0x00FF7A3A, Shader.TileMode.CLAMP));
        c.drawRect(0, 100, 540, 700, glow);
        Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(9);
        line.setColor(0xFFFF7A3A);
        line.setMaskFilter(new BlurMaskFilter(8, BlurMaskFilter.Blur.NORMAL));
        c.drawRoundRect(new RectF(60, 90, 480, 330), 70, 70, line);
        c.drawRoundRect(new RectF(40, 420, 500, 560), 60, 60, line);
        c.drawRoundRect(new RectF(80, 640, 470, 900), 80, 80, line);
        c.drawRoundRect(new RectF(60, 980, 480, 1140), 70, 70, line);
        return bm;
    }

    /** Draws the fake wallpaper with the same centre-crop mapping the glass uses. */
    private static final class PreviewBackdrop extends View {
        private final Matrix m = new Matrix();
        private final Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final int[] loc = new int[2];

        PreviewBackdrop(android.content.Context c) { super(c); }

        @Override
        protected void onDraw(Canvas canvas) {
            Bitmap b = GlassWallpaper.rawOverride;
            if (b == null) return;
            Point real = new Point();
            ((DisplayManager) getContext().getSystemService(android.content.Context.DISPLAY_SERVICE)).getDisplay(0).getRealSize(real);
            float sw = Math.min(real.x, real.y), sh = Math.max(real.x, real.y);
            float s = Math.max(sw / b.getWidth(), sh / b.getHeight());
            getLocationOnScreen(loc);
            m.setScale(s, s);
            m.postTranslate((sw - b.getWidth() * s) / 2f - loc[0], (sh - b.getHeight() * s) / 2f - loc[1]);
            canvas.drawBitmap(b, m, p);
        }
    }
}
