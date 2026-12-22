package com.repro.desktop;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import java.util.*;

/** Значки, нарисованные кодом в сетке 24x24. Большими буквами команды пути, O это круг, F включает заливку. */
final class Ico extends Drawable {
    static final Map<String, String> P = new HashMap<>();
    static {
        String[] s = {
            "start", "F M 4 4 L 11 4 L 11 11 L 4 11 Z M 13 4 L 20 4 L 20 11 L 13 11 Z M 4 13 L 11 13 L 11 20 L 4 20 Z M 13 13 L 20 13 L 20 20 L 13 20 Z",
            "search", "O 10 10 6 M 15 15 L 21 21", "close", "M 6 6 L 18 18 M 18 6 L 6 18", "min", "M 5 12 L 19 12",
            "max", "M 5 5 L 19 5 L 19 19 L 5 19 Z", "restore", "M 5 9 L 15 9 L 15 19 L 5 19 Z M 9 9 L 9 5 L 19 5 L 19 15 L 15 15",
            "folder", "M 3 6 L 10 6 L 12 9 L 21 9 L 21 19 L 3 19 Z", "file", "M 6 3 L 14 3 L 19 8 L 19 21 L 6 21 Z M 14 3 L 14 8 L 19 8",
            "text", "M 6 3 L 18 3 L 18 21 L 6 21 Z M 9 8 L 15 8 M 9 12 L 15 12 M 9 16 L 13 16",
            "globe", "O 12 12 9 M 3 12 L 21 12 M 12 3 C 17 8 17 16 12 21 M 12 3 C 7 8 7 16 12 21",
            "image", "M 3 5 L 21 5 L 21 19 L 3 19 Z M 3 17 L 9 11 L 14 16 L 17 13 L 21 17 O 16 9 1.5",
            "play", "F M 7 4 L 20 12 L 7 20 Z", "pause", "F M 6 4 L 10 4 L 10 20 L 6 20 Z M 14 4 L 18 4 L 18 20 L 14 20 Z",
            "next", "F M 5 4 L 16 12 L 5 20 Z M 17 4 L 20 4 L 20 20 L 17 20 Z", "prev", "F M 19 4 L 8 12 L 19 20 Z M 4 4 L 7 4 L 7 20 L 4 20 Z",
            "music", "M 9 18 L 9 5 L 20 3 L 20 16 O 6.500 18 2.500 O 17.500 16 2.500",
            "calc", "M 5 3 L 19 3 L 19 21 L 5 21 Z M 8 7 L 16 7 M 8 12 L 9 12 M 12 12 L 13 12 M 16 12 L 16.500 12 M 8 16 L 9 16 M 12 16 L 13 16 M 16 16 L 16.500 16",
            "gear", "O 12 12 4 M 12 2 L 12 6 M 12 18 L 12 22 M 2 12 L 6 12 M 18 12 L 22 12 M 5 5 L 8 8 M 16 16 L 19 19 M 19 5 L 16 8 M 8 16 L 5 19",
            "chart", "M 3 12 L 7 12 L 10 5 L 14 19 L 17 12 L 21 12", "term", "M 3 5 L 21 5 L 21 19 L 3 19 Z M 7 9 L 10 12 L 7 15 M 12 15 L 17 15",
            "touch", "M 4 4 L 20 4 L 20 20 L 4 20 Z M 4 15 L 20 15 M 12 15 L 12 20", "back", "M 14 5 L 7 12 L 14 19", "fwd", "M 10 5 L 17 12 L 10 19",
            "up", "M 12 20 L 12 5 M 6 11 L 12 5 L 18 11", "down", "M 12 4 L 12 19 M 6 13 L 12 19 L 18 13", "reload", "M 19 8 C 15 2 5 4 5 12 C 5 20 16 22 19 15 M 19 3 L 19 8 L 14 8",
            "plus", "M 12 5 L 12 19 M 5 12 L 19 12", "home", "M 4 11 L 12 4 L 20 11 L 20 20 L 4 20 Z", "star", "M 12 3 L 15 9 L 21 10 L 16.500 14 L 18 21 L 12 17.500 L 6 21 L 7.500 14 L 3 10 L 9 9 Z",
            "wifi", "M 2 9 C 8 3 16 3 22 9 M 6 13 C 10 9 14 9 18 13 M 10 17 C 11 16 13 16 14 17", "nowifi", "M 2 9 C 8 3 16 3 22 9 M 6 13 C 10 9 14 9 18 13 M 4 20 L 20 4",
            "bt", "M 7 8 L 17 16 L 12 20 L 12 4 L 17 8 L 7 16", "sound", "M 4 9 L 8 9 L 13 5 L 13 19 L 8 15 L 4 15 Z M 16 9 C 18 11 18 13 16 15 M 19 6 C 22 10 22 14 19 18",
            "sun", "O 12 12 4 M 12 2 L 12 5 M 12 19 L 12 22 M 2 12 L 5 12 M 19 12 L 22 12 M 5 5 L 7 7 M 17 17 L 19 19 M 19 5 L 17 7 M 7 17 L 5 19",
            "bell", "M 5 17 L 7 15 L 7 10 C 7 3 17 3 17 10 L 17 15 L 19 17 Z M 10 20 L 14 20", "cast", "M 3 8 L 3 5 L 21 5 L 21 19 L 14 19 M 3 12 C 7 12 10 15 10 19 M 3 16 C 5 16 6 17 6 19",
            "list", "M 4 6 L 20 6 M 4 12 L 20 12 M 4 18 L 20 18", "grid", "M 4 4 L 10 4 L 10 10 L 4 10 Z M 14 4 L 20 4 L 20 10 L 14 10 Z M 4 14 L 10 14 L 10 20 L 4 20 Z M 14 14 L 20 14 L 20 20 L 14 20 Z",
            "dots", "F O 5 12 1.800 O 12 12 1.800 O 19 12 1.800", "phone", "M 7 2 L 17 2 L 17 22 L 7 22 Z M 11 19 L 13 19", "sd", "M 6 3 L 15 3 L 19 7 L 19 21 L 6 21 Z M 9 6 L 9 9 M 12 6 L 12 9",
            "trash", "M 4 7 L 20 7 M 9 7 L 9 4 L 15 4 L 15 7 M 6 7 L 7 21 L 17 21 L 18 7", "zip", "M 5 3 L 19 3 L 19 21 L 5 21 Z M 12 3 L 12 13 M 10 13 L 14 13 L 14 17 L 10 17 Z",
            "save", "M 4 4 L 17 4 L 20 7 L 20 20 L 4 20 Z M 8 4 L 8 9 L 15 9 L 15 4 M 7 20 L 7 14 L 17 14 L 17 20", "rotate", "M 5 8 C 9 2 19 4 19 12 C 19 20 8 22 5 15 M 5 3 L 5 8 L 10 8",
            "power", "M 12 3 L 12 11 M 7 6 C 0 12 5 21 12 21 C 19 21 24 12 17 6", "kbd", "M 2 6 L 22 6 L 22 18 L 2 18 Z M 6 10 L 7 10 M 10 10 L 11 10 M 14 10 L 15 10 M 18 10 L 18.500 10 M 7 14 L 17 14",
            "check", "M 5 12 L 10 17 L 20 6", "apk", "M 5 12 C 5 3 19 3 19 12 Z M 5 14 L 19 14 L 19 21 L 5 21 Z M 9 9 L 9.500 9 M 15 9 L 15.500 9"};
        for (int i = 0; i < s.length; i += 2) P.put(s[i], s[i + 1]);
    }
    private final Path path = new Path();
    private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG), tile;
    private final boolean fill;
    private final int tileColor;

    Ico(String name, int color) { this(name, color, 0); }
    /** С цветом плитки значок похож на обычный значок приложения. */
    Ico(String name, int color, int tileColor) {
        this.tileColor = tileColor; tile = tileColor == 0 ? null : new Paint(Paint.ANTI_ALIAS_FLAG);
        String src = P.containsKey(name) ? P.get(name) : P.get("file");
        String[] t = src.split(" "); fill = t[0].equals("F");
        for (int i = fill ? 1 : 0; i < t.length; ) {
            switch (t[i]) {
                case "M": path.moveTo(f(t, i + 1), f(t, i + 2)); i += 3; break;
                case "L": path.lineTo(f(t, i + 1), f(t, i + 2)); i += 3; break;
                case "C": path.cubicTo(f(t, i + 1), f(t, i + 2), f(t, i + 3), f(t, i + 4), f(t, i + 5), f(t, i + 6)); i += 7; break;
                case "O": path.addCircle(f(t, i + 1), f(t, i + 2), f(t, i + 3), Path.Direction.CW); i += 4; break;
                default: path.close(); i++;
            }
        }
        pen.setColor(color); pen.setStrokeWidth(1.8f); pen.setStrokeJoin(Paint.Join.ROUND); pen.setStrokeCap(Paint.Cap.ROUND);
        pen.setStyle(fill ? Paint.Style.FILL : Paint.Style.STROKE);
    }
    private static float f(String[] t, int i) { return Float.parseFloat(t[i]); }
    @Override public void draw(Canvas c) {
        Rect b = getBounds(); float s = Math.min(b.width(), b.height());
        c.save(); c.translate(b.left + (b.width() - s) / 2, b.top + (b.height() - s) / 2);
        if (tile != null) {
            tile.setShader(new LinearGradient(0, 0, s, s, mix(tileColor, 0xFFFFFFFF, .18f), mix(tileColor, 0xFF000000, .12f), Shader.TileMode.CLAMP));
            c.drawRoundRect(0, 0, s, s, s * .24f, s * .24f, tile);
            c.translate(s * .22f, s * .22f); s *= .56f;
        }
        c.scale(s / 24, s / 24); c.drawPath(path, pen); c.restore();
    }
    static int mix(int a, int b, float t) {
        return Color.rgb(Math.round(Color.red(a) * (1 - t) + Color.red(b) * t), Math.round(Color.green(a) * (1 - t) + Color.green(b) * t), Math.round(Color.blue(a) * (1 - t) + Color.blue(b) * t));
    }
    @Override public void setAlpha(int a) { pen.setAlpha(a); }
    @Override public void setColorFilter(ColorFilter f) { pen.setColorFilter(f); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
