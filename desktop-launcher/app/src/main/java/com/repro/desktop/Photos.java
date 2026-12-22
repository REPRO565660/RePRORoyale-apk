package com.repro.desktop;

import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;

/** Просмотр фото: листание, масштаб, поворот, обои. */
final class Photos extends App {
    private File cur; private List<File> all = new ArrayList<>(); private Pic pic; private TextView info; private int job;
    Photos(String p) { cur = p == null ? null : new File(p); }
    static Bitmap load(File f, int max) { try { return ImageDecoder.decodeBitmap(ImageDecoder.createSource(f), (dec, i, s) -> { dec.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE); int m = Math.max(i.getSize().getWidth(), i.getSize().getHeight()); if (m > max) dec.setTargetSampleSize((int) Math.ceil(m / (float) max)); }); } catch (IOException | RuntimeException | OutOfMemoryError e) { return null; } }
    @Override View create() {
        LinearLayout l = U.col(d); pic = new Pic(); l.addView(pic, U.fill()); LinearLayout b = U.row(d); b.setPadding(U.d(8), U.d(4), U.d(8), U.d(4)); info = U.one(U.text(d, "", 12.5f, U.FG2)); b.addView(info, U.grow(U.W));
        String[] n = {"prev", "Предыдущее", "next", "Следующее", "min", "Уменьшить", "plus", "Увеличить", "rotate", "Повернуть", "max", "Вписать"}; Runnable[] r = {() -> step(-1), () -> step(1), () -> pic.zoom(.8f), () -> pic.zoom(1.25f), () -> pic.turn(), () -> pic.fit()};
        for (int i = 0; i < r.length; i++) b.addView(U.iconBtn(d, n[i * 2], n[i * 2 + 1], r[i]), U.lp(34, 34)); ImageView m = U.iconBtn(d, "dots", "Действия", () -> { }); m.setOnClickListener(v -> { if (cur == null) return; int[] p = new int[2]; m.getLocationOnScreen(p); d.menu(p[0], p[1], "Сделать обоями", (Runnable) () -> { d.sp.edit().putString("wall", cur.getPath()).apply(); d.wallpaper(); }, "Открыть с помощью", (Runnable) () -> d.openWith(cur), "Показать в папке", (Runnable) () -> d.open("explorer", cur.getParent())); }); b.addView(m, U.lp(34, 34)); l.addView(b, U.lp(U.M, U.W)); return l;
    }
    @Override void opened() {
        info.setText("Загружаю…"); U.bg(() -> { List<File> r = new ArrayList<>(); if (cur != null) add(cur.getParentFile(), r, 0); else { add(new File(Explorer.home(), "DCIM"), r, 3); add(new File(Explorer.home(), "Pictures"), r, 3); }
            Map<File, Long> t = new HashMap<>(); for (File f : r) t.put(f, f.lastModified()); if (cur == null) r.sort((a, b) -> Long.compare(t.get(b), t.get(a))); else r.sort((a, b) -> a.getName().compareToIgnoreCase(b.getName())); U.ui(() -> { all = r; if (cur == null && !r.isEmpty()) cur = r.get(0); if (cur == null) info.setText("Фото не найдены. Проверьте доступ к файлам в проводнике."); else show(); }); });
    }
    private static void add(File dir, List<File> out, int deep) { File[] l = dir == null ? null : dir.listFiles(); if (l != null) for (File f : l) if (f.isDirectory()) { if (deep > 0 && !f.getName().startsWith(".")) add(f, out, deep - 1); } else if (U.in(U.ext(f.getName()), U.IMG)) out.add(f); }
    private void step(int n) { if (all.isEmpty()) return; int i = all.indexOf(cur); cur = all.get(Math.floorMod(i + n, all.size())); show(); }
    private void show() { int j = ++job; File f = cur; w.title(f.getName()); U.bg(() -> { Bitmap b = load(f, 3000); U.ui(() -> { if (j != job) return; pic.set(b); info.setText(b == null ? "Этот файл не открывается как фото" : (all.indexOf(f) + 1) + " из " + all.size() + "   " + U.size(f.length())); }); }); }
    @Override void closed() { job++; }
    @Override boolean key(int c, KeyEvent e) { if (c == KeyEvent.KEYCODE_DPAD_LEFT) { step(-1); return true; } if (c == KeyEvent.KEYCODE_DPAD_RIGHT || c == KeyEvent.KEYCODE_SPACE) { step(1); return true; } if (c == KeyEvent.KEYCODE_PLUS || c == KeyEvent.KEYCODE_EQUALS) { pic.zoom(1.25f); return true; } if (c == KeyEvent.KEYCODE_MINUS) { pic.zoom(.8f); return true; } return false; }
    private final class Pic extends View {
        private Bitmap b; private float z = 1, px, py; private int rot; private float lx, ly; private final Matrix m = new Matrix(); private final Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final ScaleGestureDetector sc = new ScaleGestureDetector(d, new ScaleGestureDetector.SimpleOnScaleGestureListener() { @Override public boolean onScale(ScaleGestureDetector g) { zoom(g.getScaleFactor()); return true; } });
        Pic() { super(d); setBackgroundColor(U.dark ? 0xFF0C111C : 0xFFDDE4EF); }
        void set(Bitmap n) { b = n; rot = 0; fit(); } void fit() { z = 1; px = py = 0; invalidate(); } void turn() { rot = (rot + 90) % 360; fit(); } void zoom(float f) { z = Math.max(.2f, Math.min(12, z * f)); if (z <= 1) px = py = 0; invalidate(); }
        @Override protected void onDraw(Canvas c) { if (b == null) return; float bw = rot % 180 == 0 ? b.getWidth() : b.getHeight(), bh = rot % 180 == 0 ? b.getHeight() : b.getWidth(), s = Math.min(getWidth() / bw, getHeight() / bh) * z; m.reset(); m.postTranslate(-b.getWidth() / 2f, -b.getHeight() / 2f); m.postRotate(rot); m.postScale(s, s); m.postTranslate(getWidth() / 2f + px, getHeight() / 2f + py); c.drawBitmap(b, m, p); }
        @Override public boolean onTouchEvent(MotionEvent e) { sc.onTouchEvent(e); int a = e.getActionMasked(); if (a == MotionEvent.ACTION_MOVE && e.getPointerCount() == 1 && z > 1) { px += e.getX() - lx; py += e.getY() - ly; invalidate(); } lx = e.getX(); ly = e.getY(); return true; }
        @Override public boolean onGenericMotionEvent(MotionEvent e) { if (e.getActionMasked() == MotionEvent.ACTION_SCROLL) { zoom(e.getAxisValue(MotionEvent.AXIS_VSCROLL) > 0 ? 1.15f : .87f); return true; } return super.onGenericMotionEvent(e); }
    }
}
