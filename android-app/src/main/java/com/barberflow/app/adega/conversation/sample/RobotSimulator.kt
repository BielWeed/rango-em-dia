package com.barberflow.app.adega.conversation.sample

import com.barberflow.app.adega.conversation.DefaultStoreStatusProvider
import com.barberflow.app.adega.conversation.OrderInput
import com.barberflow.app.adega.conversation.OrderStep
import com.barberflow.app.adega.conversation.OrderTurnRunner
import com.barberflow.app.messaging.MediaKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Uma bolha da conversa simulada na tela "Testar o robô". */
data class SimBubble(
    val fromClient: Boolean,
    val text: String,
)

/**
 * Simulador em memória da conversa da adega sobre [OrderTurnRunner], [InMemoryAdega] e
 * [SampleCatalog.adegaDoZe]. Nunca acessa banco Room, arquivo ou rede.
 */
class RobotSimulator(
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private class Session(
        val generation: Long,
        val conversationId: String,
        val clientId: String,
        val runner: OrderTurnRunner,
        var handoffNoteShown: Boolean = false,
    )

    private val mutex = Mutex()
    private val sessionLock = Any()
    private var generation: Long = 0L
    private var session: Session = createSession(generation)

    private val _bubbles = MutableStateFlow<List<SimBubble>>(emptyList())
    val bubbles: StateFlow<List<SimBubble>> = _bubbles.asStateFlow()

    @Volatile
    var withEmojis: Boolean = true

    suspend fun send(text: String) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        submit(
            bubbleText = cleaned,
            input = OrderInput(text = cleaned, mediaKind = MediaKind.TEXT),
        )
    }

    suspend fun sendLocation() {
        submit(
            bubbleText = LOCATION_BUBBLE_TEXT,
            input = OrderInput(text = LOCATION_BUBBLE_TEXT, mediaKind = MediaKind.LOCATION),
        )
    }

    suspend fun sendAudio() {
        submit(
            bubbleText = AUDIO_BUBBLE_TEXT,
            input = OrderInput(text = AUDIO_BUBBLE_TEXT, mediaKind = MediaKind.AUDIO),
        )
    }

    suspend fun sendPhoto() {
        submit(
            bubbleText = PHOTO_BUBBLE_TEXT,
            input = OrderInput(text = PHOTO_BUBBLE_TEXT, mediaKind = MediaKind.IMAGE),
        )
    }

    fun restart() {
        synchronized(sessionLock) {
            val nextGen = ++generation
            session = createSession(nextGen)
            _bubbles.value = emptyList()
        }
    }

    private suspend fun submit(bubbleText: String, input: OrderInput) {
        mutex.withLock {
            val currentSession = synchronized(sessionLock) { session }
            val now = clock()
            val outcome = currentSession.runner.run(
                conversationId = currentSession.conversationId,
                clientId = currentSession.clientId,
                input = input,
                now = now,
                withEmojis = withEmojis,
                timeoutMinutes = TIMEOUT_MINUTES,
            )
            synchronized(sessionLock) {
                if (currentSession.generation == generation) {
                    val added = buildList {
                        add(SimBubble(fromClient = true, text = bubbleText))
                        outcome.reply?.let { reply ->
                            add(SimBubble(fromClient = false, text = reply))
                        }
                        if (outcome.step == OrderStep.HANDOFF && !currentSession.handoffNoteShown) {
                            currentSession.handoffNoteShown = true
                            add(SimBubble(fromClient = false, text = HANDOFF_NOTE))
                        }
                    }
                    _bubbles.value = _bubbles.value + added
                }
            }
        }
    }

    private fun createSession(gen: Long): Session {
        val adega = SampleCatalog.adegaDoZe().toInMemory(nextOrderNumber = 1)
        val runner = OrderTurnRunner(
            catalog = adega,
            store = adega,
            orders = adega,
            customers = adega,
            writes = adega,
            sessions = adega,
            storeStatus = DefaultStoreStatusProvider,
        )
        return Session(
            generation = gen,
            conversationId = "sim-conv-$gen",
            clientId = "sim-client-$gen",
            runner = runner,
        )
    }

    companion object {
        const val TIMEOUT_MINUTES: Int = 30
        const val LOCATION_BUBBLE_TEXT: String = "📍 Localização"
        const val AUDIO_BUBBLE_TEXT: String = "🎤 Mensagem de voz"
        const val PHOTO_BUBBLE_TEXT: String = "📷 Foto"
        const val HANDOFF_NOTE: String =
            "(a loja assume a conversa — no WhatsApp real o robô fica em silêncio)"
    }
}
