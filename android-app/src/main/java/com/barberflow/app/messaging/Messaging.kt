package com.barberflow.app.messaging


data class IncomingMessage(val eventKey: String, val conversationId: String, val sender: String, val body: String, val timestamp: Long)
/** Unavailable guarantees no external effect. Use Failed/exception whenever delivery may have happened. */
sealed interface SendResult { data object Sent: SendResult; data class Unavailable(val reason: String): SendResult; data class Failed(val reason: String): SendResult }
interface MessagingAdapter { suspend fun send(conversationId: String, body: String): SendResult }

object SafeLog {
    fun redact(value: String): String = value
        .replace(Regex("(?<!\\d)\\+?\\d[\\d ()-]{7,}\\d"), "[PHONE]")
        .replace(Regex("(?i)(token|bearer|apikey)[=: ]+[^ ]+"), "$1=[REDACTED]")
}

class FakeMessagingAdapter(private val fail: Boolean = false): MessagingAdapter {
    val sent = mutableListOf<Pair<String,String>>()
    override suspend fun send(conversationId: String, body: String): SendResult = if (fail) SendResult.Failed("fake") else SendResult.Sent.also { sent += conversationId to body }
}
