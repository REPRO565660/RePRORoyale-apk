package com.repro.desktop;

import android.app.*;
import android.os.*;
import android.text.*;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;

/** Тачпад и клавиатура на экране телефона, пока рабочий стол открыт на телевизоре. */
public final class Pad extends Activity {
    private float x = -1, y, lx, ly, sx, sy, k = 1; private long downAt, lastTap; private boolean moved, two, drag, guard, held; private EditText keys;
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); k = getResources().getDisplayMetrics().density; getWindow().setStatusBarColor(0xFF121827); getWindow().setNavigationBarColor(0xFF121827);
        LinearLayout l = U.col(this); l.setBackgroundColor(0xFF121827); l.setOnApplyWindowInsetsListener((v, in) -> { android.graphics.Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime() | WindowInsets.Type.displayCutout()); v.setPadding(i.left + p(12), i.top + p(12), i.right + p(12), i.bottom + p(12)); return in; });
        TextView pad = txt("Тачпад\n\nОдин палец: стрелка и нажатие\nДва пальца: прокрутка\nНажатие двумя пальцами: правая кнопка\nДвойное нажатие и движение: перетащить", 15, 0xFFB4BFD6); pad.setGravity(Gravity.CENTER); pad.setBackground(bg(0xFF1E2740, 18)); pad.setOnTouchListener((v, e) -> touch(e)); l.addView(pad, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout r = U.row(this); add(r, "Левая", () -> tap()); add(r, "Правая", this::right); l.addView(r, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout q = U.row(this); add(q, "Пуск", () -> { if (Desk.me != null) { if (Desk.me.inFront()) Desk.me.start(); else Desk.me.comeBack(); } }); add(q, "Назад", () -> { if (own()) Desk.me.onBackPressed(); else if (Desk.me != null) Desk.me.comeBack(); }); add(q, "Клавиатура", () -> { keys.requestFocus(); getSystemService(InputMethodManager.class).showSoftInput(keys, 0); }); l.addView(q, new LinearLayout.LayoutParams(-1, -2));
        keys = new EditText(this); keys.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS); keys.setImeOptions(EditorInfo.IME_ACTION_GO | EditorInfo.IME_FLAG_NO_EXTRACT_UI); keys.setTextColor(0xFFF2F5FB); keys.setBackground(bg(0xFF1E2740, 12)); keys.setPadding(p(14), p(12), p(14), p(12)); keys.setHint("Печатайте здесь, текст появится на телевизоре"); keys.setHintTextColor(0xFFB4BFD6); reset();
        keys.addTextChangedListener(new TextWatcher() { String was = ""; public void beforeTextChanged(CharSequence s, int a, int n, int m) { was = s.toString(); } public void onTextChanged(CharSequence s, int a, int n, int m) { if (guard) return; int c = 0, o = was.length(), w = s.length(); while (c < o && c < w && was.charAt(c) == s.charAt(c)) c++; for (int i = c; i < o; i++) type("", true); if (w > c) type(s.subSequence(c, w).toString(), false); } public void afterTextChanged(Editable e) { if (!guard && (e.length() == 0 || e.length() > 60)) reset(); } });
        keys.setOnEditorActionListener((v, a, e) -> { if (e == null || e.getAction() == KeyEvent.ACTION_DOWN) { enter(); reset(); } return true; }); LinearLayout.LayoutParams kp = new LinearLayout.LayoutParams(-1, -2); kp.topMargin = p(8); l.addView(keys, kp); setContentView(l);
    }
    private int p(float v) { return Math.round(v * k); }
    private android.graphics.drawable.GradientDrawable bg(int c, float r) { android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(); g.setColor(c); g.setCornerRadius(p(r)); return g; }
    private TextView txt(String s, float sp, int c) { TextView t = new TextView(this); t.setText(s); t.setTextSize(sp); t.setTextColor(c); return t; }
    private void add(LinearLayout r, String n, Runnable f) { TextView b = txt(n, 16, 0xFFF2F5FB); b.setGravity(Gravity.CENTER); b.setPadding(0, p(16), 0, p(16)); b.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x44FFFFFF), bg(0xFF2C3857, 12), null)); b.setOnClickListener(v -> f.run()); LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(0, -2, 1); q.setMargins(r.getChildCount() == 0 ? 0 : p(8), p(8), 0, 0); r.addView(b, q); }
    /** Один невидимый пробел в начале, чтобы было что стирать на телевизоре. */
    private void reset() { guard = true; keys.setText("\u200B"); keys.setSelection(1); guard = false; }
    private Display tv() { return Desk.tv(this); }
    private boolean own() { return Desk.me != null && Desk.me.screenId() != 0 && Desk.me.inFront() && Desk.me.cursor() != null; }

    private boolean touch(MotionEvent e) {
        float ax = e.getX(), ay = e.getY(); switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: moved = two = false; downAt = e.getEventTime(); drag = downAt - lastTap < 280; lx = sx = ax; ly = sy = ay; break;
            case MotionEvent.ACTION_POINTER_DOWN: two = true; lx = mid(e, true); ly = mid(e, false); sx = lx; sy = ly; break;
            case MotionEvent.ACTION_POINTER_UP: break;
            case MotionEvent.ACTION_MOVE:
                if (two) { if (e.getPointerCount() < 2) break; float mx = mid(e, true), my = mid(e, false); if (Math.hypot(mx - sx, my - sy) > p(8)) moved = true; if (moved && Math.abs(my - ly) > p(3)) { scroll((my - ly) / p(24)); ly = my; } break; }
                if (!moved && Math.hypot(ax - sx, ay - sy) < p(6)) break; if (!moved && drag && !held) { held = true; press(MotionEvent.ACTION_DOWN); } moved = true; float dx = ax - lx, dy = ay - ly, a = 1.2f + Math.min(2.2f, (float) Math.hypot(dx, dy) / p(9)); move(dx * a / k * 1.5f, dy * a / k * 1.5f); lx = ax; ly = ay; break;
            case MotionEvent.ACTION_UP: if (held) { press(MotionEvent.ACTION_UP); held = false; } else if (!moved && two) right(); else if (!moved && e.getEventTime() - downAt < 350) { tap(); lastTap = e.getEventTime(); } break;
            case MotionEvent.ACTION_CANCEL: if (held) press(MotionEvent.ACTION_CANCEL); held = false;
        } return true;
    }
    private float mid(MotionEvent e, boolean h) { return h ? (e.getX(0) + e.getX(1)) / 2 : (e.getY(0) + e.getY(1)) / 2; }
    private void move(float dx, float dy) {
        Display s = tv(); if (s == null) return; android.graphics.Point z = new android.graphics.Point(); s.getRealSize(z); if (x < 0) { x = z.x / 2f; y = z.y / 2f; } x = Math.max(0, Math.min(z.x - 1, x + dx)); y = Math.max(0, Math.min(z.y - 1, y + dy)); show(s);
        if (held) press(MotionEvent.ACTION_MOVE); else if (own()) { MotionEvent h = event(MotionEvent.ACTION_HOVER_MOVE, InputDevice.SOURCE_MOUSE, 0); Desk.me.dispatchGenericMotionEvent(h); h.recycle(); }
    }
    private void show(Display s) { if (own()) { if (Remote.me != null) Remote.me.hide(); Cursor c = Desk.me.cursor(); c.setVisibility(View.VISIBLE); c.bringToFront(); c.at(x, y); } else if (Remote.me != null) Remote.me.move(s, x, y); }
    private long pressAt; private float px, py;
    private MotionEvent event(int a, int src, float scroll) { MotionEvent.PointerProperties[] pp = {new MotionEvent.PointerProperties()}; pp[0].id = 0; pp[0].toolType = src == InputDevice.SOURCE_MOUSE ? MotionEvent.TOOL_TYPE_MOUSE : MotionEvent.TOOL_TYPE_FINGER; MotionEvent.PointerCoords[] c = {new MotionEvent.PointerCoords()}; c[0].x = x; c[0].y = y; c[0].pressure = 1; c[0].size = 1; if (scroll != 0) c[0].setAxisValue(MotionEvent.AXIS_VSCROLL, scroll); long n = SystemClock.uptimeMillis(); if (a == MotionEvent.ACTION_DOWN) pressAt = n; return MotionEvent.obtain(a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_MOVE || a == MotionEvent.ACTION_UP ? pressAt : n, n, a, 1, pp, c, 0, 0, 1, 1, 0, 0, src, 0); }
    private void press(int a) {
        if (own()) { MotionEvent m = event(a, InputDevice.SOURCE_TOUCHSCREEN, 0); Desk.me.dispatchTouchEvent(m); m.recycle(); return; } Display s = tv(); if (s == null || Remote.me == null) return;
        if (a == MotionEvent.ACTION_DOWN) { px = x; py = y; } else if (a == MotionEvent.ACTION_UP) Remote.me.stroke(s.getDisplayId(), px, py, x - px, y - py, 400);
    }
    private boolean ready() { if (x < 0) move(0, 0); if (own() || Remote.me != null) return true; Toast.makeText(this, "Чтобы нажимать в чужих приложениях, включите «Управление с тачпада» в настройках рабочего стола", Toast.LENGTH_LONG).show(); return false; }
    private void tap() { if (!ready()) return; if (own()) { press(MotionEvent.ACTION_DOWN); press(MotionEvent.ACTION_UP); } else if (tv() != null) Remote.me.stroke(tv().getDisplayId(), x, y, 0, 0, 60); }
    private void right() { if (!ready()) return; if (own()) { View v = find(Desk.me.getWindow().getDecorView(), x, y); int[] at = new int[2]; for (; v != null; v = v.getParent() instanceof View ? (View) v.getParent() : null) { v.getLocationOnScreen(at); if (v.isLongClickable() && v.performLongClick(x - at[0], y - at[1])) return; } } else if (tv() != null) Remote.me.stroke(tv().getDisplayId(), x, y, 0, 0, 700); }
    static View find(View v, float x, float y) { if (v.getVisibility() != View.VISIBLE || v instanceof Cursor) return null; int[] a = new int[2]; v.getLocationOnScreen(a); if (x < a[0] || y < a[1] || x >= a[0] + v.getWidth() || y >= a[1] + v.getHeight()) return null; if (v instanceof ViewGroup) for (int i = ((ViewGroup) v).getChildCount() - 1; i >= 0; i--) { View r = find(((ViewGroup) v).getChildAt(i), x, y); if (r != null) return r; } return v; }
    private void scroll(float n) { if (!ready()) return; if (own()) { MotionEvent m = event(MotionEvent.ACTION_SCROLL, InputDevice.SOURCE_MOUSE, n); Desk.me.dispatchGenericMotionEvent(m); m.recycle(); } else if (tv() != null) Remote.me.stroke(tv().getDisplayId(), x, y, 0, n * 160, 90); }
    private void type(String s, boolean erase) {
        s = s.replace("\u200B", ""); if (own()) { View v = Desk.me.focused(); if (erase) { key(KeyEvent.KEYCODE_DEL); return; } if (s.isEmpty() || v == null) return; if (v instanceof EditText) { EditText t = (EditText) v; int a = Math.max(0, t.getSelectionStart()), b = Math.max(a, t.getSelectionEnd()); t.getText().replace(a, b, s); return; } InputConnection c = v.onCheckIsTextEditor() ? v.onCreateInputConnection(new EditorInfo()) : null; if (c != null) c.commitText(s, 1); else { KeyEvent[] ev = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(s.toCharArray()); if (ev != null) for (KeyEvent e : ev) Desk.me.dispatchKeyEvent(e); } }
        else if (Remote.me != null && tv() != null) Remote.me.type(tv().getDisplayId(), s, erase);
    }
    private void key(int c) { Desk.me.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, c)); Desk.me.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, c)); }
    private void enter() { if (own()) { View v = Desk.me.focused(); if (v instanceof EditText && ((EditText) v).getMaxLines() == 1) ((EditText) v).onEditorAction(EditorInfo.IME_ACTION_GO); else key(KeyEvent.KEYCODE_ENTER); } else if (Remote.me != null && tv() != null) Remote.me.enter(tv().getDisplayId()); }
    @Override protected void onDestroy() { if (Remote.me != null) Remote.me.hide(); super.onDestroy(); }
}
