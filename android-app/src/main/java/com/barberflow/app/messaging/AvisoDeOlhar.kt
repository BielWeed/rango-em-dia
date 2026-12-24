package com.barberflow.app.messaging

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.core.app.NotificationCompat
import com.barberflow.app.MainActivity
import com.barberflow.app.R
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.ui.shell.MainTab

/**
 * Aviso no celular de que uma conversa precisa de olho humano sem o cliente ter pedido: comprovante de Pix, áudio ou foto, e o robô que
 * não entendeu. É o que torna verdade o "já avisei a casa" que o cliente lê.
 *
 * Usa o canal de [StoreRequestAlerts] (mesmo assunto, um ajuste só para o dono), um aviso por conversa, sem nome na tela bloqueada.
 */
internal class AvisoDeOlhar(context: Context) {
    private val context: Context = context.applicationContext ?: context

    /** Devolve `true` só se o aviso saiu. Nunca lança. */
    fun avisar(conversationId: String, nome: String, motivo: AttentionReason, silencioso: Boolean, pedido: Int? = null, saiu: Boolean = false): Boolean = try {
        StoreRequestAlerts(context).ensureChannel()
        val manager = context.getSystemService(NotificationManager::class.java)
        val pode = manager != null && RobotAlerts.canPost(context) && !RobotAlerts.isChannelBlocked(context, StoreRequestAlerts.CHANNEL_ID)
        if (pode) manager?.notify(conversationId, idDe(motivo), montar(conversationId, nome, motivo, silencioso, pedido, saiu))
        pode
    } catch (error: Exception) {
        Log.w(TAG, "aviso de conversa para olhar não saiu: ${error.javaClass.simpleName}")
        false
    }

    private fun montar(conversationId: String, nome: String, motivo: AttentionReason, silencioso: Boolean, pedido: Int?, saiu: Boolean): Notification {
        val quem = nome.trim().takeUnless { StoreRequestAlerts.isPlaceholderName(it) } ?: "Um cliente"
        val aba = if (motivo == AttentionReason.PIX_RECEIPT || pedido != null) MainTab.PEDIDOS else MainTab.CLIENTES
        val abrir = PendingIntent.getActivity(
            context,
            idDe(motivo) * 31 + conversationId.hashCode(),
            MainActivity.openTabIntent(context, aba, Uri.Builder().scheme("rangoemdia").authority(if (motivo == AttentionReason.HUMAN) "recado" else "olhar").appendPath(conversationId).build()),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val generico = NotificationCompat.Builder(context, StoreRequestAlerts.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_robo).setContentTitle(TITULO_PUBLICO).build()
        return NotificationCompat.Builder(context, StoreRequestAlerts.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_robo)
            .setContentTitle(titulo(quem, motivo, saiu))
            .setContentText(texto(motivo, pedido, saiu))
            .setStyle(NotificationCompat.BigTextStyle().bigText(texto(motivo, pedido, saiu)))
            .setContentIntent(abrir)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(generico)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(if (silencioso) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_HIGH)
            .setSilent(silencioso)
            .build()
    }

    companion object {
        private const val TAG = "AvisoDeOlhar"
        const val NOTIFICATION_ID = 7120
        /** O recado que o cliente deixou antes de voltar ao robô: aviso à parte, para não tomar o lugar do comprovante de Pix. */
        const val RECADO_ID = 7122
        /** Comprovante é dinheiro: o áudio ou a localização que vem logo depois não pode tomar o lugar dele na bandeja. */
        const val PIX_ID = 7123
        private fun idDe(motivo: AttentionReason) = when (motivo) { AttentionReason.HUMAN -> RECADO_ID; AttentionReason.PIX_RECEIPT -> PIX_ID; else -> NOTIFICATION_ID }
        const val TITULO_PUBLICO = "Um cliente precisa da casa"

        /** [saiu]: o pedido no Pix já está na rua ou pronto, e a foto pode ser da comida. */
        fun titulo(quem: String, motivo: AttentionReason, saiu: Boolean = false): String = when (motivo) {
            AttentionReason.PIX_RECEIPT -> if (saiu) "$quem mandou uma imagem" else "$quem mandou a imagem do Pix"
            AttentionReason.LOOP -> "O robô não entendeu $quem"
            AttentionReason.QUOTA -> "$quem ficou sem resposta"
            AttentionReason.HUMAN -> "$quem quis falar com a casa"
            else -> "$quem mandou algo que o robô não lê"
        }

        fun texto(motivo: AttentionReason, pedido: Int? = null, saiu: Boolean = false): String = when (motivo) {
            AttentionReason.HUMAN -> (if (pedido != null) "O último pedido é o #$pedido. " else "") + "Leia a conversa no WhatsApp: o robô já voltou a atender."
            AttentionReason.PIX_RECEIPT -> if (saiu) "Abra a conversa: pode ser o comprovante do Pix" + (pedido?.let { " do pedido #$it." } ?: ".") else (if (pedido != null) "Pedido #$pedido: confira" else "Confira") + " no banco se o dinheiro caiu antes de liberar."
            AttentionReason.LOOP -> "Ele parou de responder nessa conversa. Responda no WhatsApp e, quando terminar, devolva ao robô na tela Clientes."
            AttentionReason.QUOTA -> "Foram muitas mensagens seguidas, e o robô parou nessa conversa. Responda no WhatsApp e, quando terminar, devolva ao robô na tela Clientes."
            else -> "Pode ser áudio, foto ou localização. Abra a conversa no WhatsApp. O robô continua atendendo."
        }
    }
}
