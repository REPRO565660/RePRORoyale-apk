package com.repro.desktop;

import android.view.*;
import android.widget.*;
import java.math.*;

/** Калькулятор: четыре действия, скобки, степень, корень, проценты. */
final class Calc extends App {
    private String s = ""; private boolean done; private TextView out, in;
    @Override float[] size() { return new float[]{290, 400}; }
    @Override View create() {
        LinearLayout l = U.col(d); l.setPadding(U.d(8), U.d(4), U.d(8), U.d(8)); in = U.one(U.text(d, "", 14, U.FG2)); in.setGravity(Gravity.END); l.addView(in, U.lp(U.M, U.W, 6, 4, 6, 4)); out = U.one(U.text(d, "0", 30, U.FG)); out.setEllipsize(android.text.TextUtils.TruncateAt.START); out.setGravity(Gravity.END); l.addView(out, U.lp(U.M, U.W, 6, 0, 6, 8));
        String[][] k = {{"(", ")", "^", "√"}, {"C", "⌫", "%", "÷"}, {"7", "8", "9", "×"}, {"4", "5", "6", "−"}, {"1", "2", "3", "+"}, {"±", "0", ",", "="}};
        for (String[] r : k) { LinearLayout row = U.row(d); for (String x : r) { TextView b = U.text(d, x, 18, x.equals("=") ? 0xFFFFFFFF : U.FG); b.setGravity(Gravity.CENTER); b.setBackground(U.press(x.equals("=") ? U.accent : Character.isDigit(x.charAt(0)) ? U.BG2 : 0, 6)); b.setFocusable(true); b.setOnClickListener(v -> press(x)); LinearLayout.LayoutParams p = U.grow(U.M); p.setMargins(U.d(2), U.d(2), U.d(2), U.d(2)); row.addView(b, p); } l.addView(row, U.fill()); } return l;
    }
    void press(String x) {
        if (x.equals("C")) { s = ""; in.setText(""); } else if (x.equals("⌫")) { if (!s.isEmpty()) s = s.substring(0, s.length() - 1); }
        else if (x.equals("=")) { if (s.isEmpty()) return; in.setText(s + " ="); try { s = eval(s); done = true; } catch (ArithmeticException e) { out.setText(e.getMessage()); s = ""; return; } }
        else if (x.equals("±")) s = s.startsWith("−(") && s.endsWith(")") ? s.substring(2, s.length() - 1) : s.isEmpty() ? "−" : "−(" + s + ")";
        else { if (done && (Character.isDigit(x.charAt(0)) || "(√,".contains(x))) s = ""; s += x.equals(",") && (s.isEmpty() || !Character.isDigit(s.charAt(s.length() - 1))) ? "0," : x; }
        if (!x.equals("=")) done = false; out.setText(s.isEmpty() ? "0" : s);
    }
    static String eval(String e) { P p = new P(e.replace(" ", "")); double v = p.sum(); if (p.i < p.s.length()) throw new ArithmeticException("Ошибка в примере"); if (Double.isNaN(v) || Double.isInfinite(v)) throw new ArithmeticException("Нельзя вычислить"); if (v == 0) return "0"; BigDecimal b = new BigDecimal(v).round(new MathContext(12)).stripTrailingZeros(); String r = Math.abs(v) >= 1e15 || Math.abs(v) < 1e-9 ? b.toString() : b.toPlainString(); return r.replace('.', ',').replace("-", "−"); }
    private static final class P {
        final String s; int i; P(String s) { this.s = s; } boolean on(char c) { if (i < s.length() && s.charAt(i) == c) { i++; return true; } return false; }
        double sum() { double v = mul(); for (;;) { if (on('+')) v = add(v, 1); else if (on('−') || on('-')) v = add(v, -1); else return v; } }
        /** Как на обычном калькуляторе: 200 + 10 % это 220. */
        double add(double v, int sign) { double r = mul(); if (pct) { pct = false; r = v * r; } return BigDecimal.valueOf(v).add(BigDecimal.valueOf(sign * r)).doubleValue(); }
        boolean pct;
        double mul() { int st = i; double v = un(); boolean only = pct; for (;;) { if (on('×') || on('*')) { v *= un(); only = false; } else if (on('÷') || on('/')) { double r = un(); if (r == 0) throw new ArithmeticException("На ноль делить нельзя"); v /= r; only = false; } else { pct = only && st > 0; return v; } } }
        double un() { if (on('−') || on('-')) return -un(); if (on('√')) { double r = un(); if (r < 0) throw new ArithmeticException("Корень из отрицательного числа"); return Math.sqrt(r); } double v = at(); pct = false; while (on('%')) { v /= 100; pct = true; } if (on('^')) { v = Math.pow(v, un()); pct = false; } return v; }
        double at() { if (on('(')) { double v = sum(); on(')'); return v; } int b = i; while (i < s.length() && (Character.isDigit(s.charAt(i)) || s.charAt(i) == ',' || s.charAt(i) == '.' || s.charAt(i) == 'E' || i > b && s.charAt(i - 1) == 'E')) i++; try { return Double.parseDouble(s.substring(b, i).replace(',', '.').replace('−', '-')); } catch (NumberFormatException e) { throw new ArithmeticException("Ошибка в примере"); } }
    }
    @Override boolean key(int c, KeyEvent e) { if (e.isCtrlPressed()) return false; if (c == KeyEvent.KEYCODE_ENTER || c == KeyEvent.KEYCODE_NUMPAD_ENTER || c == KeyEvent.KEYCODE_EQUALS && !e.isShiftPressed()) { press("="); return true; } if (c == KeyEvent.KEYCODE_DEL) { press("⌫"); return true; } if (c == KeyEvent.KEYCODE_ESCAPE) { press("C"); return true; } char u = (char) e.getUnicodeChar(); String m = "*×/÷-−.,"; int i = m.indexOf(u); if (u != 0 && i >= 0 && i % 2 == 0) { press("" + m.charAt(i + 1)); return true; } if (u != 0 && "0123456789+()^%,".indexOf(u) >= 0) { press("" + u); return true; } return false; }
}
