package com.repro.desktop;

import android.service.notification.NotificationListenerService;

/** Доступ к уведомлениям телефона. Работает только после разрешения пользователя, ничего не сохраняет и не отправляет. */
public final class Notes extends NotificationListenerService {
    static Notes me;
    @Override public void onListenerConnected() { me = this; }
    @Override public void onListenerDisconnected() { me = null; }
    @Override public void onDestroy() { me = null; super.onDestroy(); }
}
