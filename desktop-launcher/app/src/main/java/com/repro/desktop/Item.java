package com.repro.desktop;

import android.content.ComponentName;
import android.graphics.drawable.Drawable;

/** Строка меню «Пуск»: своя программа (id вида app:explorer) или приложение телефона (id это пакет/класс). */
final class Item {
    final String id, label; final Drawable icon;
    Item(String id, String label, Drawable icon) { this.id = id; this.label = label; this.icon = icon; }
    boolean own() { return id.startsWith("app:"); }
    String app() { return id.substring(4); }
    ComponentName comp() { return ComponentName.unflattenFromString(id); }
    String pkg() { return own() ? null : comp().getPackageName(); }
    /** Один Drawable нельзя рисовать сразу в двух местах разного размера. */
    Drawable pic() { Drawable.ConstantState s = icon.getConstantState(); return own() ? App.icon(app()) : s == null ? icon : s.newDrawable().mutate(); }
}
