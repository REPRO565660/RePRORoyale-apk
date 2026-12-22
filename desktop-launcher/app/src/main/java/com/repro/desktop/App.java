package com.repro.desktop;

import android.graphics.drawable.Drawable;
import android.view.*;

/** Программа, которая живёт в окне рабочего стола. */
abstract class App {
    Desk d; Win w; String id;
    abstract View create();
    void opened() {}
    void closed() {}
    /** false: программа сама спросит пользователя и потом закроет окно. */
    boolean canClose() { return true; }
    boolean key(int code, KeyEvent e) { return false; }
    boolean back() { return false; }
    float[] size() { return new float[]{620, 400}; }

    static final String[][] ALL = {
        {"explorer", "Проводник", "folder", "FFC9820A"}, {"browser", "Браузер", "globe", "FF2F6BDE"},
        {"notepad", "Блокнот", "text", "FF1E87B8"}, {"photos", "Фото", "image", "FF1C8A6A"},
        {"media", "Плеер", "play", "FFC93A3A"}, {"calc", "Калькулятор", "calc", "FF6B4BD0"},
        {"monitor", "Диспетчер", "chart", "FF2C8A45"}, {"terminal", "Терминал", "term", "FF2B3448"},
        {"settings", "Настройки", "gear", "FF55627A"}, {"touchpad", "Тачпад", "touch", "FFB83A86"}};
    static String[] info(String id) { for (String[] a : ALL) if (a[0].equals(id)) return a; return null; }
    static Drawable icon(String id) { String[] a = info(id); return new Ico(a[2], 0xFFFFFFFF, (int) Long.parseLong(a[3], 16)); }
    static App make(String id, String arg) {
        switch (id) {
            case "explorer": return new Explorer(arg);
            case "browser": return new Browser(arg);
            case "notepad": return new Notepad(arg);
            case "photos": return new Photos(arg);
            case "media": return new Media(arg);
            case "calc": return new Calc();
            case "monitor": return new Monitor();
            case "terminal": return new Terminal();
            default: return new Prefs();
        }
    }
}
