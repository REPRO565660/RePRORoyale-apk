package com.repro.desktop;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.Locale;
import java.util.concurrent.*;

/** Общие помощники: размеры, цвета, простые элементы интерфейса, фоновые задачи. */
final class U {
    /** Пикселей в одной условной единице. Экран всегда около 560 единиц в высоту (при масштабе 100%). */
    static float k = 2;
    static boolean dark = true;
    static int accent = 0xFF3D7EFF;
    static int BG, BG2, FG, FG2, LINE, HOVER, BAR;
    static final Handler ui = new Handler(Looper.getMainLooper());
    private static final ExecutorService pool = Executors.newFixedThreadPool(3);
    private static final ExecutorService io = Executors.newSingleThreadExecutor();

    static void theme(boolean isDark, int acc) {
        dark = isDark; accent = acc;
        BG = dark ? 0xFF1B2233 : 0xFFF7F9FC;
        BG2 = dark ? 0xFF252E44 : 0xFFE6EBF4;
        FG = dark ? 0xFFF2F5FB : 0xFF152038;
        FG2 = dark ? 0xFFB4BFD6 : 0xFF4B5873;
        LINE = dark ? 0xFF3A4663 : 0xFFC9D2E2;
        HOVER = dark ? 0x26FFFFFF : 0x1F10204A;
        BAR = dark ? 0xF2121827 : 0xF2EAF0F9;
    }
    static { theme(true, 0xFF3D7EFF); }

    static int d(float v) { return Math.round(v * k); }
    static void bg(Runnable r) { pool.execute(r); }
    /** Операции с файлами идут строго по одной. */
    static void io(Runnable r) { io.execute(r); }
    static void ui(Runnable r) { ui.post(r); }
    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("desktop", Context.MODE_PRIVATE); }

    static GradientDrawable round(int color, float r) {
        GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(d(r)); return g;
    }
    static GradientDrawable round(int color, float r, int line) {
        GradientDrawable g = round(color, r); g.setStroke(Math.max(1, d(1)), line); return g;
    }
    /** Фон, который подсвечивается при наведении, нажатии и фокусе. */
    static Drawable press(int normal, float r) {
        StateListDrawable s = new StateListDrawable();
        Drawable over = new LayerDrawable(new Drawable[]{round(normal, r), round(HOVER, r)});
        s.addState(new int[]{android.R.attr.state_pressed}, over);
        s.addState(new int[]{android.R.attr.state_hovered}, over);
        s.addState(new int[]{android.R.attr.state_focused}, round(normal, r, accent));
        s.addState(new int[]{}, round(normal, r));
        return s;
    }
    static TextView text(Context c, CharSequence t, float size, int color) {
        TextView v = new TextView(c); v.setText(t); v.setTextColor(color);
        v.setTextSize(TypedValue.COMPLEX_UNIT_PX, d(size)); v.setIncludeFontPadding(false); return v;
    }
    static TextView bold(Context c, CharSequence t, float size, int color) {
        TextView v = text(c, t, size, color); v.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL)); return v;
    }
    static TextView one(TextView v) { v.setSingleLine(true); v.setEllipsize(android.text.TextUtils.TruncateAt.END); return v; }

    static TextView button(Context c, String t, boolean primary, Runnable r) {
        TextView b = bold(c, t, 13, primary ? 0xFFFFFFFF : FG);
        b.setGravity(Gravity.CENTER); b.setPadding(d(14), d(8), d(14), d(8));
        b.setBackground(press(primary ? accent : BG2, 6)); b.setFocusable(true);
        b.setOnClickListener(v -> r.run()); return b;
    }
    static ImageView iconBtn(Context c, String icon, String hint, Runnable r) {
        ImageView b = new ImageView(c); b.setImageDrawable(new Ico(icon, FG));
        b.setPadding(d(7), d(7), d(7), d(7)); b.setBackground(press(0, 6));
        b.setContentDescription(hint); b.setTooltipText(hint); b.setFocusable(true);
        b.setOnClickListener(v -> r.run()); return b;
    }
    static EditText edit(Context c, String hint) {
        EditText e = new EditText(c); e.setHint(hint); e.setTextColor(FG); e.setHintTextColor(FG2);
        e.setTextSize(TypedValue.COMPLEX_UNIT_PX, d(13)); e.setBackground(round(dark ? 0xFF111727 : 0xFFFFFFFF, 6, LINE));
        e.setPadding(d(10), d(7), d(10), d(7)); e.setSingleLine(true);
        e.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI | android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN | android.view.inputmethod.EditorInfo.IME_ACTION_GO);
        return e;
    }
    static void onEnter(EditText e, Runnable r) {
        e.setOnEditorActionListener((v, a, ev) -> {
            if (ev == null || ev.getAction() == KeyEvent.ACTION_DOWN) r.run();
            return true;
        });
    }
    static SeekBar seek(Context c, int max, int val, java.util.function.IntConsumer f) {
        SeekBar s = new SeekBar(c); s.setMax(max); s.setProgress(val);
        s.setProgressTintList(ColorStateList.valueOf(accent)); s.setThumbTintList(ColorStateList.valueOf(accent));
        s.setProgressBackgroundTintList(ColorStateList.valueOf(FG2));
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar b, int p, boolean user) { if (user) f.accept(p); }
            public void onStartTrackingTouch(SeekBar b) { b.setTag(true); }
            public void onStopTrackingTouch(SeekBar b) { b.setTag(null); }
        });
        return s;
    }
    static LinearLayout row(Context c) { LinearLayout l = new LinearLayout(c); l.setGravity(Gravity.CENTER_VERTICAL); return l; }
    static LinearLayout col(Context c) { LinearLayout l = new LinearLayout(c); l.setOrientation(LinearLayout.VERTICAL); return l; }
    static final int M = ViewGroup.LayoutParams.MATCH_PARENT, W = ViewGroup.LayoutParams.WRAP_CONTENT;
    /** Размеры в единицах; M и W передаются как есть. */
    static LinearLayout.LayoutParams lp(float w, float h) { return new LinearLayout.LayoutParams(w < 0 ? (int) w : d(w), h < 0 ? (int) h : d(h)); }
    static LinearLayout.LayoutParams lp(float w, float h, float l, float t, float r, float b) {
        LinearLayout.LayoutParams p = lp(w, h); p.setMargins(d(l), d(t), d(r), d(b)); return p;
    }
    static LinearLayout.LayoutParams grow(float h) { return new LinearLayout.LayoutParams(0, h < 0 ? (int) h : d(h), 1); }
    static LinearLayout.LayoutParams fill() { return new LinearLayout.LayoutParams(M, 0, 1); }

    /** Правая кнопка мыши или долгое нажатие. */
    static void context(View v, java.util.function.BiConsumer<Integer, Integer> f) {
        float[] last = new float[2];
        View.OnTouchListener keep = (x, e) -> { last[0] = e.getRawX(); last[1] = e.getRawY(); return false; };
        v.setOnTouchListener(keep);
        v.setOnGenericMotionListener((x, e) -> { last[0] = e.getRawX(); last[1] = e.getRawY(); return false; });
        v.setOnLongClickListener(x -> { fire(v, last, f); return true; });
        v.setOnContextClickListener(x -> { fire(v, last, f); return true; });
    }
    private static void fire(View v, float[] last, java.util.function.BiConsumer<Integer, Integer> f) {
        int[] at = new int[2]; v.getLocationOnScreen(at);
        float x = last[0], y = last[1];
        if (x < at[0] || y < at[1] || x > at[0] + v.getWidth() || y > at[1] + v.getHeight()) { x = at[0] + v.getWidth() / 2f; y = at[1] + v.getHeight() / 2f; }
        f.accept((int) x, (int) y);
    }
    /** Первое нажатие выделяет, второе открывает. Если включено «открывать одним нажатием», открывает сразу. */
    static void tap(View v, Runnable select, Runnable open) {
        long[] t = {0};
        v.setOnClickListener(x -> {
            long now = SystemClock.uptimeMillis();
            boolean single = prefs(v.getContext()).getBoolean("oneclick", false);
            if (single || now - t[0] < 450) { t[0] = 0; open.run(); } else { t[0] = now; select.run(); }
        });
    }
    static String size(long b) {
        if (b < 1024) return b + " Б";
        String[] u = {"КБ", "МБ", "ГБ", "ТБ"}; double v = b; int i = -1;
        do { v /= 1024; i++; } while (v >= 1024 && i < 3);
        return String.format(new Locale("ru"), v < 10 ? "%.1f %s" : "%.0f %s", v, u[i]);
    }
    static String ext(String n) { int i = n.lastIndexOf('.'); return i < 1 ? "" : n.substring(i + 1).toLowerCase(Locale.ROOT); }
    static String mime(File f) {
        String m = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext(f.getName()));
        return m == null ? "application/octet-stream" : m;
    }
    static boolean in(String e, String list) { return !e.isEmpty() && (" " + list + " ").contains(" " + e + " "); }
    static final String IMG = "jpg jpeg png gif webp bmp heic heif", VID = "mp4 mkv webm 3gp mov avi m4v ts",
        AUD = "mp3 wav ogg flac m4a aac opus amr", TXT = "txt md log json xml html htm css js java kt py c cpp h cs csv ini cfg conf sh bat yml yaml properties srt";
    /** Код не должен падать из-за одного неудачного намерения: например, на телефоне нет такого экрана настроек. */
    static boolean start(Context c, android.content.Intent i) {
        try { c.startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); return true; }
        catch (Exception e) { toast(c, "На этом телефоне такой экран не открывается"); return false; }
    }
    static void toast(Context c, String t) {
        ui(() -> { if (Desk.me != null && !Desk.me.isDestroyed()) Desk.me.note(t); else Toast.makeText(c, t, Toast.LENGTH_LONG).show(); });
    }
}
