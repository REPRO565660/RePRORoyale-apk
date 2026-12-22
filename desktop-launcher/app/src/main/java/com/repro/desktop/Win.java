package com.repro.desktop;

import android.graphics.Rect;
import android.view.*;
import android.widget.*;

/** Окно: заголовок, перетаскивание, изменение размера, прилипание к краям. */
final class Win extends FrameLayout {
    final Desk d; final App app; final View content;
    private final TextView title; private final ImageView maxBtn; private final LinearLayout box, bar;
    boolean maximized; private Rect normal; private int grab; private float sx, sy; private Rect from;
    private static final int L = 1, T = 2, R = 4, B = 8, MOVE = 16;

    Win(Desk d, App app, String name) {
        super(d); this.d = d; this.app = app; app.d = d; app.w = this;
        int m = U.d(5); setPadding(m, m, m, m); setClipToPadding(false);
        box = U.col(d); box.setBackground(U.round(U.BG, 9, U.LINE)); box.setElevation(U.d(10)); box.setClipToOutline(true);
        bar = U.row(d); bar.setBackgroundColor(U.BG2); bar.setPadding(U.d(10), 0, 0, 0);
        ImageView ic = new ImageView(d); ic.setImageDrawable(App.icon(app.id)); bar.addView(ic, U.lp(18, 18));
        title = U.one(U.bold(d, name, 12.5f, U.FG)); bar.addView(title, U.grow(U.W)); ((LinearLayout.LayoutParams) title.getLayoutParams()).leftMargin = U.d(8);
        bar.addView(U.iconBtn(d, "min", "Свернуть", this::minimize), U.lp(38, 30));
        maxBtn = U.iconBtn(d, "max", "Развернуть", this::toggleMax); bar.addView(maxBtn, U.lp(38, 30));
        bar.addView(U.iconBtn(d, "close", "Закрыть", this::close), U.lp(38, 30));
        box.addView(bar, U.lp(U.M, 32));
        long[] last = {0};
        bar.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                if (e.getEventTime() - last[0] < 320) { last[0] = 0; toggleMax(); return true; }
                last[0] = e.getEventTime(); begin(MOVE, e); return true;
            }
            return drag(e);
        });
        content = app.create(); box.addView(content, U.fill());
        addView(box, new LayoutParams(U.M, U.M));
    }
    void title(String t) { title.setText(t); d.refreshBar(); }
    String title() { return title.getText().toString(); }

    void place(int x, int y, int w, int h) {
        LayoutParams p = new LayoutParams(w, h); p.leftMargin = x; p.topMargin = y; setLayoutParams(p);
    }
    private Rect rect() { LayoutParams p = (LayoutParams) getLayoutParams(); return new Rect(p.leftMargin, p.topMargin, p.leftMargin + p.width, p.topMargin + p.height); }
    private void put(Rect r) { place(r.left, r.top, r.width(), r.height()); }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { d.focus(this); return !maximized && edge(e) != 0; }
        return grab != 0 && grab != MOVE;
    }
    private int edge(MotionEvent e) {
        int s = U.d(9), g = 0; float x = e.getX(), y = e.getY();
        if (x < s) g |= L; if (x > getWidth() - s) g |= R; if (y < s) g |= T; if (y > getHeight() - s) g |= B;
        if (g == R && y > getHeight() - 2 * s || g == B && x > getWidth() - 2 * s) g = R | B;
        return g;
    }
    @Override public PointerIcon onResolvePointerIcon(MotionEvent e, int i) {
        int g = maximized ? 0 : edge(e), t = 0;
        if (g == L || g == R) t = PointerIcon.TYPE_HORIZONTAL_DOUBLE_ARROW; else if (g == T || g == B) t = PointerIcon.TYPE_VERTICAL_DOUBLE_ARROW;
        else if (g == (R | B) || g == (L | T)) t = PointerIcon.TYPE_TOP_LEFT_DIAGONAL_DOUBLE_ARROW; else if (g != 0) t = PointerIcon.TYPE_TOP_RIGHT_DIAGONAL_DOUBLE_ARROW;
        return t == 0 ? super.onResolvePointerIcon(e, i) : PointerIcon.getSystemIcon(getContext(), t);
    }
    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { int g = maximized ? 0 : edge(e); if (g != 0) begin(g, e); return true; }
        return drag(e);
    }
    private void begin(int g, MotionEvent e) { d.focus(this); grab = g; sx = e.getRawX(); sy = e.getRawY(); from = rect(); }
    private boolean drag(MotionEvent e) {
        if (grab == 0) return true;
        float dx = e.getRawX() - sx, dy = e.getRawY() - sy; View area = (View) getParent();
        if (area == null) { grab = 0; return true; }
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            int g = grab; grab = 0;
            if (g == MOVE && a == MotionEvent.ACTION_UP && Math.hypot(dx, dy) > U.d(12)) {
                int[] at = new int[2]; area.getLocationOnScreen(at); float x = e.getRawX() - at[0], y = e.getRawY() - at[1];
                if (y < U.d(4)) { normal = from; maximize(); } else if (x < U.d(6)) snap(true); else if (x > area.getWidth() - U.d(6)) snap(false);
            }
            return true;
        }
        if (a != MotionEvent.ACTION_MOVE) return true;
        if (grab == MOVE) {
            if (Math.hypot(dx, dy) < U.d(4)) return true;
            if (maximized) { // потянули развёрнутое окно: возвращаем размер под курсор
                int w = normal == null ? area.getWidth() / 2 : normal.width(), h = normal == null ? area.getHeight() / 2 : normal.height();
                int[] at = new int[2]; area.getLocationOnScreen(at); int x = (int) (sx - at[0] - w / 2f);
                restoreLook(); from = new Rect(x, 0, x + w, h);
            }
            int x = clamp(from.left + (int) dx, U.d(80) - from.width(), area.getWidth() - U.d(80));
            int y = clamp(from.top + (int) dy, -U.d(5), area.getHeight() - U.d(36));
            place(x, y, from.width(), from.height()); return true;
        }
        Rect r = new Rect(from); int mw = U.d(240), mh = U.d(150);
        if ((grab & L) != 0) r.left = Math.min(r.right - mw, r.left + (int) dx);
        if ((grab & R) != 0) r.right = Math.max(r.left + mw, r.right + (int) dx);
        if ((grab & T) != 0) r.top = Math.max(-U.d(5), Math.min(r.bottom - mh, r.top + (int) dy));
        if ((grab & B) != 0) r.bottom = Math.max(r.top + mh, r.bottom + (int) dy);
        put(r); return true;
    }
    static int clamp(int v, int a, int b) { return Math.max(a, Math.min(Math.max(a, b), v)); }
    void toggleMax() { if (maximized) restore(); else { normal = rect(); maximize(); } }
    private void maximize() {
        maximized = true; setPadding(0, 0, 0, 0); box.setBackground(U.round(U.BG, 0)); place(0, 0, U.M, U.M);
        maxBtn.setImageDrawable(new Ico("restore", U.FG));
    }
    private void restoreLook() {
        maximized = false; int m = U.d(5); setPadding(m, m, m, m); box.setBackground(U.round(U.BG, 9, U.LINE));
        maxBtn.setImageDrawable(new Ico("max", U.FG));
    }
    void restore() {
        restoreLook(); View a = (View) getParent();
        put(normal != null ? normal : new Rect(U.d(40), U.d(20), a.getWidth() * 2 / 3, a.getHeight() * 3 / 4));
    }
    void snap(boolean left) {
        View a = (View) getParent(); if (!maximized) normal = rect(); if (maximized) restoreLook();
        int w = a.getWidth() / 2; place(left ? 0 : w, 0, w, a.getHeight());
    }
    void minimize() { setVisibility(GONE); d.hideKeyboard(); d.focusTop(); }
    void show() { setVisibility(VISIBLE); d.focus(this); }
    void active(boolean on) { bar.setBackgroundColor(on ? U.BG2 : U.BG); title.setTextColor(on ? U.FG : U.FG2); }
    void close() { if (app.canClose()) forceClose(); }
    void forceClose() {
        if (getParent() == null) return;
        d.hideKeyboard(); ((ViewGroup) getParent()).removeView(this); d.wins.remove(this); app.closed(); d.focusTop();
    }
}
