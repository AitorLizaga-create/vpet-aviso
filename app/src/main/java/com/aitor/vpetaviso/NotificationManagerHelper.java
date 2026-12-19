package com.aitor.vpetaviso;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;

/** Aviso de prueba aunque el servicio no este en marcha. */
final class NotificationManagerHelper {
    static void test(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        NotificationChannel a = new NotificationChannel(VpetService.CH_ALERT, "Avisos del Digimon", NotificationManager.IMPORTANCE_HIGH);
        a.enableVibration(true);
        nm.createNotificationChannel(a);
        Notification n = new Notification.Builder(c, VpetService.CH_ALERT)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("Prueba de aviso")
                .setContentText("Si ves y notas esto, los avisos funcionan")
                .setAutoCancel(true)
                .build();
        try { nm.notify(VpetService.ID_ALERT, n); } catch (SecurityException ignored) { }
    }
}
