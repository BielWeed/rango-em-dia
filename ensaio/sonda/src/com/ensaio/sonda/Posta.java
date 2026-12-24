package com.ensaio.sonda;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** So do ensaio: posta um aviso em canal de importancia alta com o som padrao, na categoria pedida. */
public class Posta extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel("sonda", "Sonda de som", NotificationManager.IMPORTANCE_HIGH));
        String tag = intent.getStringExtra("tag");
        boolean alarme = "alarm".equals(intent.getStringExtra("cat"));
        Notification aviso = new Notification.Builder(context, "sonda")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Sonda " + tag)
                .setCategory(alarme ? Notification.CATEGORY_ALARM : Notification.CATEGORY_EVENT)
                .build();
        if (intent.getBooleanExtra("insiste", false)) {
            aviso.flags |= Notification.FLAG_INSISTENT;
        }
        manager.notify(tag, 1, aviso);
    }
}
