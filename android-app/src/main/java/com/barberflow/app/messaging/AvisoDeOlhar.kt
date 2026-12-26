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
import com.barberflow.app.adega.domain.AssuntoGrave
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
    fun avisar(conversationId: String, nome: String, motivo: AttentionReason, silencioso: Boolean, pedido: Int? = null, saiu: Boolean = false, escrito: Boolean = false): Boolean =
        postar(conversationId, idDe(motivo)) {
            val aba = if (motivo == AttentionReason.PIX_RECEIPT || pedido != null) MainTab.PEDIDOS else MainTab.CLIENTES
            montar(conversationId, idDe(motivo), titulo(quem(nome), motivo, escrito), texto(motivo, pedido, saiu, escrito), aba, if (motivo == AttentionReason.HUMAN) "recado" else "olhar", silencioso)
        }

    /** Assunto grave na espera. Um aviso por assunto: "quer cancelar" não pode tomar o lugar da alergia que a casa ainda não leu. */
    fun avisarAssunto(conversationId: String, nome: String, assunto: AssuntoGrave, silencioso: Boolean, pedido: Int?, eDinheiro: Boolean = false): Boolean =
        postar(conversationId, ASSUNTO_IDS[assunto.ordinal]) {
            montar(conversationId, ASSUNTO_IDS[assunto.ordinal], tituloDoAssunto(quem(nome), assunto), textoDoAssunto(pedido, eDinheiro && assunto != AssuntoGrave.DINHEIRO), if (pedido != null) MainTab.PEDIDOS else MainTab.CLIENTES, "assunto", silencioso)
        }

    /** A mensagem sem marca de recado: nunca toca, um aviso por cliente, e com lugar próprio para não tomar o de outro. */
    fun avisarMensagem(conversationId: String, nome: String, pedido: Int?): Boolean = postar(conversationId, MENSAGEM_ID) {
        montar(conversationId, MENSAGEM_ID, "${quem(nome)} mandou uma mensagem", textoDaMensagem(pedido), if (pedido != null) MainTab.PEDIDOS else MainTab.CLIENTES, "mensagem", silencioso = true, naTelaBloqueada = MENSAGEM_PUBLICA)
    }

    private fun quem(nome: String) = nome.trim().takeUnless { StoreRequestAlerts.isPlaceholderName(it) } ?: "Um cliente"

    private fun postar(conversationId: String, id: Int, aviso: () -> Notification): Boolean = try {
        StoreRequestAlerts(context).ensureChannel()
        val manager = context.getSystemService(NotificationManager::class.java)
        val pode = manager != null && RobotAlerts.canPost(context) && !RobotAlerts.isChannelBlocked(context, StoreRequestAlerts.CHANNEL_ID)
        if (pode) manager?.notify(conversationId, id, aviso())
        pode
    } catch (error: Exception) {
        Log.w(TAG, "aviso de conversa para olhar não saiu: ${error.javaClass.simpleName}")
        false
    }

    private fun montar(conversationId: String, id: Int, titulo: String, texto: String, aba: MainTab, destino: String, silencioso: Boolean, naTelaBloqueada: String = TITULO_PUBLICO): Notification {
        val abrir = PendingIntent.getActivity(
            context,
            id * 31 + conversationId.hashCode(),
            MainActivity.openTabIntent(context, aba, Uri.Builder().scheme("rangoemdia").authority(destino).appendPath(conversationId).build()),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val generico = versaoDaTelaBloqueada(context, StoreRequestAlerts.CHANNEL_ID, naTelaBloqueada)
        return avisoDoRango(context, StoreRequestAlerts.CHANNEL_ID, NotificationCompat.CATEGORY_MESSAGE)
            .setSmallIcon(R.drawable.ic_stat_robo)
            .setContentTitle(titulo)
            .setContentText(texto)
            .setStyle(NotificationCompat.BigTextStyle().bigText(texto))
            .setContentIntent(abrir)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(generico)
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
        /** Um por [AssuntoGrave], na ordem dele. */
        val ASSUNTO_IDS = listOf(7126, 7127, 7128, 7129, 7130, 7131)
        const val MENSAGEM_ID = 7132
        const val MENSAGEM_PUBLICA = "Um cliente mandou uma mensagem"
        fun textoDaMensagem(pedido: Int?): String = (if (pedido != null) "Pedido #$pedido. " else "") + "Leia no WhatsApp quando puder. O robô continua atendendo."
        private fun idDe(motivo: AttentionReason) = when (motivo) { AttentionReason.HUMAN -> RECADO_ID; AttentionReason.PIX_RECEIPT -> PIX_ID; else -> NOTIFICATION_ID }
        const val TITULO_PUBLICO = "Um cliente precisa da casa"

        fun tituloDoAssunto(quem: String, assunto: AssuntoGrave): String = when (assunto) {
            AssuntoGrave.ALERGIA -> "$quem falou de alergia"
            AssuntoGrave.PASSOU_MAL -> "$quem disse que passou mal"
            AssuntoGrave.CANCELAR -> "$quem quer cancelar"
            AssuntoGrave.QUEIXA -> "$quem reclamou do pedido"
            AssuntoGrave.DINHEIRO -> "$quem falou de dinheiro"
            AssuntoGrave.RECADO -> "$quem escreveu sobre o pedido"
        }

        /** [eDinheiro]: o título é de outro assunto, e a mesma mensagem fala de dinheiro. */
        fun textoDoAssunto(pedido: Int?, eDinheiro: Boolean): String = (if (pedido != null) "Pedido #$pedido. " else "") + (if (eDinheiro) "Falou também de dinheiro. " else "") + "Leia a conversa no WhatsApp: o robô está esperando você responder."

        /** [escrito]: ele disse que pagou. Senão chegou uma foto, que o robô não vê: pode ser o comprovante. */
        fun titulo(quem: String, motivo: AttentionReason, escrito: Boolean = false): String = when (motivo) {
            AttentionReason.PIX_RECEIPT -> if (escrito) "$quem avisou do Pix" else "$quem mandou uma imagem"
            AttentionReason.LOOP -> "O robô não entendeu $quem"
            AttentionReason.QUOTA -> "$quem ficou sem resposta"
            AttentionReason.HUMAN -> "$quem quis falar com a casa"
            else -> "$quem mandou algo que o robô não lê"
        }

        /** [saiu]: o pedido no Pix já está na rua ou pronto, e não há mais o que liberar. */
        fun texto(motivo: AttentionReason, pedido: Int? = null, saiu: Boolean = false, escrito: Boolean = false): String = when (motivo) {
            // Só quem voltou da espera teve o robô parado. O recado junto de outra compra não para nada.
            AttentionReason.HUMAN -> (if (pedido != null) "O último pedido é o #$pedido. " else "") + "Leia a conversa no WhatsApp: o robô " + (if (escrito) "continua atendendo." else "já voltou a atender.")
            AttentionReason.PIX_RECEIPT -> pedido?.let { " do pedido #$it" }.orEmpty().let { dele ->
                when {
                    escrito && saiu -> "Confira no banco se o Pix$dele caiu."
                    escrito -> (if (pedido != null) "Pedido #$pedido: confira" else "Confira") + " no banco se o dinheiro caiu antes de liberar."
                    saiu -> "Abra a conversa: pode ser o comprovante do Pix$dele."
                    else -> "Pode ser o comprovante do Pix$dele. Confira no banco se o dinheiro caiu antes de liberar."
                }
            }
            AttentionReason.LOOP -> "Ele parou de responder nessa conversa. Responda no WhatsApp e, quando terminar, devolva ao robô na tela Clientes."
            AttentionReason.QUOTA -> "Foram muitas mensagens seguidas, e o robô parou nessa conversa. Responda no WhatsApp e, quando terminar, devolva ao robô na tela Clientes."
            else -> "Pode ser áudio, foto ou localização. Abra a conversa no WhatsApp. O robô continua atendendo."
        }
    }
}
