package com.barberflow.app.ui

import androidx.compose.ui.semantics.LiveRegionMode
import com.barberflow.app.RESTORE_PREFERENCES_CLEANUP_NOTICE
import com.barberflow.app.activation.ActivationProblem
import com.barberflow.app.activation.ActivationView
import com.barberflow.app.restoreFeedback
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regras puras da faixa de aviso: tempo de permanência, liveRegion e classificação do `execute`. */
class FeedbackTest {
    @Test(timeout = 30_000) fun `feedbackAutoDismissMs dismisses SUCCESS after 4s and keeps WARNING and ERROR until dismissed`() {
        assertEquals(4_000L, feedbackAutoDismissMs(FeedbackKind.SUCCESS))
        assertNull(feedbackAutoDismissMs(FeedbackKind.WARNING))
        assertNull(feedbackAutoDismissMs(FeedbackKind.ERROR))
    }

    @Test(timeout = 30_000) fun `feedbackLiveRegion uses Polite for SUCCESS and WARNING and Assertive for ERROR`() {
        assertEquals(LiveRegionMode.Polite, feedbackLiveRegion(FeedbackKind.SUCCESS))
        assertEquals(LiveRegionMode.Polite, feedbackLiveRegion(FeedbackKind.WARNING))
        assertEquals(LiveRegionMode.Assertive, feedbackLiveRegion(FeedbackKind.ERROR))
    }

    @Test(timeout = 30_000) fun `parseFeedbackKind restores known values and falls back to SUCCESS`() {
        for (kind in FeedbackKind.entries) {
            assertEquals(kind, parseFeedbackKind(kind.name))
        }
        assertEquals(FeedbackKind.SUCCESS, parseFeedbackKind("DESCONHECIDO"))
    }

    @Test(timeout = 30_000) fun `execute shows FeedbackNotice message as WARNING`() = runBlocking {
        val busyLog = mutableListOf<Boolean>()
        val shown = mutableListOf<Pair<String, FeedbackKind>>()
        coroutineScope {
            val execute = operationalExecute(
                scope = this,
                dispatcher = Dispatchers.Unconfined,
                onBusyChange = { busyLog += it },
                onFeedback = { text, kind -> shown += text to kind },
            )
            execute { throw FeedbackNotice("x") }
        }
        assertEquals(listOf("x" to FeedbackKind.WARNING), shown)
        assertEquals(listOf(true, false), busyLog)
    }

    @Test(timeout = 30_000) fun `execute shows returned string as SUCCESS and propagates empty string to clear`() = runBlocking {
        val shown = mutableListOf<Pair<String, FeedbackKind>>()
        coroutineScope {
            val execute = operationalExecute(
                scope = this,
                dispatcher = Dispatchers.Unconfined,
                onBusyChange = {},
                onFeedback = { text, kind -> shown += text to kind },
            )
            execute { "Salvo." }
        }
        coroutineScope {
            val execute = operationalExecute(
                scope = this,
                dispatcher = Dispatchers.Unconfined,
                onBusyChange = {},
                onFeedback = { text, kind -> shown += text to kind },
            )
            execute { "" }
        }
        assertEquals(listOf("Salvo." to FeedbackKind.SUCCESS, "" to FeedbackKind.SUCCESS), shown)
    }

    @Test(timeout = 30_000) fun `execute does not turn CancellationException into feedback and resets busy`() = runBlocking {
        val busyLog = mutableListOf<Boolean>()
        val shown = mutableListOf<Pair<String, FeedbackKind>>()
        coroutineScope {
            val execute = operationalExecute(
                scope = this,
                dispatcher = Dispatchers.Unconfined,
                onBusyChange = { busyLog += it },
                onFeedback = { text, kind -> shown += text to kind },
            )
            execute { throw CancellationException("cancelled") }
        }
        assertTrue(shown.isEmpty())
        assertEquals(listOf(true, false), busyLog)
    }

    @Test(timeout = 30_000) fun `execute discards reentrant call while another action is in flight and accepts next after completion`() = runBlocking {
        val gate = CompletableDeferred<String>()
        val busyLog = mutableListOf<Boolean>()
        val shown = mutableListOf<Pair<String, FeedbackKind>>()
        var runs = 0

        coroutineScope {
            val execute = operationalExecute(
                scope = this,
                dispatcher = Dispatchers.Unconfined,
                onBusyChange = { busyLog += it },
                onFeedback = { text, kind -> shown += text to kind },
            )
            execute {
                runs++
                gate.await()
            }
            // Segunda chamada imediata (toque duplo): deve ser descartada sem rodar o bloco nem apagar o aviso.
            execute {
                runs++
                ""
            }
            // launch only starts the first block on the next turn of the event loop.
            kotlinx.coroutines.yield()
            assertEquals("segunda chamada não pode reentrar enquanto a primeira está em andamento", 1, runs)
            assertEquals(listOf(true), busyLog)

            gate.complete("Agendamento salvo.")
        }

        assertEquals(1, runs)
        assertEquals(listOf("Agendamento salvo." to FeedbackKind.SUCCESS), shown)
        assertEquals(listOf(true, false), busyLog)

        // Depois de terminar, uma nova chamada volta a ser aceita.
        coroutineScope {
            val sharedLock = AtomicBoolean(false)
            val first = operationalExecute(
                scope = this,
                dispatcher = Dispatchers.Unconfined,
                onBusyChange = {},
                onFeedback = { text, kind -> shown += text to kind },
                inFlight = sharedLock,
            )
            val second = operationalExecute(
                scope = this,
                dispatcher = Dispatchers.Unconfined,
                onBusyChange = {},
                onFeedback = { text, kind -> shown += text to kind },
                inFlight = sharedLock,
            )
            val secondGate = CompletableDeferred<String>()
            var sharedRuns = 0
            first {
                sharedRuns++
                secondGate.await()
            }
            // Simula recomposição gerando outro lambda com a mesma trava compartilhada.
            second {
                sharedRuns++
                "Duplicado."
            }
            // The launched action only starts when this coroutine yields: give it the turn first.
            repeat(10) { if (sharedRuns == 0) kotlinx.coroutines.yield() }
            assertEquals(1, sharedRuns)
            secondGate.complete("Cliente salvo.")
        }
        assertEquals(
            listOf(
                "Agendamento salvo." to FeedbackKind.SUCCESS,
                "Cliente salvo." to FeedbackKind.SUCCESS,
            ),
            shown,
        )
    }

    @Test(timeout = 30_000) fun `restore preferences cleanup notice points to Ligar o robo without obsolete copy`() {
        assertTrue(RESTORE_PREFERENCES_CLEANUP_NOTICE.contains("Ajustes › Não está respondendo?"))
        assertFalse(RESTORE_PREFERENCES_CLEANUP_NOTICE.contains("teste de mensagens", ignoreCase = true))
        assertFalse(RESTORE_PREFERENCES_CLEANUP_NOTICE.contains("Instalação › Funcionamento", ignoreCase = true))
    }

    @Test(timeout = 30_000) fun `execute keeps IllegalArgumentException and generic errors as ERROR`() = runBlocking {
        val shown = mutableListOf<Pair<String, FeedbackKind>>()
        for (failure in listOf(
            IllegalArgumentException("bad"),
            IllegalStateException("boom"),
        )) {
            coroutineScope {
                val execute = operationalExecute(
                    scope = this,
                    dispatcher = Dispatchers.Unconfined,
                    onBusyChange = {},
                    onFeedback = { text, kind -> shown += text to kind },
                )
                execute { throw failure }
            }
        }
        assertEquals(
            listOf(
                "Confira os campos: valores ou intervalo inválidos." to FeedbackKind.ERROR,
                "Não foi possível salvar. Seus dados anteriores foram preservados." to FeedbackKind.ERROR,
            ),
            shown,
        )
    }

    @Test(timeout = 30_000) fun `runInsideOverlay routes failures to overlay callback and leaves host feedback empty`() = runBlocking {
        val overlayErrors = mutableListOf<String>()

        val success = runInsideOverlay(
            onError = { overlayErrors += it },
            mainDispatcher = Dispatchers.Unconfined,
        ) {
            "Serviço salvo."
        }
        assertEquals("Serviço salvo.", success)
        assertTrue(overlayErrors.isEmpty())

        val onNotice = runInsideOverlay(
            onError = { overlayErrors += it },
            mainDispatcher = Dispatchers.Unconfined,
        ) {
            throw FeedbackNotice("Aviso interno.")
        }
        assertEquals("", onNotice)

        val onGenericError = runInsideOverlay(
            onError = { overlayErrors += it },
            mainDispatcher = Dispatchers.Unconfined,
        ) {
            throw IllegalStateException("disk full")
        }
        assertEquals("", onGenericError)

        assertEquals(
            listOf(
                "Aviso interno.",
                "Não foi possível salvar. Seus dados anteriores foram preservados.",
            ),
            overlayErrors,
        )

        var cancelled = false
        try {
            runInsideOverlay(
                onError = { overlayErrors += it },
                mainDispatcher = Dispatchers.Unconfined,
            ) {
                throw CancellationException("cancel")
            }
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue("CancellationException deve ser relançada", cancelled)
        assertEquals(2, overlayErrors.size)
    }

    /** Cancela quem pediu (o giro) com o bloco já rodando; ele termina depois, sem suspensão que perceba o cancelamento. */
    private fun giraAntesDeTerminar(resultado: String): Pair<List<Pair<String, FeedbackKind>>, List<Boolean>> = runBlocking {
        val shown = mutableListOf<Pair<String, FeedbackKind>>()
        val busyLog = mutableListOf<Boolean>()
        val comecou = CompletableDeferred<Unit>()
        val podeTerminar = CountDownLatch(1)
        val tela = Job()
        val execute = operationalExecute(
            scope = CoroutineScope(coroutineContext + tela),
            dispatcher = Dispatchers.IO,
            onBusyChange = { busyLog += it },
            onFeedback = { text, kind -> shown += text to kind },
        )
        execute {
            comecou.complete(Unit)
            check(podeTerminar.await(10, TimeUnit.SECONDS)) { "a tela não foi cancelada" }
            resultado
        }
        withTimeout(10_000L) { comecou.await() }
        tela.cancel()
        podeTerminar.countDown()
        withTimeout(10_000L) { tela.join() }
        shown to busyLog
    }

    @Test(timeout = 30_000) fun `execute still shows the result when rotation cancels the screen before the finished action returns`() {
        val (shown, busyLog) = giraAntesDeTerminar("Salvo.")
        assertEquals(listOf("Salvo." to FeedbackKind.SUCCESS), shown)
        assertEquals(listOf(true, false), busyLog)
    }

    @Test(timeout = 30_000) fun `execute stays silent on rotation when the action finished without a message`() {
        val (shown, busyLog) = giraAntesDeTerminar("")
        assertTrue(shown.isEmpty())
        assertEquals(listOf(true, false), busyLog)
    }

    /** Gira (cancela quem chamou) durante a gravação, com um filho ainda encerrando, como o `withTransaction` do Room deixa. */
    private fun resultadoAposGirar(gravar: suspend (suspend () -> String) -> String): String? = runBlocking {
        val gravando = CompletableDeferred<Unit>()
        val podeTerminar = CompletableDeferred<Unit>()
        val filhoTermina = CompletableDeferred<Unit>()
        var recebido: String? = null
        val tela = launch(Dispatchers.Default) {
            recebido = try {
                gravar {
                    CoroutineScope(currentCoroutineContext()).launch(start = CoroutineStart.UNDISPATCHED) { filhoTermina.await() }
                    gravando.complete(Unit)
                    podeTerminar.await()
                    "salvo com aviso"
                }
            } catch (notice: FeedbackNotice) {
                "recusa: ${notice.message}"
            }
        }
        withTimeout(10_000L) { gravando.await() }
        tela.cancel()
        podeTerminar.complete(Unit)
        delay(200)
        filhoTermina.complete(Unit)
        withTimeout(10_000L) { tela.join() }
        recebido
    }

    @Test(timeout = 30_000) fun `finishDespiteRotation still returns the result when the screen rotates while saving`() {
        assertNull(
            "controle: sem a ajuda o resultado se perde; se isto mudar, finishDespiteRotation pode sair",
            resultadoAposGirar { gravacao -> withContext(NonCancellable) { gravacao() } },
        )
        assertEquals("salvo com aviso", resultadoAposGirar { gravacao -> finishDespiteRotation { gravacao() } })
        assertEquals(
            "recusa: não deu",
            resultadoAposGirar { gravacao ->
                finishDespiteRotation {
                    gravacao()
                    throw FeedbackNotice("não deu")
                }
            },
        )
    }

    @Test(timeout = 30_000) fun `updateScreenAfterSave runs update while active and skips without throwing when cancelled`() = runBlocking {
        var ranActive = false
        val activeResult = withContext(Dispatchers.IO) {
            updateScreenAfterSave(mainDispatcher = Dispatchers.Default) {
                ranActive = true
            }
        }
        assertTrue(activeResult)
        assertTrue(ranActive)

        val tela = Job()
        var ranCancelled = false
        var cancelledResult: Boolean? = null
        val job = CoroutineScope(coroutineContext + tela).launch(Dispatchers.IO) {
            withContext(NonCancellable) {
                tela.cancel()
            }
            cancelledResult = updateScreenAfterSave(mainDispatcher = Dispatchers.Default) {
                ranCancelled = true
            }
        }
        withTimeout(10_000L) { job.join() }
        assertEquals(false, cancelledResult)
        assertFalse(ranCancelled)
    }

    @Test(timeout = 30_000) fun `execute with updateScreenAfterSave delivers success and FeedbackNotice after rotation`() = runBlocking {
        // 1) Texto de sucesso sobrevive ao giro quando a limpeza da tela usa updateScreenAfterSave.
        val shownSuccess = mutableListOf<Pair<String, FeedbackKind>>()
        val busySuccess = mutableListOf<Boolean>()
        val gravandoSuccess = CompletableDeferred<Unit>()
        val soltarSuccess = CountDownLatch(1)
        var limpouTelaSuccess = false
        val telaSuccess = Job()
        val executeSuccess = operationalExecute(
            scope = CoroutineScope(coroutineContext + telaSuccess),
            dispatcher = Dispatchers.IO,
            onBusyChange = { busySuccess += it },
            onFeedback = { text, kind -> shownSuccess += text to kind },
        )
        executeSuccess {
            finishDespiteRotation {
                gravandoSuccess.complete(Unit)
                check(soltarSuccess.await(10, TimeUnit.SECONDS)) { "a tela não foi cancelada" }
            }
            updateScreenAfterSave(mainDispatcher = Dispatchers.Default) {
                limpouTelaSuccess = true
            }
            "Produto salvo."
        }
        withTimeout(10_000L) { gravandoSuccess.await() }
        telaSuccess.cancel()
        soltarSuccess.countDown()
        withTimeout(10_000L) { telaSuccess.join() }
        assertFalse(limpouTelaSuccess)
        assertEquals(listOf("Produto salvo." to FeedbackKind.SUCCESS), shownSuccess)
        assertEquals(listOf(true, false), busySuccess)

        // 2) Ressalva (FeedbackNotice) lançada depois da limpeza também sobrevive ao giro.
        val shownNotice = mutableListOf<Pair<String, FeedbackKind>>()
        val busyNotice = mutableListOf<Boolean>()
        val gravandoNotice = CompletableDeferred<Unit>()
        val soltarNotice = CountDownLatch(1)
        var limpouTelaNotice = false
        val telaNotice = Job()
        val executeNotice = operationalExecute(
            scope = CoroutineScope(coroutineContext + telaNotice),
            dispatcher = Dispatchers.IO,
            onBusyChange = { busyNotice += it },
            onFeedback = { text, kind -> shownNotice += text to kind },
        )
        executeNotice {
            finishDespiteRotation {
                gravandoNotice.complete(Unit)
                check(soltarNotice.await(10, TimeUnit.SECONDS)) { "a tela não foi cancelada" }
            }
            updateScreenAfterSave(mainDispatcher = Dispatchers.Default) {
                limpouTelaNotice = true
            }
            throw FeedbackNotice("Cliente novo paga Pix antes foi desligado: sem Pix não dá para exigir.")
        }
        withTimeout(10_000L) { gravandoNotice.await() }
        telaNotice.cancel()
        soltarNotice.countDown()
        withTimeout(10_000L) { telaNotice.join() }
        assertFalse(limpouTelaNotice)
        assertEquals(
            listOf("Cliente novo paga Pix antes foi desligado: sem Pix não dá para exigir." to FeedbackKind.WARNING),
            shownNotice,
        )
        assertEquals(listOf(true, false), busyNotice)
    }

    @Test(timeout = 30_000) fun `runInsideOverlay rethrows failure to host when rotation discards overlay before delivery`() = runBlocking {
        val shown = mutableListOf<Pair<String, FeedbackKind>>()
        val overlayErrors = mutableListOf<String>()
        val gravando = CompletableDeferred<Unit>()
        val soltar = CountDownLatch(1)
        val tela = Job()
        val execute = operationalExecute(
            scope = CoroutineScope(coroutineContext + tela),
            dispatcher = Dispatchers.IO,
            onBusyChange = {},
            onFeedback = { text, kind -> shown += text to kind },
        )
        execute {
            runInsideOverlay(
                onError = { overlayErrors += it },
                mainDispatcher = Dispatchers.Default,
            ) {
                finishDespiteRotation {
                    gravando.complete(Unit)
                    check(soltar.await(10, TimeUnit.SECONDS)) { "a tela não foi cancelada" }
                    throw IllegalStateException("falha no banco")
                }
            }
        }
        withTimeout(10_000L) { gravando.await() }
        tela.cancel()
        soltar.countDown()
        withTimeout(10_000L) { tela.join() }

        assertTrue("folha descartada não deve receber erro", overlayErrors.isEmpty())
        assertEquals(
            listOf("Não foi possível salvar. Seus dados anteriores foram preservados." to FeedbackKind.ERROR),
            shown,
        )
    }

    @Test(timeout = 30_000) fun `runInsideOverlay rethrows FeedbackNotice and Exception without invoking onError when isActive is false`() = runBlocking {
        val shown = mutableListOf<Pair<String, FeedbackKind>>()
        val overlayErrors = mutableListOf<String>()

        coroutineScope {
            val execute = operationalExecute(
                scope = this,
                dispatcher = Dispatchers.Unconfined,
                onBusyChange = {},
                onFeedback = { text, kind -> shown += text to kind },
            )
            execute {
                runInsideOverlay(
                    onError = { overlayErrors += it },
                    mainDispatcher = Dispatchers.Unconfined,
                    isActive = { false },
                ) {
                    throw FeedbackNotice("Este cliente foi apagado.")
                }
            }
        }
        coroutineScope {
            val execute = operationalExecute(
                scope = this,
                dispatcher = Dispatchers.Unconfined,
                onBusyChange = {},
                onFeedback = { text, kind -> shown += text to kind },
            )
            execute {
                runInsideOverlay(
                    onError = { overlayErrors += it },
                    mainDispatcher = Dispatchers.Unconfined,
                    isActive = { false },
                ) {
                    throw IllegalStateException("falha de disco")
                }
            }
        }

        assertTrue("folha desmontada não pode receber o erro", overlayErrors.isEmpty())
        assertEquals(
            listOf(
                "Este cliente foi apagado." to FeedbackKind.WARNING,
                "Não foi possível salvar. Seus dados anteriores foram preservados." to FeedbackKind.ERROR,
            ),
            shown,
        )
    }

    @Test(timeout = 30_000) fun `updateScreenAfterSave returns false without running update when isActive is false`() = runBlocking {
        var ran = false
        val updated = withContext(Dispatchers.IO) {
            updateScreenAfterSave(
                mainDispatcher = Dispatchers.Default,
                isActive = { false },
            ) {
                ran = true
            }
        }
        assertFalse(updated)
        assertFalse(ran)
    }

    @Test(timeout = 30_000) fun `after restoring on a device without activation the message says what to do before turning on`() {
        fun vista(problem: ActivationProblem?, activated: Boolean = false, doubt: Boolean = false) =
            ActivationView(true, "ABCD", activated, problem, expiredByUnconfirmedClock = doubt)
        val base = "Dados restaurados."
        assertEquals("$base Ative este aparelho antes de ligar o robô.", restoreFeedback(base, vista(null)))
        assertEquals(base, restoreFeedback(base, vista(null, activated = true)))
        assertEquals(base, restoreFeedback(base, null))
        assertEquals(
            "$base Plano pago acabou. Fale com a gente para continuar.",
            restoreFeedback(base, vista(ActivationProblem.PAID_EXPIRED)),
        )
        assertEquals(
            "$base Confira a data do celular. Se a data estiver certa, fale com a gente para continuar.",
            restoreFeedback(base, vista(ActivationProblem.TRIAL_EXPIRED, doubt = true)),
        )
    }

    @Test(timeout = 30_000)
    fun `restored pix key is named so the owner can check it`() {
        assertEquals("A chave Pix voltou a ser 34 99999-0000. Confira em Ajustes, Formas de pagamento, se ainda é a sua.", com.barberflow.app.avisoDaChaveRestaurada("+5534999990000"))
        for (semChave in listOf(null, "", " ")) assertEquals(null, com.barberflow.app.avisoDaChaveRestaurada(semChave))
    }
}
