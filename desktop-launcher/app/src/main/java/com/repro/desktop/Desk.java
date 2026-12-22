package com.repro.desktop;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.hardware.display.DisplayManager;
import android.net.*;
import android.os.*;
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.*;

/** Рабочий стол: обои, значки, окна, панель задач, меню «Пуск», быстрые настройки. */
public final class Desk extends Activity {
    static Desk me;
    final List<Win> wins = new ArrayList<>();
    /** Чужие приложения, которые запускали с рабочего стола. */
    private final LinkedHashSet<String> outside = new LinkedHashSet<>();
    final List<Item> items = new ArrayList<>();
    private final List<String> pins = new ArrayList<>(), icons = new ArrayList<>();
    SharedPreferences sp;
    private FrameLayout root, iconLayer, winLayer, over; private ImageView wall;
    private LinearLayout bar, tasks; private TextView clock, date; private ImageView net; private TextView batt;
    private int barH, kb, lastW, lastH, cascade; private String openPanel = "";
    private View floatBtn; private Cursor cursor; private boolean ready;
    private BroadcastReceiver pkgs, status;
    private DisplayManager.DisplayListener screens;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); me = this; sp = U.prefs(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getAttributes().layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        getWindow().setDecorFitsSystemWindows(false);
        root = new FrameLayout(this) {
            @Override protected void onSizeChanged(int w, int h, int ow, int oh) { super.onSizeChanged(w, h, ow, oh); post(() -> rebuildIfResized()); }
        };
        root.setFocusableInTouchMode(true);
        root.setOnApplyWindowInsetsListener((v, in) -> {
            int ime = in.isVisible(WindowInsets.Type.ime()) ? in.getInsets(WindowInsets.Type.ime()).bottom : 0;
            if (ime != kb) { kb = ime; layoutAreas(); }
            return in;
        });
        setContentView(root);
        for (String s : sp.getString("pins", "app:explorer\napp:browser\napp:media\napp:notepad\napp:settings").split("\n")) if (!s.isEmpty()) pins.add(s);
        for (String s : sp.getString("icons", "app:explorer\napp:browser\napp:notepad\napp:photos\napp:media\napp:calc\napp:monitor\napp:settings").split("\n")) if (!s.isEmpty()) icons.add(s);
        for (String[] a : App.ALL) items.add(new Item("app:" + a[0], a[1], App.icon(a[0])));
        pkgs = new BroadcastReceiver() { public void onReceive(Context c, Intent i) { loadApps(); } };
        IntentFilter f = new IntentFilter(Intent.ACTION_PACKAGE_ADDED); f.addAction(Intent.ACTION_PACKAGE_REMOVED); f.addAction(Intent.ACTION_PACKAGE_CHANGED); f.addDataScheme("package");
        registerReceiver(pkgs, f);
        status = new BroadcastReceiver() { public void onReceive(Context c, Intent i) { tick(); } };
        IntentFilter g = new IntentFilter(Intent.ACTION_TIME_TICK); g.addAction(Intent.ACTION_BATTERY_CHANGED); g.addAction(Intent.ACTION_TIME_CHANGED); g.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        registerReceiver(status, g);
        DisplayManager dm = getSystemService(DisplayManager.class);
        screens = new DisplayManager.DisplayListener() {
            public void onDisplayAdded(int id) { offerScreen(); }
            public void onDisplayRemoved(int id) { }
            public void onDisplayChanged(int id) { }
        };
        dm.registerDisplayListener(screens, U.ui);
        loadApps();
    }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); closePanel(); }
    @Override protected void onStart() { super.onStart(); removeFloat(); immersive(); if (ready) refreshBar(); }
    @Override public void onWindowFocusChanged(boolean f) { super.onWindowFocusChanged(f); if (f) immersive(); }
    @Override protected void onStop() { super.onStop(); if (!isFinishing() && !outside.isEmpty()) addFloat(); }
    @Override protected void onDestroy() {
        for (Win w : new ArrayList<>(wins)) w.app.closed();
        removeFloat(); unregisterReceiver(pkgs); unregisterReceiver(status);
        getSystemService(DisplayManager.class).unregisterDisplayListener(screens);
        if (me == this) me = null;
        super.onDestroy();
    }
    private void immersive() {
        WindowInsetsController c = getWindow().getInsetsController(); if (c == null) return;
        c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE); c.hide(WindowInsets.Type.systemBars());
    }
    int screenId() { return getDisplay() == null ? 0 : getDisplay().getDisplayId(); }

    // ---------- Построение ----------
    private void rebuildIfResized() {
        int w = root.getWidth(), h = root.getHeight();
        if (w == 0 || h == 0 || (w == lastW && h == lastH)) return;
        lastW = w; lastH = h; build();
    }
    /** Полная перестройка: размер, тема или масштаб изменились. Открытые окна остаются. */
    void build() {
        if (lastW == 0) return;
        U.k = Math.max(1f, Math.min(lastW / 760f, lastH / 560f)) * sp.getInt("scale", 100) / 100f;
        U.theme(sp.getBoolean("dark", true), sp.getInt("accent", 0xFF3D7EFF));
        if (winLayer != null) winLayer.removeAllViews();
        root.removeAllViews(); openPanel = ""; barH = U.d(44);
        wall = new ImageView(this); wall.setScaleType(ImageView.ScaleType.CENTER_CROP); root.addView(wall, new FrameLayout.LayoutParams(U.M, U.M)); wallpaper();
        iconLayer = new FrameLayout(this); root.addView(iconLayer); 
        iconLayer.setOnClickListener(v -> { root.requestFocus(); hideKeyboard(); });
        U.context(iconLayer, (x, y) -> menu(x, y, "Новое окно проводника", (Runnable) () -> open("explorer", null), "Обновить", (Runnable) this::loadApps,
            "Сменить обои", (Runnable) () -> open("settings", null), "Показать все программы", (Runnable) this::start, "Диспетчер", (Runnable) () -> open("monitor", null), "Настройки", (Runnable) () -> open("settings", null)));
        winLayer = new FrameLayout(this); winLayer.setClipChildren(true); root.addView(winLayer);
        buildBar();
        over = new FrameLayout(this); root.addView(over, new FrameLayout.LayoutParams(U.M, U.M));
        cursor = new Cursor(this); cursor.setVisibility(View.GONE); root.addView(cursor, new FrameLayout.LayoutParams(U.M, U.M));
        for (Win w : wins) winLayer.addView(w);
        ready = true; layoutAreas(); drawIcons(); focusTop(); tick();
    }
    private void layoutAreas() {
        if (winLayer == null) return;
        FrameLayout.LayoutParams a = new FrameLayout.LayoutParams(U.M, U.M); a.bottomMargin = Math.max(barH, kb); winLayer.setLayoutParams(a);
        FrameLayout.LayoutParams i = new FrameLayout.LayoutParams(U.M, U.M); i.bottomMargin = barH; iconLayer.setLayoutParams(i);
        int free = lastH - Math.max(barH, kb);
        for (Win w : wins) { // окно не должно остаться под клавиатурой или за краем
            FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) w.getLayoutParams(); if (w.maximized || p == null) continue;
            int t = Win.clamp(p.topMargin, 0, Math.max(0, free - (kb > 0 ? Math.min(p.height, free) : U.d(36))));
            int l = Win.clamp(p.leftMargin, U.d(80) - p.width, lastW - U.d(80));
            if (t != p.topMargin || l != p.leftMargin) w.place(l, t, p.width, p.height);
        }
    }
    void wallpaper() {
        String path = sp.getString("wall", "0");
        if (path.startsWith("/")) {
            int max = Math.max(lastW, 1280);
            U.bg(() -> { Bitmap m = Photos.load(new File(path), max); U.ui(() -> { if (wall != null) { if (m != null) wall.setImageBitmap(m); else wall.setImageDrawable(paper(0)); } }); });
        } else wall.setImageDrawable(paper(Integer.parseInt(path)));
    }
    static final int[][] PAPERS = {{0xFF14307A, 0xFF2D7FC4, 0xFF7CC4E8}, {0xFF1A1033, 0xFF6B2F86, 0xFFE2786B}, {0xFF0B2A2A, 0xFF1F6E5B, 0xFFA6CF7A}, {0xFF10141F, 0xFF27324A, 0xFF4C5C80}, {0xFF4A1F1A, 0xFFB5532E, 0xFFF0B060}};
    static Drawable paper(int n) {
        int[] c = PAPERS[Math.max(0, Math.min(n, PAPERS.length - 1))];
        return new Drawable() {
            final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override public void draw(Canvas k) {
                float w = getBounds().width(), h = getBounds().height();
                p.setShader(new LinearGradient(0, 0, w, h, c[0], c[1], Shader.TileMode.CLAMP)); k.drawRect(0, 0, w, h, p);
                for (int i = 0; i < 4; i++) { // мягкие волны
                    Path a = new Path(); float y = h * (.45f + i * .14f); a.moveTo(0, y + h * .12f);
                    a.cubicTo(w * .3f, y - h * .28f, w * .55f, y + h * .34f, w, y - h * .16f); a.lineTo(w, h); a.lineTo(0, h); a.close();
                    p.setShader(new LinearGradient(0, 0, w, 0, (c[1] & 0xFFFFFF) | 0x50000000, (c[2] & 0xFFFFFF) | 0x70000000, Shader.TileMode.CLAMP)); k.drawPath(a, p);
                }
            }
            @Override public void setAlpha(int a) { } @Override public void setColorFilter(ColorFilter f) { } @Override public int getOpacity() { return PixelFormat.OPAQUE; }
            @Override public int getIntrinsicWidth() { return 1600; } @Override public int getIntrinsicHeight() { return 900; }
        };
    }

    // ---------- Приложения ----------
    private void loadApps() {
        U.bg(() -> {
            PackageManager pm = getPackageManager(); List<Item> l = new ArrayList<>();
            for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
                if (r.activityInfo.packageName.equals(getPackageName())) continue;
                try { l.add(new Item(new ComponentName(r.activityInfo.packageName, r.activityInfo.name).flattenToString(), String.valueOf(r.loadLabel(pm)), r.loadIcon(pm))); } catch (RuntimeException ignored) { }
            }
            for (String[] a : App.ALL) l.add(new Item("app:" + a[0], a[1], App.icon(a[0])));
            java.text.Collator c = java.text.Collator.getInstance(new Locale("ru")); l.sort((x, y) -> c.compare(x.label, y.label));
            U.ui(() -> { if (isDestroyed()) return; items.clear(); items.addAll(l); if (ready) { drawIcons(); refreshBar(); } });
        });
    }
    Item item(String id) { for (Item i : items) if (i.id.equals(id)) return i; return null; }
    void run(Item i) {
        closePanel();
        if (!i.own()) { launch(i); return; }
        for (int n = wins.size() - 1; n >= 0; n--) if (wins.get(n).app.id.equals(i.app()) && !U.in(i.app(), "explorer notepad browser")) { wins.get(n).show(); return; }
        open(i.app(), null);
    }
    Win open(String id, String arg) {
        closePanel();
        if (id.equals("touchpad")) { touchpad(); return null; }
        if (!ready) return null;
        App a = App.make(id, arg); a.id = id; Win w = new Win(this, a, App.info(id)[1]);
        int aw = lastW, ah = lastH - barH, ww = Math.min(U.d(a.size()[0]), aw - U.d(20)), hh = Math.min(U.d(a.size()[1]), ah - U.d(10));
        int s = (cascade++ % 6) * U.d(22);
        w.place(Win.clamp((aw - ww) / 2 - U.d(40) + s, 0, aw - ww), Win.clamp((ah - hh) / 2 - U.d(30) + s, 0, ah - hh), ww, hh);
        wins.add(w); winLayer.addView(w); w.setAlpha(0); w.animate().alpha(1).setDuration(120); a.opened(); focus(w); return w;
    }
    boolean freeform() {
        if (sp.contains("freeform")) return sp.getBoolean("freeform", false);
        return getPackageManager().hasSystemFeature(PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT) || Settings.Global.getInt(getContentResolver(), "enable_freeform_support", 0) == 1;
    }
    /** Запуск на том же экране, где открыт рабочий стол, и по возможности в окне. */
    Bundle options() {
        ActivityOptions o = ActivityOptions.makeBasic(); o.setLaunchDisplayId(screenId());
        if (!freeform()) return o.toBundle();
        int s = (cascade++ % 5) * U.d(24), x = lastW / 6 + s, y = lastH / 12 + s;
        o.setLaunchBounds(new Rect(x, y, Math.min(lastW, x + lastW * 3 / 5), Math.min(lastH - barH, y + lastH * 7 / 10)));
        Bundle b = o.toBundle(); b.putInt("android.activity.windowingMode", 5); return b;
    }
    void launch(Item i) {
        Intent n = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(i.comp()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        if (go(n)) { outside.remove(i.id); outside.add(i.id); refreshBar(); }
    }
    boolean go(Intent n) {
        n.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { startActivity(n, options()); return true; }
        catch (RuntimeException e) {
            try { startActivity(n); return true; } catch (RuntimeException e2) { note("Не удалось открыть: подходящей программы нет или система запретила запуск"); return false; }
        }
    }
    /** Открывает файл своей программой, а незнакомый тип передаёт приложениям телефона. */
    void openFile(File f) {
        String e = U.ext(f.getName());
        if (f.isDirectory()) open("explorer", f.getPath());
        else if (U.in(e, U.IMG)) open("photos", f.getPath());
        else if (U.in(e, U.VID + " " + U.AUD)) open("media", f.getPath());
        else if (U.in(e, "html htm")) open("browser", f.getPath());
        else if (U.in(e, U.TXT)) open("notepad", f.getPath());
        else openWith(f);
    }
    void openWith(File f) {
        Intent n = new Intent(Intent.ACTION_VIEW).setDataAndType(Files.uri(f), U.mime(f)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        go(Intent.createChooser(n, f.getName()).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
    }

    // ---------- Значки ----------
    private void drawIcons() {
        if (iconLayer == null) return;
        iconLayer.removeAllViews(); int cw = U.d(86), ch = U.d(82), rows = Math.max(1, (lastH - barH - U.d(12)) / ch), n = 0;
        View[] sel = {null};
        for (String id : icons) {
            Item i = item(id); if (i == null) continue;
            LinearLayout v = U.col(this); v.setGravity(Gravity.CENTER_HORIZONTAL); v.setPadding(U.d(4), U.d(8), U.d(4), U.d(4)); v.setBackground(U.press(0, 8)); v.setFocusable(true);
            ImageView p = new ImageView(this); p.setImageDrawable(i.pic()); v.addView(p, U.lp(40, 40));
            TextView t = U.text(this, i.label, 12, 0xFFFFFFFF); t.setGravity(Gravity.CENTER); t.setMaxLines(2); t.setEllipsize(TextUtils.TruncateAt.END); t.setShadowLayer(U.d(2), 0, U.d(1), 0xCC000000); v.addView(t, U.lp(U.M, U.W, 0, 5, 0, 0));
            U.tap(v, () -> { if (sel[0] != null) sel[0].setBackground(U.press(0, 8)); sel[0] = v; v.setBackground(U.press(0x40FFFFFF, 8)); }, () -> run(i));
            U.context(v, (x, y) -> itemMenu(i, x, y));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(cw, ch); lp.leftMargin = U.d(6) + n / rows * cw; lp.topMargin = U.d(6) + n % rows * ch;
            iconLayer.addView(v, lp); n++;
        }
    }
    private void toggle(List<String> l, String key, String id) {
        if (!l.remove(id)) l.add(id);
        sp.edit().putString(key, String.join("\n", l)).apply(); drawIcons(); refreshBar();
    }
    void itemMenu(Item i, int x, int y) {
        List<Object> m = new ArrayList<>(List.of("Открыть", (Runnable) () -> { closePanel(); if (i.own()) open(i.app(), null); else launch(i); },
            pins.contains(i.id) ? "Открепить от панели задач" : "Закрепить на панели задач", (Runnable) () -> toggle(pins, "pins", i.id),
            icons.contains(i.id) ? "Убрать с рабочего стола" : "Добавить на рабочий стол", (Runnable) () -> toggle(icons, "icons", i.id)));
        if (icons.indexOf(i.id) > 0) { m.add("Передвинуть в начало"); m.add((Runnable) () -> { icons.remove(i.id); icons.add(0, i.id); sp.edit().putString("icons", String.join("\n", icons)).apply(); drawIcons(); }); }
        if (!i.own()) {
            m.add("О приложении"); m.add((Runnable) () -> go(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + i.pkg()))));
            m.add("Удалить"); m.add((Runnable) () -> go(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + i.pkg()))));
        }
        int n = 0; for (Win w : wins) if (i.own() && w.app.id.equals(i.app())) n++;
        if (n > 0) { m.add("Закрыть все окна (" + n + ")"); m.add((Runnable) () -> { for (Win w : new ArrayList<>(wins)) if (w.app.id.equals(i.app())) w.close(); }); }
        if (outside.contains(i.id)) { m.add("Убрать из запущенных"); m.add((Runnable) () -> { outside.remove(i.id); refreshBar(); }); }
        menu(x, y, m.toArray());
    }

    // ---------- Панель задач ----------
    private void buildBar() {
        bar = U.row(this); bar.setBackgroundColor(U.BAR); bar.setPadding(U.d(6), 0, 0, 0); bar.setClickable(true);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(U.M, barH, Gravity.BOTTOM); root.addView(bar, p);
        ImageView s = U.iconBtn(this, "start", "Пуск", this::start); s.setImageDrawable(new Ico("start", U.accent)); s.setPadding(U.d(8), U.d(8), U.d(8), U.d(8)); bar.addView(s, U.lp(38, 38));
        U.context(s, (x, y) -> menu(x, y, "Проводник", (Runnable) () -> open("explorer", null), "Диспетчер", (Runnable) () -> open("monitor", null), "Терминал", (Runnable) () -> open("terminal", null), "Настройки", (Runnable) () -> open("settings", null),
            "Настройки телефона", (Runnable) () -> go(new Intent(Settings.ACTION_SETTINGS)), "Свернуть все окна", (Runnable) this::showDesktop, "Выйти из рабочего стола", (Runnable) this::exit));
        bar.addView(U.iconBtn(this, "search", "Поиск", this::start), U.lp(38, 38));
        HorizontalScrollView hs = new HorizontalScrollView(this); hs.setHorizontalScrollBarEnabled(false); tasks = U.row(this); hs.addView(tasks); bar.addView(hs, U.grow(U.M)); hs.setFillViewport(true);
        bar.addView(U.iconBtn(this, "bell", "Уведомления", this::notifications), U.lp(34, 38));
        LinearLayout tray = U.row(this); tray.setBackground(U.press(0, 6)); tray.setPadding(U.d(8), 0, U.d(8), 0); tray.setFocusable(true); tray.setContentDescription("Быстрые настройки");
        net = new ImageView(this); tray.addView(net, U.lp(17, 17)); ImageView vol = new ImageView(this); vol.setImageDrawable(new Ico("sound", U.FG)); tray.addView(vol, U.lp(17, 17, 8, 0, 8, 0));
        batt = U.text(this, "", 12, U.FG); tray.addView(batt); tray.setOnClickListener(v -> quick()); bar.addView(tray, U.lp(U.W, 38));
        LinearLayout c = U.col(this); c.setGravity(Gravity.END | Gravity.CENTER_VERTICAL); c.setBackground(U.press(0, 6)); c.setPadding(U.d(8), 0, U.d(8), 0); c.setFocusable(true); c.setContentDescription("Календарь");
        clock = U.text(this, "", 12.5f, U.FG); date = U.text(this, "", 11, U.FG2); c.addView(clock); c.addView(date); c.setOnClickListener(v -> calendar(0)); bar.addView(c, U.lp(U.W, 38));
        View show = new View(this); show.setBackground(U.press(U.dark ? 0x18FFFFFF : 0x18000000, 0)); show.setContentDescription("Показать рабочий стол"); show.setTooltipText("Показать рабочий стол"); show.setOnClickListener(v -> showDesktop()); bar.addView(show, U.lp(12, U.M));
        refreshBar();
    }
    void refreshBar() {
        if (tasks == null) return;
        tasks.removeAllViews(); LinkedHashSet<String> all = new LinkedHashSet<>(pins);
        for (Win w : wins) all.add("app:" + w.app.id);
        all.addAll(outside); Win top = top();
        for (String id : all) {
            Item i = item(id); if (i == null) continue;
            List<Win> mine = new ArrayList<>(); for (Win w : wins) if (id.equals("app:" + w.app.id)) mine.add(w);
            boolean run = !mine.isEmpty() || outside.contains(id), act = top != null && id.equals("app:" + top.app.id);
            FrameLayout f = new FrameLayout(this); f.setBackground(U.press(act ? U.HOVER : 0, 6)); f.setFocusable(true); f.setContentDescription(i.label); f.setTooltipText(mine.size() == 1 ? mine.get(0).title() : i.label);
            ImageView p = new ImageView(this); p.setImageDrawable(i.pic()); f.addView(p, new FrameLayout.LayoutParams(U.d(26), U.d(26), Gravity.CENTER));
            if (run) { View u = new View(this); u.setBackground(U.round(act ? U.accent : U.FG2, 2)); FrameLayout.LayoutParams q = new FrameLayout.LayoutParams(U.d(act ? 18 : 8), U.d(3), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL); f.addView(u, q); }
            f.setOnClickListener(v -> {
                closePanel();
                if (mine.isEmpty()) run(i);
                else if (mine.size() == 1) { Win w = mine.get(0); if (w == top() && w.getVisibility() == View.VISIBLE) w.minimize(); else w.show(); }
                else { List<Object> m = new ArrayList<>(); for (Win w : mine) { m.add(w.title()); m.add((Runnable) w::show); } int[] at = new int[2]; f.getLocationOnScreen(at); menu(at[0], at[1], m.toArray()); }
            });
            U.context(f, (x, y) -> itemMenu(i, x, y)); tasks.addView(f, U.lp(40, 38, 1, 0, 1, 0));
        }
    }
    private void tick() {
        if (clock == null) return;
        Date n = new Date(); clock.setText(new SimpleDateFormat("HH:mm", Locale.ROOT).format(n)); date.setText(new SimpleDateFormat("dd.MM.yyyy", Locale.ROOT).format(n));
        int lv = getSystemService(BatteryManager.class).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        batt.setText(lv < 0 || lv > 100 ? "" : lv + "%" + (getSystemService(BatteryManager.class).isCharging() ? " +" : ""));
        ConnectivityManager cm = getSystemService(ConnectivityManager.class); net.setImageDrawable(new Ico(cm.getActiveNetwork() != null ? "wifi" : "nowifi", U.FG));
    }
    private void exit() { for (Win w : new ArrayList<>(wins)) if (!w.app.canClose()) return; outside.clear(); finishAndRemoveTask(); }

    // ---------- Окна ----------
    Win top() { for (int i = winLayer == null ? -1 : winLayer.getChildCount() - 1; i >= 0; i--) { View v = winLayer.getChildAt(i); if (v.getVisibility() == View.VISIBLE) return (Win) v; } return null; }
    void focus(Win w) {
        if (w.getParent() == winLayer && winLayer.indexOfChild(w) != winLayer.getChildCount() - 1) { wins.remove(w); wins.add(w); w.bringToFront(); }
        mark();
    }
    void focusTop() { mark(); if (top() == null && root != null) root.requestFocus(); }
    private void mark() { Win t = top(); for (Win w : wins) w.active(w == t); refreshBar(); }
    private void showDesktop() {
        closePanel(); boolean any = top() != null;
        for (Win w : wins) w.setVisibility(any ? View.GONE : View.VISIBLE);
        focusTop();
    }
    private void cycle() { if (!wins.isEmpty()) wins.get(0).show(); }
    void hideKeyboard() { getSystemService(InputMethodManager.class).hideSoftInputFromWindow(root.getWindowToken(), 0); }

    // ---------- Панели, меню, вопросы ----------
    void closePanel() { openPanel = ""; if (over != null) { if (over.getChildCount() > 0) hideKeyboard(); over.removeAllViews(); } }
    private boolean toggled(String n) { boolean same = openPanel.equals(n); closePanel(); if (!same) openPanel = n; return same; }
    private void panel(View v, FrameLayout.LayoutParams p) {
        View dim = new View(this); dim.setOnClickListener(x -> closePanel()); dim.setOnContextClickListener(x -> { closePanel(); return true; }); over.addView(dim, new FrameLayout.LayoutParams(U.M, U.M));
        v.setBackground(U.round(U.BG, 10, U.LINE)); v.setElevation(U.d(12)); v.setClickable(true); v.setClipToOutline(true); over.addView(v, p);
    }
    /** Подпись, действие, подпись, действие... */
    void menu(int x, int y, Object... m) {
        closePanel(); LinearLayout l = U.col(this); l.setPadding(U.d(5), U.d(5), U.d(5), U.d(5));
        for (int i = 0; i < m.length; i += 2) {
            Runnable r = (Runnable) m[i + 1]; TextView t = U.one(U.text(this, (String) m[i], 13, U.FG)); t.setPadding(U.d(12), U.d(8), U.d(16), U.d(8)); t.setBackground(U.press(0, 5)); t.setFocusable(true);
            t.setOnClickListener(v -> { closePanel(); r.run(); }); l.addView(t, U.lp(U.M, U.W));
        }
        ScrollView s = new ScrollView(this); s.addView(l);
        l.measure(View.MeasureSpec.makeMeasureSpec(U.d(320), View.MeasureSpec.AT_MOST), 0);
        int w = Math.max(U.d(150), l.getMeasuredWidth()), h = Math.min(l.getMeasuredHeight() + U.d(2), lastH - U.d(8));
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(w, h); p.leftMargin = Win.clamp(x, U.d(4), lastW - w - U.d(4)); p.topMargin = Win.clamp(y + h > lastH - U.d(4) ? y - h : y, U.d(4), lastH - h - U.d(4)); panel(s, p);
    }
    /** Окно с вопросом. extra может быть null. Действие вернёт false, если закрывать ещё рано. */
    void dialog(String title, View extra, Object... buttons) {
        closePanel(); LinearLayout l = U.col(this); l.setPadding(U.d(18), U.d(16), U.d(18), U.d(14));
        TextView t = U.bold(this, title, 15, U.FG); l.addView(t);
        if (extra != null) { ScrollView s = new ScrollView(this); s.addView(extra); LinearLayout.LayoutParams p = U.lp(U.M, U.W, 0, 12, 0, 0); p.weight = 1; l.addView(s, p); }
        LinearLayout b = U.row(this); b.setGravity(Gravity.END);
        for (int i = 0; i < buttons.length; i += 2) { Runnable r = (Runnable) buttons[i + 1]; b.addView(U.button(this, (String) buttons[i], i == 0, () -> { closePanel(); r.run(); }), U.lp(U.W, U.W, 8, 0, 0, 0)); }
        l.addView(b, U.lp(U.M, U.W, 0, 14, 0, 0));
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(Math.min(U.d(380), lastW - U.d(20)), U.W, kb > 0 ? Gravity.TOP | Gravity.CENTER_HORIZONTAL : Gravity.CENTER); p.topMargin = kb > 0 ? U.d(6) : 0;
        panel(l, p); over.getChildAt(0).setBackgroundColor(0x66000000);
    }
    void ask(String title, String value, java.util.function.Consumer<String> f) {
        EditText e = U.edit(this, ""); e.setText(value); Runnable ok = () -> { String s = e.getText().toString().trim(); if (!s.isEmpty()) f.accept(s); };
        dialog(title, e, "Готово", ok, "Отмена", (Runnable) () -> { });
        U.onEnter(e, () -> { closePanel(); ok.run(); }); e.requestFocus(); int dot = value.lastIndexOf('.'); e.setSelection(0, dot > 0 ? dot : value.length()); keyboard(e);
    }
    void keyboard(View v) { v.post(() -> { v.requestFocus(); getSystemService(InputMethodManager.class).showSoftInput(v, 0); }); }
    private TextView noteView;
    void note(String s) {
        if (root == null || !ready) return; if (noteView != null) root.removeView(noteView);
        TextView t = noteView = U.text(this, s, 13, U.FG); t.setPadding(U.d(16), U.d(11), U.d(16), U.d(11)); t.setBackground(U.round(U.BG, 8, U.LINE)); t.setElevation(U.d(14)); t.setMaxWidth(U.d(340));
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(U.W, U.W, Gravity.END | Gravity.BOTTOM); p.setMargins(0, 0, U.d(12), barH + U.d(12)); root.addView(t, p);
        U.ui.postDelayed(() -> root.removeView(t), 4500);
    }

    // ---------- Пуск ----------
    void start() {
        if (!ready || toggled("start")) return;
        LinearLayout l = U.col(this); l.setPadding(U.d(14), U.d(14), U.d(14), U.d(8));
        EditText q = U.edit(this, "Найти программу или в интернете"); l.addView(q, U.lp(U.M, U.W));
        LinearLayout grid = U.col(this); ScrollView s = new ScrollView(this); s.addView(grid); l.addView(s, U.fill()); ((LinearLayout.LayoutParams) s.getLayoutParams()).topMargin = U.d(10);
        Item[] first = {null};
        Runnable fill = () -> {
            grid.removeAllViews(); String f = q.getText().toString().trim().toLowerCase(Locale.ROOT); first[0] = null;
            List<Item> pinned = new ArrayList<>(), rest = new ArrayList<>();
            for (Item i : items) { if (!f.isEmpty() && !i.label.toLowerCase(Locale.ROOT).contains(f)) continue; if (f.isEmpty() && i.own()) pinned.add(i); else rest.add(i); }
            if (!pinned.isEmpty()) tiles(grid, "Программы рабочего стола", pinned);
            if (!rest.isEmpty()) tiles(grid, f.isEmpty() ? "Приложения телефона" : "Найдено", rest);
            if (!rest.isEmpty()) first[0] = rest.get(0);
            if (!f.isEmpty()) grid.addView(U.button(this, "Искать «" + q.getText().toString().trim() + "» в интернете", false, () -> open("browser", q.getText().toString().trim())), U.lp(U.M, U.W, 0, 8, 0, 0));
        };
        fill.run();
        q.addTextChangedListener(new TextWatcher() { public void beforeTextChanged(CharSequence c, int a, int b, int d) { } public void onTextChanged(CharSequence c, int a, int b, int d) { } public void afterTextChanged(Editable e) { fill.run(); } });
        U.onEnter(q, () -> { String t = q.getText().toString().trim(); if (t.isEmpty()) return; if (first[0] != null) run(first[0]); else open("browser", t); });
        LinearLayout b = U.row(this); TextView who = U.one(U.text(this, Build.MANUFACTURER + " " + Build.MODEL, 12, U.FG2)); b.addView(who, U.grow(U.W));
        b.addView(U.iconBtn(this, "folder", "Проводник", () -> open("explorer", null)), U.lp(36, 34)); b.addView(U.iconBtn(this, "gear", "Настройки", () -> open("settings", null)), U.lp(36, 34));
        ImageView pw = U.iconBtn(this, "power", "Выход", () -> { }); pw.setOnClickListener(v -> { int[] at = new int[2]; pw.getLocationOnScreen(at);
            menu(at[0], at[1], "Выйти из рабочего стола", (Runnable) this::exit, "Свернуть все окна", (Runnable) this::showDesktop, "Перезапустить рабочий стол", (Runnable) this::restart, "Настройки телефона", (Runnable) () -> go(new Intent(Settings.ACTION_SETTINGS))); }); b.addView(pw, U.lp(36, 34));
        l.addView(b, U.lp(U.M, U.W, 0, 6, 0, 0));
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(Math.min(U.d(460), lastW - U.d(12)), Math.min(U.d(470), lastH - barH - U.d(12)), Gravity.BOTTOM | Gravity.START); p.leftMargin = U.d(6); p.bottomMargin = barH + U.d(6);
        panel(l, p); if (getResources().getConfiguration().keyboard != android.content.res.Configuration.KEYBOARD_NOKEYS) q.post(q::requestFocus);
    }
    private void restart() { for (Win w : new ArrayList<>(wins)) if (!w.app.canClose()) return; for (Win w : new ArrayList<>(wins)) w.forceClose(); recreate(); }
    private void tiles(LinearLayout out, String head, List<Item> l) {
        out.addView(U.bold(this, head, 12.5f, U.FG2), U.lp(U.M, U.W, 4, 6, 0, 4)); LinearLayout row = null; int cols = 5;
        for (int n = 0; n < l.size(); n++) {
            if (n % cols == 0) { row = U.row(this); row.setGravity(Gravity.TOP); out.addView(row, U.lp(U.M, U.W)); }
            row.addView(tile(l.get(n)), U.grow(U.W));
        }
        if (row != null) for (int n = l.size() % cols; n > 0 && n < cols; n++) row.addView(new View(this), U.grow(1));
    }
    private View tile(Item i) {
        LinearLayout v = U.col(this); v.setGravity(Gravity.CENTER_HORIZONTAL); v.setPadding(U.d(2), U.d(8), U.d(2), U.d(7)); v.setBackground(U.press(0, 8)); v.setFocusable(true);
        ImageView p = new ImageView(this); p.setImageDrawable(i.pic()); v.addView(p, U.lp(36, 36)); TextView t = U.one(U.text(this, i.label, 12, U.FG)); t.setGravity(Gravity.CENTER); v.addView(t, U.lp(U.M, U.W, 0, 6, 0, 0));
        v.setOnClickListener(x -> run(i)); U.context(v, (x, y) -> itemMenu(i, x, y)); return v;
    }

    // ---------- Быстрые настройки, календарь, уведомления ----------
    private FrameLayout.LayoutParams corner(int w) { FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(U.d(w), U.W, Gravity.BOTTOM | Gravity.END); p.setMargins(0, 0, U.d(6), barH + U.d(6)); return p; }
    void quick() {
        if (toggled("quick")) return;
        LinearLayout l = U.col(this); l.setPadding(U.d(14), U.d(14), U.d(14), U.d(12));
        Object[][] t = {{"wifi", "Интернет", new Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)}, {"bt", "Bluetooth", new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)}, {"cast", "Трансляция", new Intent("android.settings.CAST_SETTINGS")},
            {"sound", "Звук", new Intent(Settings.ACTION_SOUND_SETTINGS)}, {"sun", "Экран", new Intent(Settings.ACTION_DISPLAY_SETTINGS)}, {"touch", "Тачпад", null}};
        LinearLayout row = null;
        for (int i = 0; i < t.length; i++) {
            if (i % 3 == 0) { row = U.row(this); l.addView(row, U.lp(U.M, U.W, 0, i == 0 ? 0 : 8, 0, 0)); }
            LinearLayout b = U.col(this); b.setGravity(Gravity.CENTER); b.setPadding(0, U.d(10), 0, U.d(9)); b.setBackground(U.press(U.BG2, 8)); b.setFocusable(true);
            ImageView ic = new ImageView(this); ic.setImageDrawable(new Ico((String) t[i][0], U.FG)); b.addView(ic, U.lp(20, 20)); b.addView(U.text(this, (String) t[i][1], 12, U.FG), U.lp(U.W, U.W, 0, 6, 0, 0));
            Intent n = (Intent) t[i][2]; b.setOnClickListener(v -> { closePanel(); if (n == null) touchpad(); else go(n); }); LinearLayout.LayoutParams p = U.grow(U.W); if (i % 3 > 0) p.leftMargin = U.d(8); row.addView(b, p);
        }
        android.media.AudioManager am = getSystemService(android.media.AudioManager.class); int st = android.media.AudioManager.STREAM_MUSIC;
        slider(l, "sound", "Громкость", U.seek(this, am.getStreamMaxVolume(st), am.getStreamVolume(st), v -> { try { am.setStreamVolume(st, v, 0); } catch (SecurityException e) { note("Сейчас включён режим «Не беспокоить»"); } }));
        float br = getWindow().getAttributes().screenBrightness;
        slider(l, "sun", "Яркость", U.seek(this, 100, br < 0 ? 60 : (int) (br * 100), v -> { WindowManager.LayoutParams a = getWindow().getAttributes(); a.screenBrightness = Math.max(.02f, v / 100f); getWindow().setAttributes(a); }));
        LinearLayout b = U.row(this); b.addView(U.text(this, batt.length() == 0 ? "" : "Заряд " + batt.getText(), 12, U.FG2), U.grow(U.W)); b.addView(U.iconBtn(this, "gear", "Настройки", () -> open("settings", null)), U.lp(34, 32)); l.addView(b, U.lp(U.M, U.W, 0, 6, 0, 0));
        panel(l, corner(320));
    }
    private void slider(LinearLayout l, String ic, String name, SeekBar s) {
        LinearLayout r = U.row(this); ImageView i = new ImageView(this); i.setImageDrawable(new Ico(ic, U.FG)); r.addView(i, U.lp(20, 20)); s.setContentDescription(name); r.addView(s, U.grow(34)); l.addView(r, U.lp(U.M, U.W, 0, 8, 0, 0));
    }
    void calendar(int shift) {
        if (shift == 0 && toggled("calendar")) return; if (shift != 0) { closePanel(); openPanel = "calendar"; }
        Calendar c = Calendar.getInstance(); int today = c.get(Calendar.DAY_OF_MONTH); int[] m = {shift}; Locale ru = new Locale("ru");
        LinearLayout l = U.col(this); l.setPadding(U.d(14), U.d(14), U.d(14), U.d(14));
        l.addView(U.bold(this, new SimpleDateFormat("EEEE, d MMMM", ru).format(c.getTime()), 15, U.FG));
        LinearLayout h = U.row(this); TextView name = U.text(this, "", 13, U.FG2); h.addView(name, U.grow(U.W)); LinearLayout g = U.col(this);
        Runnable draw = () -> {
            g.removeAllViews(); Calendar k = Calendar.getInstance(); k.set(Calendar.DAY_OF_MONTH, 1); k.add(Calendar.MONTH, m[0]); name.setText(new SimpleDateFormat("LLLL yyyy", ru).format(k.getTime()));
            int skip = (k.get(Calendar.DAY_OF_WEEK) + 5) % 7, days = k.getActualMaximum(Calendar.DAY_OF_MONTH); String[] wd = {"Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс"};
            for (int r = 0; r < 7; r++) { LinearLayout row = U.row(this);
                for (int d = 0; d < 7; d++) { int n = (r - 1) * 7 + d - skip + 1; boolean now = r > 0 && m[0] == 0 && n == today;
                    TextView t = U.text(this, r == 0 ? wd[d] : n > 0 && n <= days ? "" + n : "", 12.5f, now ? 0xFFFFFFFF : r == 0 || d > 4 ? U.FG2 : U.FG); t.setGravity(Gravity.CENTER); if (now) t.setBackground(U.round(U.accent, 6)); row.addView(t, U.grow(28)); }
                g.addView(row); }
        };
        h.addView(U.iconBtn(this, "back", "Предыдущий месяц", () -> { m[0]--; draw.run(); }), U.lp(32, 32)); h.addView(U.iconBtn(this, "fwd", "Следующий месяц", () -> { m[0]++; draw.run(); }), U.lp(32, 32));
        l.addView(h, U.lp(U.M, U.W, 0, 6, 0, 0)); l.addView(g); draw.run(); panel(l, corner(290));
    }
    void notifications() {
        if (toggled("bell")) return; LinearLayout l = U.col(this); l.setPadding(U.d(14), U.d(14), U.d(14), U.d(12)); LinearLayout h = U.row(this); h.addView(U.bold(this, "Уведомления", 15, U.FG), U.grow(U.W)); l.addView(h, U.lp(U.M, U.W));
        Notes n = Notes.me; LinearLayout box = U.col(this); int count = 0;
        if (n == null) { box.addView(U.text(this, "Чтобы видеть уведомления здесь, разрешите к ним доступ.", 13, U.FG2)); box.addView(U.button(this, "Разрешить", true, () -> { closePanel(); go(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)); }), U.lp(U.W, U.W, 0, 10, 0, 0)); }
        else try {
            for (android.service.notification.StatusBarNotification s : n.getActiveNotifications()) {
                Bundle x = s.getNotification().extras; CharSequence a = x.getCharSequence(Notification.EXTRA_TITLE), t = x.getCharSequence(Notification.EXTRA_TEXT); if (a == null && t == null || (s.getNotification().flags & Notification.FLAG_GROUP_SUMMARY) != 0) continue; count++;
                LinearLayout v = U.col(this); v.setPadding(U.d(10), U.d(9), U.d(10), U.d(9)); v.setBackground(U.press(U.BG2, 8)); if (a != null) v.addView(U.one(U.bold(this, a, 13, U.FG))); if (t != null) { TextView b = U.text(this, t, 12.5f, U.FG2); b.setMaxLines(3); v.addView(b, U.lp(U.M, U.W, 0, 4, 0, 0)); }
                PendingIntent pi = s.getNotification().contentIntent; v.setOnClickListener(k -> { closePanel(); if (pi != null) try { pi.send(this, 0, null, null, null, null, options()); } catch (Exception e) { note("Не удалось открыть уведомление"); } }); box.addView(v, U.lp(U.M, U.W, 0, 0, 0, 6));
            }
            if (count == 0) box.addView(U.text(this, "Новых уведомлений нет.", 13, U.FG2)); else h.addView(U.button(this, "Очистить", false, () -> { n.cancelAllNotifications(); closePanel(); }));
        } catch (RuntimeException e) { box.addView(U.text(this, "Система пока не отдаёт уведомления. Попробуйте ещё раз.", 13, U.FG2)); }
        ScrollView s = new ScrollView(this); s.addView(box); FrameLayout.LayoutParams p = corner(320); if (count > 4) p.height = Math.min(U.d(420), lastH - barH - U.d(12)); LinearLayout.LayoutParams q = U.lp(U.M, U.W, 0, 10, 0, 0); q.weight = 1; l.addView(s, q); panel(l, p);
    }

    // ---------- Кнопка возврата поверх чужих приложений ----------
    private void addFloat() {
        if (floatBtn != null || !Settings.canDrawOverlays(this) || !sp.getBoolean("float", true)) return;
        ImageView b = new ImageView(this); b.setImageDrawable(new Ico("start", 0xFFFFFFFF, U.accent)); b.setAlpha(.85f); b.setContentDescription("Вернуться на рабочий стол");
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(U.d(38), U.d(38), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.START; p.x = sp.getInt("fx", U.d(6)); p.y = sp.getInt("fy", lastH - U.d(44));
        try {
            WindowManager wm = createDisplayContext(getDisplay()).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null).getSystemService(WindowManager.class);
            float[] a = new float[4]; b.setOnTouchListener((v, e) -> {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { a[0] = e.getRawX(); a[1] = e.getRawY(); a[2] = p.x; a[3] = p.y; }
                else if (e.getActionMasked() == MotionEvent.ACTION_MOVE) { p.x = (int) (a[2] + e.getRawX() - a[0]); p.y = (int) (a[3] + e.getRawY() - a[1]); wm.updateViewLayout(b, p); }
                else if (e.getActionMasked() == MotionEvent.ACTION_UP) { if (Math.hypot(e.getRawX() - a[0], e.getRawY() - a[1]) < U.d(8)) comeBack(); else sp.edit().putInt("fx", p.x).putInt("fy", p.y).apply(); }
                return true;
            });
            b.setTag(wm); wm.addView(b, p); floatBtn = b;
        } catch (RuntimeException e) { floatBtn = null; }
    }
    void comeBack() { ActivityOptions o = ActivityOptions.makeBasic(); o.setLaunchDisplayId(screenId()); getApplicationContext().startActivity(new Intent(this, Desk.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT), o.toBundle()); }
    private void removeFloat() { if (floatBtn != null) { try { ((WindowManager) floatBtn.getTag()).removeView(floatBtn); } catch (RuntimeException ignored) { } floatBtn = null; } }

    // ---------- Второй экран и тачпад ----------
    static Display tv(Context c) { Display[] d = c.getSystemService(DisplayManager.class).getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION); return d.length > 0 ? d[0] : null; }
    private void offerScreen() {
        if (isDestroyed() || !ready || screenId() != 0 || tv(this) == null || isFinishing()) return;
        dialog("Подключён телевизор", U.text(this, "Перенести рабочий стол на телевизор? Телефон станет тачпадом и клавиатурой. Открытые окна закроются.", 13, U.FG2), "Перенести", (Runnable) this::moveToTv, "Оставить повтор экрана", (Runnable) () -> { });
    }
    void moveToTv() {
        for (Win w : new ArrayList<>(wins)) if (!w.app.canClose()) return;
        Intent i = new Intent(this, Main.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK); Context app = getApplicationContext(); finishAndRemoveTask(); U.ui.postDelayed(() -> U.start(app, i), 500);
    }
    void touchpad() {
        if (screenId() != 0) { ActivityOptions o = ActivityOptions.makeBasic(); o.setLaunchDisplayId(0); startActivity(new Intent(this, Pad.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), o.toBundle()); return; }
        if (tv(this) != null) { offerScreen(); return; }
        dialog("Тачпад сейчас недоступен", U.text(this, "Телевизор повторяет экран телефона, поэтому тачпад закрыл бы рабочий стол и на телевизоре. Тачпад включится, если телефон увидит телевизор как второй экран. Пока можно подключить мышку по Bluetooth.", 13, U.FG2), "Подключить мышку", (Runnable) () -> go(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)), "Закрыть", (Runnable) () -> { });
    }
    Cursor cursor() { return cursor; }
    View focused() { return getCurrentFocus(); }
    boolean inFront() { return hasWindowFocus() || getLifecycleResumed(); }
    private boolean resumed; private boolean getLifecycleResumed() { return resumed; }
    @Override protected void onResume() { super.onResume(); resumed = true; if (ready) tick(); }
    @Override protected void onPause() { super.onPause(); resumed = false; }

    // ---------- Клавиатура ----------
    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int c = e.getKeyCode(); boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (c == KeyEvent.KEYCODE_META_LEFT || c == KeyEvent.KEYCODE_META_RIGHT || (c == KeyEvent.KEYCODE_ESCAPE && e.isCtrlPressed())) { if (!down && ready) start(); return true; }
        if (down && ready) {
            Win t = top();
            if (c == KeyEvent.KEYCODE_ESCAPE && over.getChildCount() > 0) { closePanel(); return true; }
            if (c == KeyEvent.KEYCODE_F4 && e.isAltPressed()) { if (t != null) t.close(); return true; }
            if (c == KeyEvent.KEYCODE_TAB && e.isCtrlPressed() && e.getRepeatCount() == 0) { cycle(); return true; }
            if (e.isCtrlPressed() && e.isAltPressed()) {
                if (c == KeyEvent.KEYCODE_D) { showDesktop(); return true; } if (c == KeyEvent.KEYCODE_E) { open("explorer", null); return true; }
                if (c == KeyEvent.KEYCODE_T) { open("terminal", null); return true; }
                if (t != null && c == KeyEvent.KEYCODE_DPAD_LEFT) { t.snap(true); return true; } if (t != null && c == KeyEvent.KEYCODE_DPAD_RIGHT) { t.snap(false); return true; }
                if (t != null && c == KeyEvent.KEYCODE_DPAD_UP) { t.toggleMax(); return true; } if (t != null && c == KeyEvent.KEYCODE_DPAD_DOWN) { t.minimize(); return true; }
            }
            if (t != null && over.getChildCount() == 0 && t.app.key(c, e)) return true;
        }
        return super.dispatchKeyEvent(e);
    }
    @Override public void onBackPressed() {
        if (over != null && over.getChildCount() > 0) { closePanel(); return; }
        Win t = ready ? top() : null; if (t == null) return; if (!t.app.back()) t.minimize();
    }
}
