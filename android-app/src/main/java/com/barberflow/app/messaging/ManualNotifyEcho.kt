package com.barberflow.app.messaging

import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.OutboxEntity
import java.util.UUID

/**
 * Registers an outbound text that the owner is about to send manually (e.g. "Avisar cliente"),
 * so when WhatsApp Business echoes it back as an own notification event, [OperationalMessageProcessor]
 * recognizes it as an expected echo instead of pausing the robot.
 */
object ManualNotifyEcho {
    const val STATE = "MANUAL_NOTIFY"
    const val KEY_PREFIX = "manual:"

    /** O recado de pedido cancelado: a casa disse o que tinha a dizer e o robô continua ([OperationalMessageProcessor]). */
    private const val REFUSAL_PREFIX = "${KEY_PREFIX}recusa:"

    private val CONVERSATION_ID_REGEX = Regex("wa:[0-9a-f]{64}")
    private const val MAX_BODY_LENGTH = 4096

    suspend fun record(
        db: AppDatabase,
        conversationId: String,
        body: String,
        now: Long = System.currentTimeMillis(),
        refusal: Boolean = false,
    ): String {
        require(conversationId.matches(CONVERSATION_ID_REGEX)) { "Invalid conversation id" }
        require(body.isNotBlank() && body.length <= MAX_BODY_LENGTH) { "Invalid manual notify body" }
        val id = "${if (refusal) REFUSAL_PREFIX else KEY_PREFIX}${UUID.randomUUID()}"
        val inserted = db.dao().enqueue(OutboxEntity(id, conversationId, body, id, state = STATE, createdAt = now))
        check(inserted != -1L) { "Failed to record manual notify echo" }
        return id
    }

    fun isRefusal(row: OutboxEntity): Boolean = row.state == STATE && row.deduplicationKey.startsWith(REFUSAL_PREFIX)
}
