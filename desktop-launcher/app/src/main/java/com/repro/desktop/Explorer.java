package com.repro.desktop;

import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.*;
import android.os.storage.*;
import android.provider.Settings;
import android.util.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;

/** Проводник: просмотр, поиск, копирование, перенос, архивы. */
final class Explorer extends App {
    private static List<File> clip = new ArrayList<>(); private static boolean cut;
    private static final LruCache<String, Bitmap> thumbs = new LruCache<>(120);
    private File dir; private final Deque<File> hist = new ArrayDeque<>(), future = new ArrayDeque<>();
    private List<File> files = new ArrayList<>(); private final Set<File> sel = new LinkedHashSet<>();
    private EditText path, find; private GridView grid; private TextView status, empty; private LinearLayout side; private View allow;
    private boolean tiles, multi, searching, busy; private int job; private final Ad ad = new Ad();

    Explorer(String p) { dir = p != null ? new File(p) : home(); }
    static File home() { return Environment.getExternalStorageDirectory(); }
    @Override float[] size() { return new float[]{690, 430}; }

    @Override View create() {
        tiles = d.sp.getBoolean("tiles", false); LinearLayout l = U.col(d), t = U.row(d); t.setPadding(U.d(6), U.d(5), U.d(6), U.d(5));
        t.addView(U.iconBtn(d, "back", "Назад", this::back), U.lp(32, 32)); t.addView(U.iconBtn(d, "fwd", "Вперёд", () -> { if (!future.isEmpty()) { hist.push(dir); show(future.pop()); } }), U.lp(32, 32)); t.addView(U.iconBtn(d, "up", "На уровень выше", this::up), U.lp(32, 32));
        path = U.edit(d, "Путь к папке"); t.addView(path, new LinearLayout.LayoutParams(0, U.W, 3)); U.onEnter(path, () -> { File f = new File(path.getText().toString().trim()); if (f.isDirectory()) go(f); else if (f.isFile()) d.openFile(f); else d.note("Такой папки нет"); d.hideKeyboard(); });
        find = U.edit(d, "Поиск в папке"); LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(0, U.W, 2); fp.leftMargin = U.d(6); t.addView(find, fp); U.onEnter(find, this::search);
        t.addView(U.iconBtn(d, "reload", "Обновить", () -> show(dir)), U.lp(32, 32)); l.addView(t, U.lp(U.M, U.W));
        LinearLayout a = U.row(d); a.setPadding(U.d(6), 0, U.d(6), U.d(5));
        a.addView(U.button(d, "Создать", false, () -> { int[] p = at(a); d.menu(p[0], p[1], "Папку", (Runnable) () -> make(true), "Текстовый файл", (Runnable) () -> make(false)); }));
        a.addView(U.button(d, "Выбрать", false, () -> { multi = !multi; sel.clear(); refresh(); }), U.lp(U.W, U.W, 6, 0, 0, 0)); a.addView(U.button(d, "Вставить", false, this::paste), U.lp(U.W, U.W, 6, 0, 0, 0));
        a.addView(U.button(d, "Действия", false, () -> { int[] p = at(a); actions(p[0] + U.d(200), p[1]); }), U.lp(U.W, U.W, 6, 0, 0, 0));
        a.addView(new Space(d), U.grow(1)); a.addView(U.iconBtn(d, "list", "Порядок", () -> { int[] p = at(a); sortMenu(p[0] + a.getWidth(), p[1]); }), U.lp(32, 32)); a.addView(U.iconBtn(d, "grid", "Плитка или список", () -> { tiles = !tiles; d.sp.edit().putBoolean("tiles", tiles).apply(); mode(); }), U.lp(32, 32)); l.addView(a, U.lp(U.M, U.W));
        LinearLayout m = new LinearLayout(d); ScrollView ss = new ScrollView(d); side = U.col(d); side.setPadding(U.d(5), 0, U.d(5), 0); ss.addView(side); m.addView(ss, U.lp(142, U.M));
        FrameLayout f = new FrameLayout(d); grid = new GridView(d); grid.setSelector(new android.graphics.drawable.ColorDrawable(0)); grid.setClipToPadding(false); grid.setPadding(U.d(4), 0, U.d(4), U.d(8)); grid.setAdapter(ad); f.addView(grid);
        empty = U.text(d, "", 13, U.FG2); empty.setGravity(Gravity.CENTER); f.addView(empty, new FrameLayout.LayoutParams(U.W, U.W, Gravity.CENTER));
        LinearLayout al = U.col(d); al.setGravity(Gravity.CENTER); al.setBackgroundColor(U.BG); al.setClickable(true); al.setPadding(U.d(20), 0, U.d(20), 0); TextView at = U.text(d, "Проводнику нужен доступ к файлам телефона.", 14, U.FG); at.setGravity(Gravity.CENTER); al.addView(at);
        al.addView(U.button(d, "Разрешить доступ", true, () -> { if (!d.go(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + d.getPackageName())))) d.go(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)); }), U.lp(U.W, U.W, 0, 12, 0, 0)); al.addView(U.button(d, "Проверить снова", false, () -> show(dir)), U.lp(U.W, U.W, 0, 8, 0, 0)); allow = al; f.addView(al);
        m.addView(f, U.grow(U.M)); l.addView(m, U.fill()); status = U.one(U.text(d, "", 12, U.FG2)); status.setPadding(U.d(10), U.d(5), U.d(10), U.d(6)); l.addView(status, U.lp(U.M, U.W));
        U.context(f, this::actions); grid.setOnTouchListener(null); sideBar(); mode(); return l;
    }
    private int[] at(View v) { int[] p = new int[2]; v.getLocationOnScreen(p); p[1] += v.getHeight(); return p; }
    @Override void opened() { show(dir); }
    @Override void closed() { job++; }
    private void sideBar() {
        side.removeAllViews(); String[][] s = {{"Память", "phone", ""}, {"Загрузки", "down", "Download"}, {"Документы", "text", "Documents"}, {"Фото", "image", "DCIM"}, {"Картинки", "image", "Pictures"}, {"Видео", "play", "Movies"}, {"Музыка", "music", "Music"}};
        for (String[] x : s) place(x[0], x[1], x[2].isEmpty() ? home() : new File(home(), x[2]));
        try { for (StorageVolume v : d.getSystemService(StorageManager.class).getStorageVolumes()) if (!v.isPrimary() && v.getDirectory() != null) place(v.getDescription(d), "sd", v.getDirectory()); } catch (RuntimeException ignored) { }
    }
    private void place(String n, String ic, File f) {
        LinearLayout r = U.row(d); r.setPadding(U.d(8), U.d(7), U.d(6), U.d(7)); r.setBackground(U.press(0, 6)); r.setFocusable(true); ImageView i = new ImageView(d); i.setImageDrawable(new Ico(ic, U.accent)); r.addView(i, U.lp(18, 18)); r.addView(U.one(U.text(d, n, 13, U.FG)), U.lp(U.W, U.W, 8, 0, 0, 0));
        r.setOnClickListener(v -> { if (f.isDirectory() || !Environment.isExternalStorageManager()) go(f); else d.note("Папки «" + n + "» пока нет"); }); side.addView(r, U.lp(U.M, U.W));
    }
    private void mode() { grid.setNumColumns(tiles ? GridView.AUTO_FIT : 1); grid.setColumnWidth(U.d(92)); grid.setAdapter(ad); }

    void go(File f) { if (!f.equals(dir)) { hist.push(dir); future.clear(); } show(f); }
    @Override boolean back() { if (hist.isEmpty()) return searching && reset(); future.push(dir); show(hist.pop()); return true; }
    private boolean reset() { show(dir); return true; }
    private void up() { File p = dir.getParentFile(); if (dir.equals(home()) || p == null || p.list() == null) d.note("Выше доступа нет"); else go(p); }
    void show(File f) {
        dir = f; sel.clear(); searching = false; find.setText(""); path.setText(f.getPath()); w.title(f.equals(home()) ? "Проводник" : f.getName()); allow.setVisibility(Environment.isExternalStorageManager() ? View.GONE : View.VISIBLE);
        int j = ++job; U.bg(() -> { File[] l = f.listFiles(); List<File> r = new ArrayList<>(); boolean hid = d.sp.getBoolean("hidden", false); if (l != null) for (File x : l) if (hid || !x.getName().startsWith(".")) r.add(x); order(r); U.ui(() -> { if (j == job) { files = r; empty.setText(l == null ? "Нет доступа к этой папке" : r.isEmpty() ? "Папка пуста" : ""); refresh(); } }); });
    }
    private void order(List<File> l) {
        int s = d.sp.getInt("sort", 0); Map<File, Long> num = new HashMap<>(); Map<File, Boolean> isDir = new HashMap<>(); // значения снимаем заранее: файлы могут меняться во время сортировки
        for (File f : l) { isDir.put(f, f.isDirectory()); num.put(f, s == 1 ? f.lastModified() : s == 2 ? f.length() : 0L); }
        java.text.Collator c = java.text.Collator.getInstance(new Locale("ru"));
        l.sort((a, b) -> { boolean x = isDir.get(a), y = isDir.get(b); if (x != y) return x ? -1 : 1; int r = s == 3 ? U.ext(a.getName()).compareTo(U.ext(b.getName())) : Long.compare(num.get(b), num.get(a)); return r != 0 ? r : c.compare(a.getName(), b.getName()); });
    }
    private void sortMenu(int x, int y) {
        String[] n = {"По имени", "Сначала новые", "Сначала большие", "По типу"}; Object[] m = new Object[10]; int cur = d.sp.getInt("sort", 0);
        for (int i = 0; i < 4; i++) { int k = i; m[i * 2] = (i == cur ? "• " : "") + n[i]; m[i * 2 + 1] = (Runnable) () -> { d.sp.edit().putInt("sort", k).apply(); show(dir); }; }
        boolean h = d.sp.getBoolean("hidden", false); m[8] = h ? "Не показывать скрытые" : "Показывать скрытые"; m[9] = (Runnable) () -> { d.sp.edit().putBoolean("hidden", !h).apply(); show(dir); }; d.menu(x, y, m);
    }
    private void search() {
        String q = find.getText().toString().trim().toLowerCase(Locale.ROOT); d.hideKeyboard(); if (q.isEmpty()) { show(dir); return; }
        searching = true; sel.clear(); int j = ++job; status.setText("Ищу…"); U.bg(() -> { List<File> r = new ArrayList<>(); FileOps.find(dir, q, r, () -> j != job); order(r); U.ui(() -> { if (j == job) { files = r; empty.setText(r.isEmpty() ? "Ничего не найдено" : ""); refresh(); } }); });
    }
    private void refresh() {
        ad.notifyDataSetChanged(); if (busy) return; long s = 0; for (File f : sel) s += f.isDirectory() ? 0 : f.length();
        String t = "Объектов: " + files.size(); if (!sel.isEmpty()) t += "   Выбрано: " + sel.size() + (s > 0 ? ", " + U.size(s) : ""); else if (multi) t += "   Режим выбора: отметьте нужные файлы";
        try { t += "   Свободно: " + U.size(dir.getUsableSpace()); } catch (SecurityException ignored) { } status.setText(t);
    }
    private void pick(File f) { if (multi) { if (!sel.remove(f)) sel.add(f); } else { sel.clear(); sel.add(f); } refresh(); }
    private void openIt(File f) { if (multi) { pick(f); return; } if (f.isDirectory()) go(f); else d.openFile(f); }

    private void actions(int x, int y) {
        List<Object> m = new ArrayList<>(); List<File> s = new ArrayList<>(sel);
        if (!s.isEmpty()) {
            if (s.size() == 1) { File f = s.get(0); m.add("Открыть"); m.add((Runnable) () -> { if (f.isDirectory()) go(f); else d.openFile(f); });
                if (f.isDirectory()) { m.add("Открыть в новом окне"); m.add((Runnable) () -> d.open("explorer", f.getPath())); }
                else { m.add("Открыть с помощью"); m.add((Runnable) () -> d.openWith(f)); if (!U.in(U.ext(f.getName()), U.TXT)) { m.add("Открыть в блокноте"); m.add((Runnable) () -> d.open("notepad", f.getPath())); } } }
            m.add("Копировать"); m.add((Runnable) () -> { clip = s; cut = false; d.note("Скопировано: " + s.size()); }); m.add("Вырезать"); m.add((Runnable) () -> { clip = s; cut = true; refresh(); });
            if (s.size() == 1) { File f = s.get(0); m.add("Переименовать"); m.add((Runnable) () -> rename(f)); if (U.ext(f.getName()).equals("zip")) { m.add("Распаковать"); m.add((Runnable) () -> work("Распаковка", p -> FileOps.unzip(f, FileOps.free(f.getParentFile(), f.getName().substring(0, f.getName().length() - 4)), p))); }
                if (U.in(U.ext(f.getName()), U.IMG)) { m.add("Сделать обоями"); m.add((Runnable) () -> { d.sp.edit().putString("wall", f.getPath()).apply(); d.wallpaper(); }); } }
            m.add("Сжать в ZIP"); m.add((Runnable) () -> { File at = s.get(0).getParentFile(); work("Архивация", p -> FileOps.zip(s, FileOps.free(at, (s.size() == 1 ? s.get(0).getName() : "Архив") + ".zip"), p)); });
            boolean plain = true; for (File f : s) plain &= f.isFile(); if (plain) { m.add("Поделиться"); m.add((Runnable) () -> share(s)); }
            m.add("Удалить"); m.add((Runnable) () -> remove(s)); m.add("Свойства"); m.add((Runnable) () -> props(s));
        } else {
            m.add("Создать папку"); m.add((Runnable) () -> make(true)); m.add("Создать текстовый файл"); m.add((Runnable) () -> make(false));
            m.add("Обновить"); m.add((Runnable) () -> show(dir));
        }
        if (!clip.isEmpty()) { m.add("Вставить (" + clip.size() + ")"); m.add((Runnable) this::paste); }
        m.add("Выделить всё"); m.add((Runnable) () -> { multi = true; sel.addAll(files); refresh(); }); d.menu(x, y, m.toArray());
    }
    private interface Job { void run(java.util.function.Consumer<String> say) throws IOException; }
    private void work(String name, Job j) {
        busy = true; status.setText(name + "…"); long[] t = {0};
        U.io(() -> { String err = null; try { j.run(s -> { long n = SystemClock.uptimeMillis(); if (n - t[0] > 150) { t[0] = n; U.ui(() -> { if (busy) status.setText(name + ": " + s); }); } }); } catch (IOException | RuntimeException e) { err = e.getMessage() == null ? "неизвестная ошибка" : e.getMessage(); }
            String r = err; U.ui(() -> { busy = false; d.note(r == null ? name + ": готово" : name + " не удалось. " + r); show(dir); }); });
    }
    private void paste() {
        if (clip.isEmpty()) { d.note("Сначала скопируйте файлы"); return; } List<File> l = clip; boolean mv = cut; File to = dir; if (mv) clip = new ArrayList<>();
        work(mv ? "Перенос" : "Копирование", p -> { for (File f : l) FileOps.transfer(f, to, mv, p); });
    }
    private void make(boolean folder) {
        d.ask(folder ? "Имя новой папки" : "Имя нового файла", folder ? "Новая папка" : "Новый файл.txt", n -> { String b = FileOps.badName(n); if (b != null) { d.note(b); return; } File f = FileOps.free(dir, n);
            try { if (folder ? !f.mkdir() : !f.createNewFile()) throw new IOException(); show(dir); if (!folder) d.openFile(f); } catch (IOException e) { d.note("Здесь создать не получилось: нет доступа"); } });
    }
    private void rename(File f) { d.ask("Новое имя", f.getName(), n -> { if (n.equals(f.getName())) return; String b = FileOps.badName(n); File to = new File(f.getParentFile(), n); if (b == null && to.exists() && !n.equalsIgnoreCase(f.getName())) b = "Файл с таким именем уже есть"; if (b == null && !f.renameTo(to)) b = "Переименовать не удалось"; if (b != null) d.note(b); show(dir); }); }
    private void remove(List<File> s) { d.dialog(s.size() == 1 ? "Удалить «" + s.get(0).getName() + "»?" : "Удалить выбранное: " + s.size() + "?", U.text(d, "Файлы удалятся насовсем, корзины здесь нет.", 13, U.FG2), "Удалить", (Runnable) () -> work("Удаление", p -> { for (File f : s) { p.accept(f.getName()); FileOps.delete(f); } }), "Отмена", (Runnable) () -> { }); }
    private void share(List<File> s) { ArrayList<Uri> u = new ArrayList<>(); for (File f : s) u.add(Files.uri(f)); Intent i = new Intent(Intent.ACTION_SEND_MULTIPLE).setType(s.size() == 1 ? U.mime(s.get(0)) : "*/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if (s.size() == 1) i = new Intent(Intent.ACTION_SEND).setType(U.mime(s.get(0))).putExtra(Intent.EXTRA_STREAM, u.get(0)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        android.content.ClipData c = android.content.ClipData.newRawUri("", u.get(0)); for (int k = 1; k < u.size(); k++) c.addItem(new android.content.ClipData.Item(u.get(k))); i.setClipData(c); d.go(Intent.createChooser(i, "Поделиться")); }
    private void props(List<File> s) {
        TextView t = U.text(d, "Считаю размер…", 13, U.FG); t.setLineSpacing(U.d(4), 1); File f = s.get(0); d.dialog(s.size() == 1 ? f.getName() : "Выбрано: " + s.size(), t, "Закрыть", (Runnable) () -> { });
        U.bg(() -> { long n = 0; for (File x : s) n += FileOps.size(x); String r = "Размер: " + U.size(n) + (s.size() == 1 ? "\nИзменён: " + new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.ROOT).format(new Date(f.lastModified())) + "\nТип: " + (f.isDirectory() ? "папка" : U.mime(f)) + "\nГде: " + f.getParent() : ""); U.ui(() -> t.setText(r)); });
    }
    @Override boolean key(int c, KeyEvent e) {
        if (d.getCurrentFocus() instanceof EditText) return false; boolean k = e.isCtrlPressed(); List<File> s = new ArrayList<>(sel);
        if (k && c == KeyEvent.KEYCODE_A) { multi = true; sel.addAll(files); refresh(); return true; } if (k && c == KeyEvent.KEYCODE_V) { paste(); return true; }
        if (k && c == KeyEvent.KEYCODE_F) { find.requestFocus(); return true; } if (c == KeyEvent.KEYCODE_F5) { show(dir); return true; } if (c == KeyEvent.KEYCODE_DEL) { back(); return true; }
        if (s.isEmpty()) return false;
        if (k && (c == KeyEvent.KEYCODE_C || c == KeyEvent.KEYCODE_X)) { clip = s; cut = c == KeyEvent.KEYCODE_X; refresh(); return true; }
        if (c == KeyEvent.KEYCODE_FORWARD_DEL) { remove(s); return true; } if (c == KeyEvent.KEYCODE_F2) { rename(s.get(0)); return true; } if (c == KeyEvent.KEYCODE_ENTER && s.size() == 1) { if (s.get(0).isDirectory()) go(s.get(0)); else d.openFile(s.get(0)); return true; }
        return false;
    }
    static String icon(File f) { String e = U.ext(f.getName()); return f.isDirectory() ? "folder" : U.in(e, U.IMG) ? "image" : U.in(e, U.VID) ? "play" : U.in(e, U.AUD) ? "music" : U.in(e, U.TXT) ? "text" : U.in(e, "zip rar 7z tar gz") ? "zip" : e.equals("apk") ? "apk" : "file"; }
    static int color(String i) { switch (i) { case "folder": return 0xFFE0A02A; case "image": return 0xFF2BA982; case "play": return 0xFFE05252; case "music": return 0xFFD0559F; case "text": return 0xFF3FA3D6; case "zip": return 0xFF9A7BE0; case "apk": return 0xFF55B96A; default: return U.FG2; } }
    private final class Ad extends BaseAdapter {
        public int getCount() { return files.size(); } public Object getItem(int i) { return files.get(i); } public long getItemId(int i) { return i; }
        public View getView(int i, View old, ViewGroup g) {
            File f = files.get(i); boolean isDir = f.isDirectory(); LinearLayout v; ImageView p = new ImageView(d); TextView n = U.text(d, f.getName(), 13, U.FG); String ic = icon(f); p.setImageDrawable(new Ico(ic, color(ic)));
            if (tiles) { v = U.col(d); v.setGravity(Gravity.CENTER_HORIZONTAL); v.setPadding(U.d(4), U.d(8), U.d(4), U.d(6)); v.addView(p, U.lp(48, 48)); n.setMaxLines(2); n.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE); n.setGravity(Gravity.CENTER); n.setTextSize(TypedValue.COMPLEX_UNIT_PX, U.d(12)); v.addView(n, U.lp(U.M, 32, 0, 5, 0, 0)); }
            else { v = U.row(d); v.setPadding(U.d(8), U.d(5), U.d(8), U.d(5)); v.addView(p, U.lp(24, 24)); U.one(n).setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE); LinearLayout.LayoutParams q = U.grow(U.W); q.leftMargin = U.d(10); v.addView(n, q);
                TextView dt = U.text(d, searching ? f.getParentFile().getName() : new SimpleDateFormat("dd.MM.yy HH:mm", Locale.ROOT).format(new Date(f.lastModified())), 12, U.FG2); U.one(dt); v.addView(dt, U.lp(98, U.W, 8, 0, 0, 0)); TextView s = U.text(d, isDir ? "" : U.size(f.length()), 12, U.FG2); s.setGravity(Gravity.END); v.addView(s, U.lp(58, U.W)); }
            boolean on = sel.contains(f); v.setBackground(U.press(on ? (U.accent & 0xFFFFFF) | 0x55000000 : 0, 6)); if (cut && clip.contains(f)) v.setAlpha(.5f); v.setFocusable(true); v.setContentDescription(f.getName() + (on ? ", выбрано" : ""));
            tapFile(v, f); U.context(v, (x, y) -> { if (!sel.contains(f)) { if (!multi) sel.clear(); sel.add(f); refresh(); } actions(x, y); });
            if (ic.equals("image") || U.in(U.ext(f.getName()), U.VID)) thumb(f, p); return v;
        }
    }
    private File lastTap; private long lastAt;
    private void tapFile(View v, File f) { // список перерисовывается при выделении, поэтому двойное нажатие считаем по файлу
        v.setOnClickListener(x -> { long n = SystemClock.uptimeMillis(); if (!multi && (d.sp.getBoolean("oneclick", false) || f.equals(lastTap) && n - lastAt < 500)) { lastTap = null; openIt(f); } else { lastTap = f; lastAt = n; pick(f); } });
    }
    private void thumb(File f, ImageView p) {
        String key = f.getPath() + f.lastModified(); Bitmap b = thumbs.get(key); if (b != null) { p.setImageBitmap(b); return; } p.setTag(key); int j = job;
        U.bg(() -> { if (j != job) return; try { Size s = new Size(160, 160); Bitmap m = U.in(U.ext(f.getName()), U.IMG) ? android.media.ThumbnailUtils.createImageThumbnail(f, s, null) : android.media.ThumbnailUtils.createVideoThumbnail(f, s, null); thumbs.put(key, m); U.ui(() -> { if (key.equals(p.getTag())) p.setImageBitmap(m); }); } catch (IOException | RuntimeException ignored) { } });
    }
}
