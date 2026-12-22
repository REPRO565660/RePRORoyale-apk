package com.repro.desktop;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Стрелка для управления с телефона. Обычная мышка рисует свою стрелку сама. */
final class Cursor extends View {
    float x, y; private final Paint a = new Paint(Paint.ANTI_ALIAS_FLAG), b = new Paint(Paint.ANTI_ALIAS_FLAG); private final Path p = new Path();
    Cursor(Context c) { super(c); a.setColor(0xFFFFFFFF); b.setColor(0xFF101828); b.setStyle(Paint.Style.STROKE); b.setStrokeJoin(Paint.Join.ROUND); b.setStrokeWidth(1.4f); p.moveTo(0, 0); p.lineTo(0, 17); p.lineTo(4, 13.5f); p.lineTo(7, 20); p.lineTo(10, 18.7f); p.lineTo(7.2f, 12.500f); p.lineTo(12.5f, 12); p.close(); setElevation(1000); }
    void at(float nx, float ny) { x = nx; y = ny; invalidate(); }
    @Override protected void onDraw(Canvas c) { c.save(); c.translate(x, y); c.scale(U.k * 1.15f, U.k * 1.15f); c.drawPath(p, a); c.drawPath(p, b); c.restore(); }
}
