package com.repro.desktop;

import android.app.*;
import android.content.Intent;
import android.os.Bundle;
import android.view.Display;

/** Точка входа. Есть второй экран: стол уходит на телевизор, а телефон становится тачпадом. Нет: стол открывается здесь. */
public final class Main extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); Display tv = Desk.tv(this); boolean done = false;
        if (tv != null) try {
            ActivityOptions o = ActivityOptions.makeBasic(); o.setLaunchDisplayId(tv.getDisplayId());
            startActivity(new Intent(this, Desk.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), o.toBundle());
            startActivity(new Intent(this, Pad.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); done = true;
        } catch (RuntimeException ignored) { /* система не пустила на второй экран */ }
        if (!done) startActivity(new Intent(this, Desk.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        finish();
    }
}
