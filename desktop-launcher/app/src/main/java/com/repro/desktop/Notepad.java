package com.repro.desktop;

import android.graphics.Typeface;
import android.text.*;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.*;
import java.util.Locale;

/** Блокнот: открыть, изменить, сохранить, найти, отменить. */
final class Notepad extends App {
    private File file; private boolean dirty, loading; private EditText t; private TextView status; private float font = 14; private final java.util.ArrayDeque<String> undo = new java.util.ArrayDeque<>(); private long undoAt;
    Notepad(String p) { file = p == null ? null : new File(p); }
    @Override View create() {
        LinearLayout l = U.col(d), b = U.row(d); b.setPadding(U.d(6), U.d(5), U.d(6), U.d(5));
        b.addView(U.button(d, "Сохранить", true, () -> save(null))); b.addView(U.button(d, "Сохранить как", false, () -> saveAs(null)), U.lp(U.W, U.W, 6, 0, 0, 0)); b.addView(U.button(d, "Отменить", false, this::undo), U.lp(U.W, U.W, 6, 0, 0, 0));
        EditText f = U.edit(d, "Найти"); LinearLayout.LayoutParams p = U.grow(U.W); p.leftMargin = U.d(6); b.addView(f, p); U.onEnter(f, () -> find(f.getText().toString())); b.addView(U.iconBtn(d, "min", "Мельче", () -> size(-2)), U.lp(32, 32)); b.addView(U.iconBtn(d, "plus", "Крупнее", () -> size(2)), U.lp(32, 32)); l.addView(b, U.lp(U.M, U.W));
        t = U.edit(d, "Начните печатать"); t.setSingleLine(false); t.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES); t.setGravity(Gravity.TOP); t.setBackgroundColor(U.dark ? 0xFF111727 : 0xFFFFFFFF); t.setTypeface(Typeface.MONOSPACE); t.setVerticalScrollBarEnabled(true); size(0); l.addView(t, U.fill());
        t.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int n, int m) { long now = System.currentTimeMillis(); if (!loading && now - undoAt > 700) { undo.push(s.toString()); if (undo.size() > 60) undo.removeLast(); undoAt = now; } }
            public void onTextChanged(CharSequence s, int a, int n, int m) { } public void afterTextChanged(Editable e) { if (!loading) { dirty = true; info(); } } });
        status = U.text(d, "", 12, U.FG2); status.setPadding(U.d(10), U.d(5), U.d(10), U.d(6)); l.addView(status, U.lp(U.M, U.W)); return l;
    }
    @Override void opened() {
        info(); if (file == null) { t.post(t::requestFocus); return; }
        loading = true; File f = file; t.setEnabled(false);
        U.bg(() -> { String s = null, err = null; try { if (f.length() > 2_000_000) throw new IOException("Файл больше 2 МБ, для блокнота это слишком много"); byte[] x = java.nio.file.Files.readAllBytes(f.toPath()); try { s = StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(x)).toString(); } catch (CharacterCodingException e) { s = new String(x, "windows-1251"); } if (s.indexOf('\0') >= 0) throw new IOException("Это не текстовый файл"); } catch (IOException e) { err = e.getMessage(); }
            String r = s, q = err; U.ui(() -> { t.setEnabled(true); if (q != null) { d.note("Не открылось. " + q); file = null; } else t.setText(r); loading = false; dirty = false; info(); }); });
    }
    private void info() { String s = t.getText().toString(); int lines = 1; for (int i = 0; i < s.length(); i++) if (s.charAt(i) == '\n') lines++; status.setText("Строк: " + lines + "   Знаков: " + s.length() + (dirty ? "   Не сохранено" : file != null ? "   Сохранено" : "")); String n = (dirty ? "• " : "") + (file == null ? "Новый текст" : file.getName()); if (!n.equals(w.title())) w.title(n); }
    private void size(float v) { font = Math.max(10, Math.min(36, font + v)); t.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.d(font)); }
    private void undo() { if (undo.isEmpty()) return; loading = true; t.setText(undo.pop()); t.setSelection(t.length()); loading = false; dirty = true; info(); }
    private void find(String q) { if (q.isEmpty()) return; String s = t.getText().toString().toLowerCase(Locale.ROOT), k = q.toLowerCase(Locale.ROOT); int i = s.indexOf(k, Math.max(0, t.getSelectionEnd())); if (i < 0) i = s.indexOf(k); if (i < 0) { d.note("Не найдено"); return; } t.requestFocus(); t.setSelection(i, Math.min(t.length(), i + q.length())); }
    private void save(Runnable then) {
        if (loading) return; if (file == null) { saveAs(then); return; }
        try { // сначала во временный файл, чтобы сбой не испортил старый
            File tmp = new File(file.getParentFile(), "." + file.getName() + ".tmp"); java.nio.file.Files.write(tmp.toPath(), t.getText().toString().getBytes(StandardCharsets.UTF_8)); java.nio.file.Files.move(tmp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING); dirty = false; info(); if (then != null) then.run();
        } catch (IOException e) { d.note("Сохранить не удалось. Проверьте доступ к файлам и свободное место"); }
    }
    private void saveAs(Runnable then) {
        File dir = file != null ? file.getParentFile() : new File(Explorer.home(), "Documents");
        d.ask("Имя файла (папка: " + dir.getName() + ")", file != null ? file.getName() : "Текст.txt", n -> { String b = FileOps.badName(n); if (b != null) { d.note(b); return; } dir.mkdirs(); File old = file, f = new File(dir, n.contains(".") ? n : n + ".txt"); if (!f.equals(old)) f = FileOps.free(dir, f.getName()); file = f; save(then); if (dirty) file = old; });
    }
    @Override boolean canClose() { if (!dirty) return true; w.show(); d.dialog("Сохранить изменения?", U.text(d, file == null ? "Текст ещё не сохранён." : file.getName(), 13, U.FG2), "Сохранить", (Runnable) () -> save(w::forceClose), "Не сохранять", (Runnable) w::forceClose, "Отмена", (Runnable) () -> { }); return false; }
    @Override boolean key(int c, KeyEvent e) { if (!e.isCtrlPressed() || e.isAltPressed()) return false; if (c == KeyEvent.KEYCODE_S) { save(null); return true; } if (c == KeyEvent.KEYCODE_Z) { undo(); return true; } if (c == KeyEvent.KEYCODE_N) { d.open("notepad", null); return true; } return false; }
}
