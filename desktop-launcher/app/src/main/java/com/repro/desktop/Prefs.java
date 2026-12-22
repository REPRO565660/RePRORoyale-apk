package com.repro.desktop;

import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Environment;
import android.provider.Settings;
import android.view.*;
import android.widget.*;

/** Настройки рабочего стола и разрешений. */
final class Prefs extends App {
    private LinearLayout l;
    @Override float[] size() { return new float[]{540, 430}; }
    @Override View create() { ScrollView s = new ScrollView(d); l = U.col(d); l.setPadding(U.d(18), U.d(8), U.d(18), U.d(18)); s.addView(l); draw(); return s; }
    private void head(String t) { l.addView(U.bold(d, t, 15, U.FG), U.lp(U.M, U.W, 0, 14, 0, 6)); }
    private void line(String t, String sub, View v) { LinearLayout r = U.row(d), c = U.col(d); c.addView(U.text(d, t, 13.5f, U.FG)); if (sub != null) { TextView s = U.text(d, sub, 12, U.FG2); s.setLineSpacing(U.d(2), 1); c.addView(s, U.lp(U.W, U.W, 0, 3, 12, 0)); } r.addView(c, U.grow(U.W)); if (v != null) r.addView(v); l.addView(r, U.lp(U.M, U.W, 0, 6, 0, 6)); }
    private void sw(String t, String sub, boolean on, java.util.function.Consumer<Boolean> f) { Switch s = new Switch(d); s.setChecked(on); s.setContentDescription(t); s.setThumbTintList(android.content.res.ColorStateList.valueOf(U.accent)); s.setTrackTintMode(android.graphics.PorterDuff.Mode.SRC_IN); s.setTrackTintList(android.content.res.ColorStateList.valueOf(on ? U.accent : U.FG2)); s.setOnCheckedChangeListener((b, v) -> { s.setTrackTintList(android.content.res.ColorStateList.valueOf(v ? U.accent : U.FG2)); f.accept(v); }); line(t, sub, s); }
    /** Цвета и размеры задаются при создании окна, поэтому остальные окна закрываем. Несохранённый текст сначала спросит о себе. */
    private void look(java.util.function.Consumer<SharedPreferences.Editor> f) {
        for (Win x : new java.util.ArrayList<>(d.wins)) if (!x.app.canClose()) { U.ui(this::draw); return; }
        SharedPreferences.Editor e = d.sp.edit(); f.accept(e); e.apply();
        U.ui(() -> { for (Win x : new java.util.ArrayList<>(d.wins)) x.forceClose(); d.build(); d.open("settings", null); });
    }
    private void allow(String t, String sub, boolean ok, Runnable r) { line(t, sub, ok ? U.text(d, "Разрешено", 13, U.FG2) : U.button(d, "Разрешить", true, r)); }
    private void draw() {
        l.removeAllViews(); SharedPreferences sp = d.sp; Uri me = Uri.parse("package:" + d.getPackageName()); head("Вид");
        sw("Тёмная тема", "При смене темы, цвета или размера открытые окна закроются", U.dark, v -> look(p -> p.putBoolean("dark", v)));
        LinearLayout c = U.row(d); for (int a : new int[]{0xFF3D7EFF, 0xFF1C9A76, 0xFFD9632B, 0xFFB8408C, 0xFF7A5BE0}) { ImageView b = new ImageView(d); b.setImageDrawable(U.accent == a ? new Ico("check", 0xFFFFFFFF) : null); b.setPadding(U.d(5), U.d(5), U.d(5), U.d(5)); b.setBackground(U.press(a, 14)); b.setContentDescription("Цвет"); b.setFocusable(true); b.setOnClickListener(v -> look(p -> p.putInt("accent", a))); c.addView(b, U.lp(28, 28, 6, 0, 0, 0)); } line("Главный цвет", null, c);
        LinearLayout z = U.row(d); int k = sp.getInt("scale", 100); z.addView(U.iconBtn(d, "min", "Мельче", () -> look(p -> p.putInt("scale", Math.max(70, k - 10)))), U.lp(34, 34)); z.addView(U.text(d, k + "%", 13.5f, U.FG)); z.addView(U.iconBtn(d, "plus", "Крупнее", () -> look(p -> p.putInt("scale", Math.min(160, k + 10)))), U.lp(34, 34)); line("Размер всего на экране", null, z);
        LinearLayout walls = U.row(d); for (int i = 0; i < Desk.PAPERS.length; i++) { int n = i; ImageView b = new ImageView(d); b.setScaleType(ImageView.ScaleType.CENTER_CROP); b.setImageDrawable(Desk.paper(i)); b.setClipToOutline(true); b.setBackground(U.round(U.BG2, 6)); b.setContentDescription("Обои " + (i + 1)); b.setFocusable(true); b.setOnClickListener(v -> { sp.edit().putString("wall", "" + n).apply(); d.wallpaper(); }); walls.addView(b, U.lp(52, 34, 6, 0, 0, 0)); } line("Обои", "Своё фото: в проводнике откройте меню файла и выберите «Сделать обоями»", walls);
        head("Работа"); sw("Открывать одним нажатием", "Иначе нужно нажать дважды", sp.getBoolean("oneclick", false), v -> sp.edit().putBoolean("oneclick", v).apply());
        sw("Приложения телефона в окнах", "Зависит от прошивки. Если приложения открываются плохо, выключите", d.freeform(), v -> sp.edit().putBoolean("freeform", v).apply());
        LinearLayout e = U.row(d); int cur = sp.getInt("search", 0); for (int i = 0; i < Browser.SEARCH.length; i++) { int n = i; e.addView(U.button(d, Browser.SEARCH[i][0], i == cur, () -> { sp.edit().putInt("search", n).apply(); draw(); }), U.lp(U.W, U.W, 5, 0, 0, 0)); } line("Поиск в браузере", null, e);
        ComponentName home = new ComponentName(d, "com.repro.desktop.HomeAlias"); boolean on = d.getPackageManager().getComponentEnabledSetting(home) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
        sw("Может быть главным экраном телефона", "Кнопка «Домой» будет открывать этот стол, если вы выберете его в настройках", on, v -> { d.getPackageManager().setComponentEnabledSetting(home, v ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP); if (v) d.go(new Intent(Settings.ACTION_HOME_SETTINGS)); });
        head("Разрешения"); allow("Файлы", "Проводник, фото и плеер", Environment.isExternalStorageManager(), () -> d.go(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, me)));
        allow("Поверх других приложений", "Кнопка возврата на рабочий стол", Settings.canDrawOverlays(d), () -> d.go(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, me)));
        allow("Уведомления", "Список уведомлений на панели задач", Notes.me != null, () -> d.go(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        allow("Управление с тачпада", "Нужно только со вторым экраном, чтобы нажимать в чужих приложениях", Remote.me != null, () -> d.go(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        l.addView(U.button(d, "Обновить список", false, this::draw), U.lp(U.W, U.W, 0, 8, 0, 0)); head("Клавиши"); TextView t = U.text(d, "Ctrl+Esc: Пуск\nAlt+F4: закрыть окно\nCtrl+Tab: следующее окно\nCtrl+Alt+стрелки: половина экрана, развернуть, свернуть\nCtrl+Alt+D: показать рабочий стол\nCtrl+Alt+E: проводник", 13, U.FG2); t.setLineSpacing(U.d(4), 1); l.addView(t);
    }
}
