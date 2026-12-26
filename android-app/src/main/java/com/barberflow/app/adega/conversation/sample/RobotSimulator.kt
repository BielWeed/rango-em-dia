package com.barberflow.app.adega.conversation.sample

import com.barberflow.app.adega.conversation.DefaultStoreStatusProvider
import com.barberflow.app.adega.conversation.OrderInput
import com.barberflow.app.adega.conversation.OrderStep
import com.barberflow.app.adega.conversation.OrderTurnRunner
import com.barberflow.app.adega.data.CasaParaTestar
import com.barberflow.app.conversation.HumanWaiting
import com.barberflow.app.messaging.MediaKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant

/** Uma bolha da conversa simulada na tela "Testar o robô". */
data class SimBubble(
    val fromClient: Boolean,
    val text: String,
)

/**
 * A conversa de teste do restaurante, em memória, com a fotografia da casa ([casa]) ou com um dos 15 modelos
 * de exemplo ([SampleRestaurante]). Nunca acessa banco Room, arquivo ou rede.
 */
class RobotSimulator(
    private val clock: () -> Long = System::currentTimeMillis,
    modeloId: String = "marmita",
    private val casa: CasaParaTestar? = null,
) {
    var modeloId: String = modeloId
        private set

    private class Session(
        val generation: Long,
        val conversationId: String,
        var clientId: String,
        val memoria: InMemoryAdega,
        val runner: OrderTurnRunner,
        var handoffNoteShown: Boolean = false,
        var avisouFechada: Boolean = false,
    )

    private val mutex = Mutex()
    private val sessionLock = Any()
    private var generation: Long = 0L
    private var session: Session = createSession(generation)

    private val _bubbles = MutableStateFlow<List<SimBubble>>(emptyList())
    val bubbles: StateFlow<List<SimBubble>> = _bubbles.asStateFlow()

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

    /** Troca o cardápio de exemplo e recomeça a conversa. Não faz nada no modo casa. */
    fun trocarModelo(id: String) {
        if (casa != null) return
        synchronized(sessionLock) { modeloId = SampleRestaurante.modelo(id).id }
        restart()
    }

    fun restart() {
        synchronized(sessionLock) {
            val nextGen = ++generation
            session = createSession(nextGen)
            _bubbles.value = emptyList()
        }
    }

    private fun agoraDoTeste(): Long {
        val real = clock()
        return casa?.horaNoTeste(Instant.ofEpochMilli(real))?.toEpochMilli() ?: real
    }

    private suspend fun submit(bubbleText: String, input: OrderInput) {
        mutex.withLock {
            val currentSession = synchronized(sessionLock) { session }
            val now = agoraDoTeste()
            // Como no WhatsApp de verdade: quem apagou os dados volta como cliente novo.
            if (currentSession.memoria.profile(currentSession.clientId)?.anonymizedAt != null) currentSession.clientId += "n"
            // Como no WhatsApp de verdade: o 0 devolve ao robô a conversa que estava com a casa.
            if (input.mediaKind == MediaKind.TEXT && HumanWaiting.isReturnCommand(input.text) && currentSession.runner.resume(currentSession.conversationId, now)) {
                currentSession.handoffNoteShown = false
            }
            val outcome = currentSession.runner.run(
                conversationId = currentSession.conversationId,
                clientId = currentSession.clientId,
                input = input,
                now = now,
                withEmojis = casa?.comEmojis ?: true,
                timeoutMinutes = TIMEOUT_MINUTES,
                // Como no WhatsApp de verdade: o aviso de casa fechada sai uma vez por hora, não a cada mensagem.
                closedNoticeDelivered = currentSession.avisouFechada,
            )
            if (outcome.closedNoticeIssued) currentSession.avisouFechada = true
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
        val memoria = if (casa != null) {
            InMemoryAdega(zone = casa.fuso, clock = ::agoraDoTeste, settings = casa.ajustes)
        } else {
            InMemoryAdega(zone = SampleRestaurante.FUSO, clock = ::agoraDoTeste, settings = SampleRestaurante.AJUSTES)
        }
        val restaurante = if (casa != null) {
            // `now` já vem ajustado pelo relógio do teste; usa `lojaNaHora` para não deslocar duas vezes.
            LojaDeExemplo(memoria, casa::lojaNaHora)
        } else {
            LojaDeExemplo(SampleRestaurante.cardapio(modeloId), memoria)
        }
        val runner = OrderTurnRunner(
            catalog = memoria,
            store = memoria,
            orders = memoria,
            customers = ClienteConhecido(memoria),
            writes = memoria,
            sessions = memoria,
            storeStatus = DefaultStoreStatusProvider,
            restaurante = restaurante,
        )
        return Session(
            generation = gen,
            conversationId = "sim-conv-$gen",
            clientId = "sim-client-$gen",
            memoria = memoria,
            runner = runner,
        )
    }

    companion object {
        const val TIMEOUT_MINUTES: Int = 120
        const val LOCATION_BUBBLE_TEXT: String = "📍 Localização"
        const val AUDIO_BUBBLE_TEXT: String = "🎤 Mensagem de voz"
        const val PHOTO_BUBBLE_TEXT: String = "📷 Foto"
        const val HANDOFF_NOTE: String =
            "(a casa assume a conversa: no WhatsApp de verdade o robô fica em silêncio)"
    }
}
