package com.barberflow.app.messaging

import com.barberflow.app.adega.data.RoomStoreRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicLong

/**
 * Celular com a hora adiantada e depois corrigida: nenhuma marca gravada "no futuro" pode calar a conversa.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ClockCorrectionTest : OwnerNoticeHarness() {
    private val hour = 3_600_000L
    private val minute = 60_000L
    private val ahead: Long get() = clock + 2 * hour

    private suspend fun binding(): ConversationBinding = requireNotNull(db.dao().messagingBinding(chat))

    private suspend fun stamp(change: (ConversationBinding) -> ConversationBinding) {
        db.dao().saveMessagingBinding(change(binding()))
    }

    @Test fun `marks from a clock that was ahead do not mute the chat after the fix`() = runBlocking<Unit> {
        stamp { it.copy(automationSince = ahead, lastProcessedAt = ahead, lastSeenAt = ahead) }

        say(chat, "Oi")

        assertTrue("a geração volta para o passado", binding().automationSince < clock)
        assertEquals(clock + 1_000L, binding().lastProcessedAt)
    }

    @Test fun `a pause stamped ahead counts from the first message after the fix instead of expiring at once`() = runBlocking<Unit> {
        assertTrue(bindings.pause(chat, now = ahead))
        val first = clock + 1_000L

        assertEquals(null, processor(now = { first }).process(batch(chat, event("p1", "Oi", time = first))))

        assertTrue("a pausa não vence na hora", binding().paused)
        assertEquals(first, binding().pausedAt)

        val later = first + hour + minute
        assertEquals(SendResult.Sent, processor(now = { later }).process(batch(chat, event("p2", "boa noite", time = later))))
    }

    @Test fun `owner speech in a dismissed notification still pauses a chat marked in the future`() = runBlocking<Unit> {
        stamp { it.copy(automationSince = ahead) }
        val spoke = clock - 20 * minute

        processor(now = { clock + minute }, snapshotCurrent = { false })
            .process(batch(chat, event("own-1", "Já te respondo por aqui", time = spoke, own = true)))

        assertTrue(binding().paused)
        assertEquals(spoke, binding().pausedAt)
    }

    @Test fun `owner speech from twenty minutes ago still holds the robot on the batch that fixes the clock`() = runBlocking<Unit> {
        stamp { it.copy(automationSince = ahead) }
        val spoke = clock - 20 * minute

        processor().process(
            batch(chat, event("own-2", "Já te respondo por aqui", time = spoke, own = true), event("c2", "Oi", time = clock)),
        )

        assertTrue("o robô não passa por cima da dona", fake.sent.isEmpty())
        assertTrue(binding().paused)
        assertEquals(spoke, binding().pausedAt)
    }

    @Test fun `a chat last seen in the future is observed again`() = runBlocking<Unit> {
        stamp { it.copy(lastSeenAt = ahead) }

        bindings.observe(chat, "Lucas Teste Silva", clock)

        assertEquals("Lucas Teste Silva", binding().displayLabel)
        assertEquals(clock, binding().lastSeenAt)
    }

    @Test fun `control - a label read a few minutes late is still ignored`() = runBlocking<Unit> {
        stamp { it.copy(lastSeenAt = clock + 5 * minute) }

        bindings.observe(chat, "Lucas Teste Silva", clock)

        assertEquals("Lucas Teste", binding().displayLabel)
    }

    @Test fun `a limit over a pause stamped ahead restarts the hour from now`() = runBlocking<Unit> {
        assertTrue(bindings.pause(chat, now = ahead))

        assertTrue(bindings.pause(chat, needsAttention = true, now = clock))

        assertEquals(clock, binding().pausedAt)
    }

    @Test fun `a blind window written ahead is cleared instead of waking up later`() {
        val state = RobotWatchState(context, now = { clock })
        state.recordAlive(ahead - 30 * minute, force = true)
        state.connectHeartbeat(at = ahead)

        assertTrue(state.clearBlindWindowIfExpired(clock))

        assertEquals(0L to 0L, state.activeBlindWindow(ahead + 10 * minute))
    }

    @Test fun `owner speech remembered from a clock ahead does not travel to the next notification`() = runBlocking<Unit> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val fakeClock = AtomicLong(ahead)
        val works = Channel<QueuedOperationalWork>(Channel.UNLIMITED)
        val dispatcher = OperationalEventDispatcher(
            scope = scope,
            now = { fakeClock.get() },
            processAttempt = { work ->
                works.send(work)
                null
            },
        )
        try {
            dispatcher.enqueue(batch(chat, event("own-ahead", "Já vou", time = ahead, own = true)), "k1")
            withTimeout(5_000) { works.receive() }

            fakeClock.set(clock)
            dispatcher.enqueue(batch(chat, event("c1", "oi", time = clock)), "k2")

            assertEquals(emptyList<OperationalEvent>(), withTimeout(5_000) { works.receive() }.carriedOwnEvents)
        } finally {
            dispatcher.close()
            scope.cancel()
        }
    }

    @Test fun `the closed store notice goes out again after the clock is fixed`() = runBlocking<Unit> {
        RoomStoreRepository(db).setOpen(false)
        val early = ahead
        assertEquals(SendResult.Sent, processor(now = { early }).process(batch(chat, event("f1", "Oi", time = early))))
        // Só a janela do aviso fica no futuro; as marcas do vínculo têm os testes acima.
        stamp { it.copy(lastSeenAt = 0L, automationSince = 0L, lastProcessedAt = 0L) }

        assertEquals(SendResult.Sent, processor().process(batch(chat, event("f2", "boa noite", time = clock))))

        assertEquals(2, fake.sent.size)
        assertTrue(fake.sent.last().second, fake.sent.last().second.contains("fechados"))
    }
}
