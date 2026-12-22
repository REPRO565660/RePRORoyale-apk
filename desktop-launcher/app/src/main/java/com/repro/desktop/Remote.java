package com.repro.desktop;

import android.accessibilityservice.*;
import android.graphics.*;
import android.os.Bundle;
import android.view.*;
import android.view.accessibility.*;

/** Нажатия с тачпада в чужих приложениях на телевизоре. Включает пользователь. Содержимое экрана не читает, кроме поля, куда идёт набор. */
public final class Remote extends AccessibilityService {
    static Remote me; private Cursor cur; private WindowManager wm; private int shownOn = -1;
    @Override protected void onServiceConnected() { me = this; }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { }
    @Override public boolean onUnbind(android.content.Intent i) { hide(); me = null; return super.onUnbind(i); }
    void hide() { if (cur != null) try { wm.removeView(cur); } catch (RuntimeException ignored) { } cur = null; shownOn = -1; }
    void move(Display s, float x, float y) {
        if (shownOn != s.getDisplayId()) { hide(); try { wm = createDisplayContext(s).createWindowContext(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, null).getSystemService(WindowManager.class); cur = new Cursor(this); WindowManager.LayoutParams p = new WindowManager.LayoutParams(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT); p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS; wm.addView(cur, p); shownOn = s.getDisplayId(); } catch (RuntimeException e) { cur = null; return; } }
        cur.at(x, y);
    }
    void stroke(int display, float x, float y, float dx, float dy, int ms) { Path p = new Path(); p.moveTo(Math.max(0, x), Math.max(0, y)); if (dx != 0 || dy != 0) p.lineTo(Math.max(0, x + dx), Math.max(0, y + dy)); dispatchGesture(new GestureDescription.Builder().setDisplayId(display).addStroke(new GestureDescription.StrokeDescription(p, 0, ms)).build(), null, null); }
    private AccessibilityNodeInfo field(int display) { java.util.List<AccessibilityWindowInfo> l = getWindowsOnAllDisplays().get(display); if (l != null) for (AccessibilityWindowInfo w : l) { AccessibilityNodeInfo r = w.getRoot(), f = r == null ? null : r.findFocus(AccessibilityNodeInfo.FOCUS_INPUT); if (f != null && f.isEditable()) return f; } return null; }
    boolean type(int display, String s, boolean erase) {
        AccessibilityNodeInfo f = field(display); if (f == null || f.isPassword()) return false; String t = f.isShowingHintText() || f.getText() == null ? "" : f.getText().toString(); int a = f.getTextSelectionStart(), b = f.getTextSelectionEnd(); if (a < 0 || b > t.length() || a > b) a = b = t.length(); if (erase && a == b && a > 0) a--; String n = t.substring(0, a) + s + t.substring(b);
        Bundle x = new Bundle(); x.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, n); boolean ok = f.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, x); Bundle y = new Bundle(); y.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, a + s.length()); y.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, a + s.length()); f.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, y); return ok;
    }
    boolean enter(int display) { AccessibilityNodeInfo f = field(display); return f != null && f.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.getId()); }
}
