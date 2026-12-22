package com.barberflow.app.messaging

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.OutboxEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class OperationalRetryMediaTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val chat = "wa:" + "a".repeat(64)
    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun retryAtFoundForPendingReplyToMediaEvent() = runBlocking {
        val event = OperationalEvent(
            eventKey = "audio-1",
            body = "🎤 Mensagem de voz",
            timestamp = 1_000L,
            own = false,
            media = true,
            mediaKind = MediaKind.AUDIO,
        )
        val batch = OperationalBatch(
            identityHash = chat,
            identitySource = OperationalIdentitySource.SHORTCUT,
            displayLabel = "Cliente",
            events = listOf(event),
        )
        db.dao().enqueue(
            OutboxEntity(
                id = "reply:${event.eventKey}",
                conversationId = chat,
                body = "Não consigo ouvir áudio.",
                deduplicationKey = "reply:${event.eventKey}",
                state = "PENDING",
                attempts = 1,
                nextAttemptAt = 5_000L,
            ),
        )

        assertEquals(5_000L, findOperationalPendingRetryAt(db, batch))
    }

    @Test
    fun mediaTheEngineIgnoresIsNotRetried() = runBlocking {
        val event = OperationalEvent(
            eventKey = "deleted-1",
            body = "🚫 Mensagem apagada",
            timestamp = 1_000L,
            own = false,
            media = true,
            mediaKind = MediaKind.DELETED,
        )
        val batch = OperationalBatch(
            identityHash = chat,
            identitySource = OperationalIdentitySource.SHORTCUT,
            displayLabel = "Cliente",
            events = listOf(event),
        )
        db.dao().enqueue(
            OutboxEntity(
                id = "reply:${event.eventKey}",
                conversationId = chat,
                body = "Resposta ignorada",
                deduplicationKey = "reply:${event.eventKey}",
                state = "PENDING",
                attempts = 1,
                nextAttemptAt = 5_000L,
            ),
        )

        assertNull(findOperationalPendingRetryAt(db, batch))
    }
}
