#!/usr/bin/env python3
# So da sonda do P49: poe no codigo medido (/tmp/base) um receptor que reposta o aviso do pedido que esta na bandeja, com a mesma
# tag e o mesmo id. Nunca entra no repositorio do aplicativo nem no que vai ao dono.
import io, sys

base = sys.argv[1] + '/android-app/src/main/'
io.open(base + 'java/com/barberflow/app/messaging/ReligarSondaReceiver.kt', 'w', encoding='utf-8').write("""package com.barberflow.app.messaging

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/** SO DA SONDA (P49). modo "repostar": notify de novo. modo "religar": cancel e notify. */
class ReligarSondaReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val modo = intent.getStringExtra("modo")
        if (modo == "campainha" || modo == "normal") {
            context.getSharedPreferences("sonda", Context.MODE_PRIVATE).edit().putBoolean("campainha", modo == "campainha").commit()
            Log.i("SONDA", "modo $modo")
            return
        }
        val manager = context.getSystemService(NotificationManager::class.java)
        val alvo = manager.activeNotifications.firstOrNull { it.id == OrderAlerts.NOTIFICATION_ID && it.tag?.startsWith("novo:") == true }
        if (alvo == null) {
            Log.i("SONDA", "sem pedido na bandeja")
            return
        }
        val antes = alvo.notification.flags
        if (modo == "religar") manager.cancel(alvo.tag, alvo.id)
        manager.notify(alvo.tag, alvo.id, alvo.notification)
        Log.i("SONDA", "repostado $modo marcas=$antes")
    }
}
""")
# Caso E: no modo campainha, o aviso de pedido sai por OUTRO canal (o canal nao muda depois de criado), com o som como campainha.
aviso = base + 'java/com/barberflow/app/messaging/AvisoDoRango.kt'
s = io.open(aviso, encoding='utf-8').read().replace('\r\n', '\n')
alvo = '    NotificationCompat.Builder(context, canal)\n        .setCategory(if (esperaACasa'
assert s.count(alvo) == 1
s = s.replace(alvo, '    NotificationCompat.Builder(context, canalDaSonda(context, canal))\n        .setCategory(if (esperaACasa')
s += """
/** SO DA SONDA. */
private fun canalDaSonda(context: Context, canal: String): String {
    if (canal != OrderAlerts.CHANNEL_ID || !context.getSharedPreferences("sonda", Context.MODE_PRIVATE).getBoolean("campainha", false)) return canal
    val id = canal + "_campainha"
    val som = android.media.AudioAttributes.Builder()
        .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()
    val novo = android.app.NotificationChannel(id, "Pedidos (sonda campainha)", NotificationManager.IMPORTANCE_HIGH)
    novo.setSound(android.provider.Settings.System.DEFAULT_NOTIFICATION_URI, som)
    novo.enableVibration(true)
    context.getSystemService(NotificationManager::class.java).createNotificationChannel(novo)
    return id
}
"""
io.open(aviso, 'w', encoding='utf-8').write(s)

manifesto = base + 'AndroidManifest.xml'
s = io.open(manifesto, encoding='utf-8').read()
assert s.count('</application>') == 1
s = s.replace('</application>', '    <receiver android:name="com.barberflow.app.messaging.ReligarSondaReceiver" android:exported="false" />\n    </application>')
io.open(manifesto, 'w', encoding='utf-8').write(s)
print('gancho da sonda no lugar')
