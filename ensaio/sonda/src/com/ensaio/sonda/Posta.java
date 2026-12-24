package com.ensaio.sonda;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * So do ensaio: posta, cala e apaga avisos em canal de importancia alta com o som padrao.
 * acao posta: tag, id, cat (EVENT ou ALARM), grupo (ausente = sem grupo), resumo, insiste, troca (apaga o mesmo id antes).
 * acao cala: o que o calar() do Rango faz. acao apaga: tira o aviso.
 */
public class Posta extends BroadcastReceiver {
    private static final String CANAL = "sonda";

    @Override
    public void onReceive(Context context, Intent intent) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CANAL, "Sonda de som", NotificationManager.IMPORTANCE_HIGH));
        String acao = intent.getStringExtra("acao");
        String tag = intent.getStringExtra("tag");
        int id = intent.getIntExtra("id", 1);
        String grupo = intent.getStringExtra("grupo");
        if ("apaga".equals(acao)) {
            manager.cancel(tag, id);
            return;
        }
        if ("cala".equals(acao)) {
            // O calar() do Rango tira o aviso e o devolve com o setSilent(true) do androidx, que no Android 8 ou mais vira:
            // o grupo do proprio aviso (ou "silent", se nao tinha), GROUP_ALERT_SUMMARY, sem resumo e sem insistir.
            manager.cancel(tag, id);
            manager.notify(tag, id, aviso(context, intent, tag, grupo == null ? "silent" : grupo)
                    .setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
                    .build());
            return;
        }
        if (intent.getBooleanExtra("troca", false)) {
            manager.cancel(tag, id);
        }
        if (intent.getBooleanExtra("resumo", false)) {
            manager.notify("resumo", 2, aviso(context, intent, "resumo", grupo)
                    .setGroupSummary(true)
                    .setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN)
                    .build());
        }
        Notification.Builder builder = aviso(context, intent, tag, grupo);
        if (grupo != null) {
            builder.setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN);
        }
        Notification pronto = builder.build();
        if (intent.getBooleanExtra("insiste", false)) {
            pronto.flags |= Notification.FLAG_INSISTENT;
        }
        manager.notify(tag, id, pronto);
    }

    private static Notification.Builder aviso(Context context, Intent intent, String tag, String grupo) {
        boolean alarme = "ALARM".equals(intent.getStringExtra("cat"));
        Notification.Builder builder = new Notification.Builder(context, CANAL)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Sonda " + tag)
                .setCategory(alarme ? Notification.CATEGORY_ALARM : Notification.CATEGORY_EVENT);
        if (grupo != null) {
            builder.setGroup(grupo);
        }
        return builder;
    }
}
