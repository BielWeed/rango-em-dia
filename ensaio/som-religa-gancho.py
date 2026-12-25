#!/usr/bin/env python3
# So do ensaio do religar (P54): interrompe UMA vez a entrega do aviso de pedido novo, no ponto exato entre gravar o pedido e avisar.
#   morre   o processo do aplicativo morre ali, como quando o Android o mata.
#   engole  o aviso se perde e o processo segue vivo: so o alarme do aplicativo pode trazer o aviso de volta.
# Sem pedir pelo comando, nada muda. Nunca entra no repositorio do aplicativo nem no que vai ao dono.
import io, sys

base = sys.argv[1] + '/android-app/src/main/'
io.open(base + 'java/com/barberflow/app/messaging/SondaReliga.kt', 'w', encoding='utf-8').write("""package com.barberflow.app.messaging

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/** SO DO ENSAIO (P54). */
internal object SondaReliga {
    /** Devolve se o aviso deve ser engolido. Vale para um pedido so. */
    fun interrompe(context: Context, notice: OwnerNotice): Boolean {
        if (notice !is OwnerNotice.OrderCreated) return false
        val marca = context.getSharedPreferences("sonda", Context.MODE_PRIVATE)
        val modo = marca.getString("modo", null) ?: return false
        marca.edit().remove("modo").commit()
        Log.i("SONDA", "aviso interrompido: $modo")
        if (modo == "morre") {
            android.os.Process.killProcess(android.os.Process.myPid())
            Thread.sleep(10_000L)
        }
        return true
    }
}

class SondaReligaReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val modo = intent.getStringExtra("modo") ?: return
        context.getSharedPreferences("sonda", Context.MODE_PRIVATE).edit().putString("modo", modo).commit()
        Log.i("SONDA", "armado: $modo")
    }
}
""")


def troca(arquivo, alvo, novo):
    s = io.open(arquivo, encoding='utf-8').read().replace('\r\n', '\n')
    assert s.count(alvo) == 1, (arquivo, s.count(alvo), alvo)
    io.open(arquivo, 'w', encoding='utf-8', newline='\n').write(s.replace(alvo, novo))


troca(base + 'java/com/barberflow/app/messaging/WhatsAppNotificationService.kt',
      'onOwnerNotice = { notice -> OwnerNoticeDelivery.deliver(applicationContext, db, notice) },',
      'onOwnerNotice = { notice -> if (!SondaReliga.interrompe(applicationContext, notice)) OwnerNoticeDelivery.deliver(applicationContext, db, notice) },')
troca(base + 'AndroidManifest.xml', '</application>',
      '    <receiver android:name="com.barberflow.app.messaging.SondaReligaReceiver" android:exported="false" />\n    </application>')
print('gancho do ensaio do religar no lugar')
