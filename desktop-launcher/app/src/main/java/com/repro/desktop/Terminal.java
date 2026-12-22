package com.repro.desktop;

import android.graphics.Typeface;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;

/** Терминал с правами обычного приложения, без root. */
final class Terminal extends App {
    private Process p; private OutputStream in; private TextView out; private ScrollView sc; private EditText cmd; private final List<String> hist = new ArrayList<>(); private int at; private final StringBuilder buf = new StringBuilder(); private boolean queued, gone;
    @Override View create() { LinearLayout l = U.col(d); l.setBackgroundColor(0xFF0B0F18); sc = new ScrollView(d); out = U.text(d, "", 13, 0xFFD6E2F5); out.setTypeface(Typeface.MONOSPACE); out.setPadding(U.d(10), U.d(8), U.d(10), U.d(8)); out.setTextIsSelectable(true); sc.addView(out); l.addView(sc, U.fill()); LinearLayout r = U.row(d); r.setPadding(U.d(6), U.d(4), U.d(6), U.d(6)); cmd = U.edit(d, "Команда, например: ls"); cmd.setTypeface(Typeface.MONOSPACE); cmd.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS); r.addView(cmd, U.grow(U.W)); U.onEnter(cmd, this::send); r.addView(U.button(d, "Ввод", true, this::send), U.lp(U.W, U.W, 6, 0, 0, 0)); l.addView(r, U.lp(U.M, U.W)); return l; }
    @Override void opened() {
        try { ProcessBuilder b = new ProcessBuilder("sh").redirectErrorStream(true); File h = Explorer.home(); b.directory(h.canRead() ? h : d.getFilesDir()); b.environment().put("HOME", d.getFilesDir().getPath()); p = b.start(); in = p.getOutputStream(); } catch (IOException e) { put("Не удалось запустить sh: " + e.getMessage()); return; }
        put("Обычные права, без root. Работают ls, cd, cat, cp, ping и другие команды.\n"); Process q = p; Thread t = new Thread(() -> { try (Reader r = new InputStreamReader(q.getInputStream())) { char[] c = new char[4096]; for (int n; (n = r.read(c)) > 0; ) { put(new String(c, 0, n)); if (n == c.length) Thread.sleep(5); } } catch (IOException | InterruptedException ignored) { } put("\n[процесс завершён]\n"); }, "terminal"); t.setDaemon(true); t.start(); cmd.post(cmd::requestFocus);
    }
    private void put(String s) { synchronized (buf) { buf.append(s); if (buf.length() > 60000) buf.delete(0, buf.length() - 40000); if (queued) return; queued = true; } U.ui.postDelayed(() -> { String t; synchronized (buf) { queued = false; t = buf.toString(); } if (gone) return; out.setText(t); sc.post(() -> sc.scrollTo(0, out.getHeight())); }, 60); }
    private void send() { String c = cmd.getText().toString(); cmd.setText(""); if (c.trim().equals("clear")) { synchronized (buf) { buf.setLength(0); } put(""); return; } if (!c.trim().isEmpty()) { hist.add(c); at = hist.size(); } put("$ " + c + "\n"); OutputStream o = in; if (o != null) U.bg(() -> { try { o.write((c + "\n").getBytes("UTF-8")); o.flush(); } catch (IOException e) { put("[терминал уже закрыт]\n"); } }); }
    @Override void closed() { gone = true; if (p != null) p.destroy(); }
    @Override boolean key(int c, KeyEvent e) { if (cmd.hasFocus() && (c == KeyEvent.KEYCODE_DPAD_UP || c == KeyEvent.KEYCODE_DPAD_DOWN) && !hist.isEmpty() && !e.isCtrlPressed()) { at = Win.clamp(at + (c == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1), 0, hist.size()); cmd.setText(at < hist.size() ? hist.get(at) : ""); cmd.setSelection(cmd.length()); return true; } return false; }
}
