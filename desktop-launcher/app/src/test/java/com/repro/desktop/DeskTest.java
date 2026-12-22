package com.repro.desktop;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.*;

/** Открывает настоящий рабочий стол и нажимает на него. С -Dshots=папка сохраняет картинки. */
@RunWith(RobolectricTestRunner.class) @Config(sdk = 34, qualifiers = "ru-w960dp-h432dp-land-420dpi", shadows = DeskTest.FilesAllowed.class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @LooperMode(LooperMode.Mode.PAUSED)
public class DeskTest {
    /** Разрешение на файлы уже выдано. */
    @Implements(Environment.class) public static class FilesAllowed extends ShadowEnvironment { @Implementation protected static boolean isExternalStorageManager() { return true; } }
    private ActivityController<Desk> c; private Desk d;
    @Before public void open() throws Exception {
        File h = Explorer.home(); for (String n : new String[]{"Download", "Documents", "DCIM", "Music", "Movies"}) new File(h, n).mkdirs();
        try (Writer w = new FileWriter(new File(h, "Documents/Список.txt"))) { w.write("Молоко\nХлеб\n"); }
        Bitmap b = Bitmap.createBitmap(640, 420, Bitmap.Config.ARGB_8888); b.eraseColor(0xFF2BA982); try (OutputStream o = new FileOutputStream(new File(h, "DCIM/Фото 1.png"))) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
        c = Robolectric.buildActivity(Desk.class).setup(); d = c.get(); settle();
    }
    @After public void close() { c.pause().stop().destroy(); assertNull(Desk.me); }
    private void settle() { for (int i = 0; i < 12; i++) { try { Thread.sleep(25); } catch (InterruptedException ignored) { } shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(60)); } }
    private void shot(String n) throws IOException {
        settle(); String dir = System.getProperty("shots", ""); if (dir.isEmpty()) return; View v = d.getWindow().getDecorView(); Bitmap b = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888); v.draw(new Canvas(b)); new File(dir).mkdirs(); try (OutputStream o = new FileOutputStream(new File(dir, n + ".png"))) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
    }
    private View find(View v, String t) { if (v.getVisibility() != View.VISIBLE) return null; if (v instanceof TextView && t.contentEquals(((TextView) v).getText()) || t.contentEquals(String.valueOf(v.getContentDescription()))) return v; if (v instanceof ViewGroup) for (int i = ((ViewGroup) v).getChildCount() - 1; i >= 0; i--) { View r = find(((ViewGroup) v).getChildAt(i), t); if (r != null) return r; } return null; }
    private View get(String t) { View v = find(d.getWindow().getDecorView(), t); assertNotNull("Не видно: " + t, v); return v; }
    private void click(String t) { View v = get(t); while (!v.isClickable()) v = (View) v.getParent(); int[] a = new int[2]; v.getLocationInWindow(a); touch(a[0] + v.getWidth() / 2f, a[1] + v.getHeight() / 2f, 0, 0); }
    private void touch(float x, float y, float dx, float dy) {
        long t = SystemClock.uptimeMillis(); send(t, MotionEvent.ACTION_DOWN, x, y); if (dx != 0 || dy != 0) for (int i = 1; i <= 5; i++) send(t, MotionEvent.ACTION_MOVE, x + dx * i / 5, y + dy * i / 5); send(t, MotionEvent.ACTION_UP, x + dx, y + dy); settle();
    }
    private void send(long t, int a, float x, float y) { MotionEvent e = MotionEvent.obtain(t, SystemClock.uptimeMillis(), a, x, y, 0); e.setSource(InputDevice.SOURCE_TOUCHSCREEN); d.dispatchTouchEvent(e); e.recycle(); }
    private void dbl(String t) { for (int i = 0; i < 2; i++) { View v = get(t); while (!v.isClickable()) v = (View) v.getParent(); v.performClick(); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50)); } settle(); }
    private void key(int k, int meta) { long t = SystemClock.uptimeMillis(); d.dispatchKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, k, 0, meta)); d.dispatchKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, k, 0, meta)); settle(); }

    @Test public void startMenuOpensPrograms() throws Exception { shot("01-стол"); click("Пуск"); get("Программы рабочего стола"); shot("02-пуск"); click("Калькулятор"); assertEquals(1, d.wins.size()); assertEquals("calc", d.top().app.id); for (String s : new String[]{"7", "×", "6", "="}) click(s); get("42"); shot("03-калькулятор"); click("Закрыть"); assertEquals(0, d.wins.size()); }
    @Test public void everyProgramOpensAndCloses() throws Exception { int n = 10; for (String[] a : App.ALL) if (!a[0].equals("touchpad")) { Win w = d.open(a[0], null); assertNotNull(a[0], w); shot(n++ + "-" + a[0]); w.close(); settle(); assertEquals(a[0], 0, d.wins.size()); } }
    @Test public void explorerOpensFileAndCreatesFolder() throws Exception {
        d.open("explorer", new File(Explorer.home(), "Documents").getPath()); settle(); View f = get("Список.txt"); assertNotNull(f); dbl("Список.txt"); assertEquals("notepad", d.top().app.id); shot("20-проводник-и-блокнот"); d.top().close(); settle();
        click("Создать"); click("Папку"); shot("21-новая-папка"); click("Готово"); assertTrue(new File(Explorer.home(), "Documents/Новая папка").isDirectory()); get("Новая папка");
        View row = get("Список.txt"); while (!row.isLongClickable()) row = (View) row.getParent(); row.performLongClick(); settle(); shot("22-меню-файла"); click("Удалить"); assertTrue(new File(Explorer.home(), "Documents/Список.txt").exists()); click("Удалить"); settle(); assertFalse(new File(Explorer.home(), "Documents/Список.txt").exists());
    }
    @Test public void notepadAsksBeforeLosingText() throws Exception {
        File f = new File(Explorer.home(), "Documents/Список.txt"); Win w = d.open("notepad", f.getPath()); settle(); EditText t = (EditText) get("Молоко\nХлеб\n"); t.append("Сыр"); settle(); w.close(); settle(); assertEquals(1, d.wins.size()); get("Сохранить изменения?"); shot("23-сохранить"); click("Отмена"); assertEquals(1, d.wins.size()); key(KeyEvent.KEYCODE_S, KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON); assertEquals("Молоко\nХлеб\nСыр", new String(java.nio.file.Files.readAllBytes(f.toPath()))); w.close(); assertEquals(0, d.wins.size());
    }
    @Test public void windowsMoveSnapAndMinimize() throws Exception {
        Win w = d.open("monitor", null); settle(); int[] a = new int[2]; w.getLocationInWindow(a); FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) w.getLayoutParams(); int x = p.leftMargin; touch(a[0] + U.d(100), a[1] + U.d(18), U.d(60), U.d(20)); assertEquals(x + U.d(60), ((FrameLayout.LayoutParams) w.getLayoutParams()).leftMargin, 2);
        w.getLocationInWindow(a); int ww = w.getWidth(); touch(a[0] + w.getWidth() - 2, a[1] + U.d(120), U.d(50), 0); assertEquals(ww + U.d(50), w.getWidth(), 2);
        key(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.META_CTRL_ON | KeyEvent.META_ALT_ON); assertEquals(((View) w.getParent()).getWidth() / 2, w.getWidth()); d.open("calc", null); settle(); shot("24-два-окна"); click("Показать рабочий стол"); assertNull(d.top()); click("Показать рабочий стол"); assertNotNull(d.top()); w.toggleMax(); settle(); assertTrue(w.maximized); w.toggleMax(); settle(); assertFalse(w.maximized);
    }
    @Test public void panels() throws Exception { d.quick(); shot("25-быстрые"); d.calendar(0); shot("26-календарь"); d.notifications(); shot("27-уведомления"); d.onBackPressed(); d.menu(U.d(5000), U.d(5000), "Пункт", (Runnable) () -> { }); settle(); View v = get("Пункт"); int[] a = new int[2]; v.getLocationInWindow(a); assertTrue(a[0] + v.getWidth() <= d.getWindow().getDecorView().getWidth()); }
    @Test public void themeSwitch() throws Exception { d.open("calc", null); d.open("settings", null); settle(); click("Тёмная тема"); assertFalse(U.dark); assertEquals(1, d.wins.size()); assertEquals("settings", d.top().app.id); shot("28-светлая"); d.open("explorer", null); d.sp.edit().putString("wall", "1").apply(); d.wallpaper(); d.start(); shot("29-светлый-пуск"); d.closePanel(); d.build(); assertEquals(2, d.wins.size()); assertNotNull(d.top().getParent()); }
    @Test public void themeChangeKeepsUnsavedText() { Win w = d.open("notepad", null); settle(); ((EditText) d.getWindow().getDecorView().findFocus()).append("важно"); d.open("settings", null); settle(); click("Тёмная тема"); get("Сохранить изменения?"); assertTrue(d.sp.getBoolean("dark", true)); assertTrue(d.wins.contains(w)); }
    @Test public void phoneAppsLaunch() throws Exception {
        ShadowPackageManager pm = shadowOf(d.getPackageManager()); ComponentName n = new ComponentName("com.example.tv", "com.example.tv.Go"); ActivityInfo ai = pm.addActivityIfNotPresent(n); ai.nonLocalizedLabel = "Чужое"; pm.addIntentFilterForActivity(n, launcher()); d.sendBroadcast(new Intent()); c.pause().stop().destroy(); c = Robolectric.buildActivity(Desk.class).setup(); d = c.get(); settle(); click("Пуск"); click("Чужое"); Intent i = shadowOf(d).getNextStartedActivity(); assertEquals(n, i.getComponent()); get("Чужое");
    }
    private IntentFilter launcher() { IntentFilter f = new IntentFilter(Intent.ACTION_MAIN); f.addCategory(Intent.CATEGORY_LAUNCHER); f.addCategory(Intent.CATEGORY_DEFAULT); return f; }
    @Test public void padDrawsAndFilesAreGuarded() throws Exception {
        ActivityController<Pad> p = Robolectric.buildActivity(Pad.class).setup(); settle(); p.pause().stop().destroy();
        try { d.getContentResolver().openInputStream(android.net.Uri.parse("content://com.repro.desktop.files/data/data/com.repro.desktop/shared_prefs/desktop.xml")); fail(); } catch (IOException | RuntimeException ok) { }
    }
}
