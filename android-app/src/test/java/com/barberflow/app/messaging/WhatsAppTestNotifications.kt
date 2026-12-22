package com.barberflow.app.messaging

import android.app.Notification
import android.app.Person
import android.content.Context
import android.net.Uri

/**
 * Notificação de conversa do WhatsApp Business montada como o aparelho a entrega (MessagingStyle de plataforma,
 * dono = "Você"), para os testes passarem pelo MESMO [OperationalNotificationParser.parse] da produção.
 * Dados fictícios: telefone do atalho e nomes inventados.
 */
internal object WhatsAppTestNotifications {
    const val SHORTCUT = "553499990001@s.whatsapp.net"
    private const val PACKAGE = "com.whatsapp.w4b"
    private const val PROFILE = 7L

    /** Uma linha da conversa. [mime] != null vira anexo de verdade (mime + uri), como foto/áudio/documento. */
    data class Line(val body: String, val at: Long, val own: Boolean, val mime: String? = null)

    fun customer(body: String, at: Long) = Line(body, at, own = false)

    /** Fala do dono ("Você") ou eco do que o robô enviou: o WhatsApp devolve as duas do mesmo jeito. */
    fun own(body: String, at: Long) = Line(body, at, own = true)

    fun ownAttachment(body: String, at: Long, mime: String = "image/jpeg") = Line(body, at, own = true, mime = mime)

    fun build(context: Context, vararg lines: Line, shortcut: String = SHORTCUT): Notification {
        val self = Person.Builder().setName("Você").setKey("self").build()
        val peer = Person.Builder().setName("Cliente Teste").setKey("peer").build()
        val style = Notification.MessagingStyle(self).setGroupConversation(false)
        lines.forEach { line ->
            val message = Notification.MessagingStyle.Message(line.body, line.at, if (line.own) self else peer)
            if (line.mime != null) message.setData(line.mime, Uri.parse("content://com.whatsapp.w4b/media/${line.at}"))
            style.addMessage(message)
        }
        return Notification.Builder(context, "test")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setShortcutId(shortcut)
            .setStyle(style)
            .build()
    }

    fun parse(context: Context, vararg lines: Line, shortcut: String = SHORTCUT): OperationalBatch =
        requireNotNull(OperationalNotificationParser.parse(PACKAGE, PROFILE, build(context, *lines, shortcut = shortcut))) {
            "o parser recusou a notificação de teste"
        }
}
