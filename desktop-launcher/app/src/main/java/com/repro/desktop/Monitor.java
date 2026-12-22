package com.repro.desktop;

import android.app.ActivityManager;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;

/** Диспетчер: память, накопитель, батарея и открытые окна. */
final class Monitor extends App {
    private LinearLayout l, wins; private final List<TextView> val = new ArrayList<>(); private final List<ProgressBar> bars = new ArrayList<>(); private boolean gone;
    private final Runnable tick = new Runnable() { public void run() { if (gone) return; draw(); U.ui.postDelayed(this, 2000); } };
    @Override float[] size() { return new float[]{470, 400}; }
    @Override View create() { ScrollView s = new ScrollView(d); l = U.col(d); l.setPadding(U.d(16), U.d(12), U.d(16), U.d(16)); s.addView(l); for (String n : new String[]{"Оперативная память", "Накопитель", "Батарея"}) { LinearLayout r = U.row(d); r.addView(U.bold(d, n, 13.5f, U.FG), U.grow(U.W)); TextView v = U.text(d, "", 12.5f, U.FG2); r.addView(v); val.add(v); l.addView(r, U.lp(U.M, U.W, 0, 8, 0, 0)); ProgressBar b = new ProgressBar(d, null, android.R.attr.progressBarStyleHorizontal); b.setProgressTintList(android.content.res.ColorStateList.valueOf(U.accent)); b.setMax(100); bars.add(b); l.addView(b, U.lp(U.M, 12, 0, 4, 0, 4)); } TextView t = U.text(d, "", 13, U.FG2); t.setLineSpacing(U.d(4), 1); val.add(t); l.addView(t, U.lp(U.M, U.W, 0, 8, 0, 8)); l.addView(U.bold(d, "Открытые окна", 13.5f, U.FG), U.lp(U.M, U.W, 0, 6, 0, 4)); wins = U.col(d); l.addView(wins); return s; }
    @Override void opened() { tick.run(); } @Override void closed() { gone = true; U.ui.removeCallbacks(tick); }
    private List<String> shown = new ArrayList<>();
    private void draw() {
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo(); d.getSystemService(ActivityManager.class).getMemoryInfo(m); set(0, "свободно " + U.size(m.availMem) + " из " + U.size(m.totalMem), m.totalMem == 0 ? 0 : 100 - (int) (m.availMem * 100 / m.totalMem));
        try { StatFs f = new StatFs(Explorer.home().getPath()); long a = f.getAvailableBytes(), b = f.getTotalBytes(); set(1, "свободно " + U.size(a) + " из " + U.size(b), b == 0 ? 0 : 100 - (int) (a * 100 / b)); } catch (RuntimeException e) { set(1, "нет данных", 0); }
        Intent i = d.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED)); if (i != null) { int p = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / Math.max(1, i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)); set(2, p + "%, " + i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10 + " °C" + (i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0 ? ", заряжается" : ""), p); }
        long up = SystemClock.elapsedRealtime() / 60000; val.get(3).setText("Телефон: " + Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE + "\nЯдер процессора: " + Runtime.getRuntime().availableProcessors() + "\nРаботает без перезагрузки: " + up / 60 + " ч " + up % 60 + " мин\nЭкран: " + d.getWindow().getDecorView().getWidth() + " × " + d.getWindow().getDecorView().getHeight());
        List<String> now = new ArrayList<>(); for (Win x : d.wins) now.add(x.title() + System.identityHashCode(x)); if (now.equals(shown)) return; shown = now; wins.removeAllViews(); for (Win x : new ArrayList<>(d.wins)) { LinearLayout r = U.row(d); r.addView(U.one(U.text(d, x.title(), 13, U.FG)), U.grow(U.W)); r.addView(U.button(d, "Показать", false, x::show)); r.addView(U.button(d, "Закрыть", false, x::close), U.lp(U.W, U.W, 6, 0, 0, 0)); wins.addView(r, U.lp(U.M, U.W, 0, 3, 0, 3)); }
    }
    private void set(int i, String t, int p) { val.get(i).setText(t); bars.get(i).setProgress(p); }
}
