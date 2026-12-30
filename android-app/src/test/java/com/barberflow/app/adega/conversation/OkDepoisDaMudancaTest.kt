package com.barberflow.app.adega.conversation

import com.barberflow.app.cardapio.Parte
import com.barberflow.app.cardapio.TextosDaCasa
import com.barberflow.app.messaging.MessagingAdapter
import com.barberflow.app.messaging.OwnerNotice
import com.barberflow.app.messaging.SendResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Quem pediu uma mudança depois do resumo não pode ver o pedido fechar sem ela por causa de um "ok". */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class OkDepoisDaMudancaTest : RestauranteWhatsAppHarness() {
    override val dbName: String = "ok-depois-da-mudanca.db"

    private val naoFeitas = listOf("troca o endereço", "vou pagar no cartão", "quero mais uma marmita", "manda às 19h", "tem coca?",
        "não quero mais", "acho que vou cancelar tudo", "desisti, vou comer fora", "pago sexta", "aceita vale-refeição?")

    private suspend fun deNovo() {
        tearDown(); setUp(); seedCasaDaPraca(); reachSummary()
    }

    private suspend fun pedidos() = allOrders().size

    @Test
    fun okNaMesmaLevaDaMudancaNaoFecha() = runBlocking<Unit> {
        for (ok in listOf("ok", "confirmar", "1")) for (f in naoFeitas + "sem cebola") {
            deNovo(); baloes(f, ok)
            assertEquals("$f + $ok", 0, pedidos()); assertEquals(Parte.RESUMO, pedido().parte)
        }
    }

    @Test
    fun okDepoisDeMandeQuatroNaoFechaSemAMudanca() = runBlocking<Unit> {
        for (ok in listOf("ok", "sim", "beleza", "certo")) for (f in naoFeitas) {
            deNovo(); assertEquals(SendResult.Sent, say(f)); say(ok, stepMs = 20_000L)
            assertEquals("$f + $ok", 0, pedidos())
            assertTrue(fake.sent.last().second, TextosDaCasa.VALE_O_RESUMO in fake.sent.last().second)
            // Lido que vale o que está escrito, o segundo "ok" é escolha dele.
            say(ok, stepMs = 20_000L); assertEquals("$f + $ok + $ok", 1, pedidos())
        }
    }

    /** Cumprimentar ou agradecer no meio não apaga a mudança que falta. */
    @Test
    fun cumprimentoNoMeioNaoFechaSemAMudanca() = runBlocking<Unit> {
        for (meio in listOf("opa", "tá aí?", "valeu", "tchau")) for (f in naoFeitas) {
            deNovo(); say(f); say(meio, stepMs = 20_000L); say("ok", stepMs = 20_000L)
            assertEquals("$f + $meio + ok", 0, pedidos())
        }
    }

    @Test
    fun cancelarAntesDeOAvisoSairNaoLevaOAviso() = runBlocking<Unit> {
        deNovo(); say("troca o endereço"); now += 20_000L
        val semCanal = object : MessagingAdapter { override suspend fun send(conversationId: String, body: String): SendResult = SendResult.Unavailable("sem canal") }
        processor(adapter = semCanal).process(batch(event("ok", time = now)))
        val linha = db.dao().outboxForConversation(chat, 1).single()
        assertEquals("PENDING", linha.state); assertTrue(linha.body, TextosDaCasa.VALE_O_RESUMO in linha.body)
        say("cancelar")
        assertEquals(0, pedidos()); assertFalse(fake.sent.last().second, TextosDaCasa.VALE_O_RESUMO in fake.sent.last().second)
    }

    @Test
    fun umEConfirmarContinuamFechando() = runBlocking<Unit> {
        for (ok in listOf("1", "confirmar")) {
            deNovo(); say("troca o endereço"); say(ok, stepMs = 20_000L); assertEquals(ok, 1, pedidos())
        }
        deNovo(); say("ok", stepMs = 20_000L); assertEquals(1, pedidos())
    }

    @Test
    fun recadoGuardadoFechaComEle() = runBlocking<Unit> {
        deNovo(); say("sem cebola"); say("ok", stepMs = 20_000L)
        assertEquals("sem cebola", allOrders().single().order.observacao)
        // O número é da frase dele, e não um passo que falta.
        deNovo(); say("por favor mande 2 garfos"); say("ok", stepMs = 20_000L)
        assertEquals("por favor mande 2 garfos", allOrders().single().order.observacao)
    }

    @Test
    fun mudancaDepoisDoOkAvisaACasa() = runBlocking<Unit> {
        deNovo(); avisos.clear(); baloes("ok"); assertEquals(1, pedidos()); assertTrue(avisos.none { it is OwnerNotice.StoreRequested })
        deNovo(); avisos.clear(); baloes("ok", "troca o endereço"); assertEquals(1, pedidos()); assertTrue(avisos.any { it is OwnerNotice.StoreRequested })
    }

    @Test
    fun perguntaRespondidaNaoAtrapalhaOSim() = runBlocking<Unit> {
        deNovo(); say("aceita cartão?"); say("sim", stepMs = 20_000L); assertEquals(1, pedidos())
    }

    @Test
    fun respostaQueNaoSaiuNaoFecha() = runBlocking<Unit> {
        for (saida in listOf(SendResult.Unavailable("sem canal"), SendResult.Failed("sem resposta"))) for (ok in listOf("ok", "1", "confirmar")) for (f in naoFeitas + "sem cebola") {
            deNovo(); now += 60_000L
            val ruim = object : MessagingAdapter { override suspend fun send(conversationId: String, body: String): SendResult = saida }
            processor(adapter = ruim).process(batch(event(f, time = now)))
            now += 20_000L; processor().process(batch(event(ok, time = now)))
            assertEquals("$saida: $f + $ok", 0, pedidos())
        }
    }

    @Test
    fun confirmacaoEscritaAntesDaRespostaNaoFecha() = runBlocking<Unit> {
        for (ok in listOf("ok", "1", "confirmar")) for (f in naoFeitas + "sem cebola") {
            deNovo(); now += 60_000L
            processor().process(batch(event(f, time = now)))
            val escrito = now - 200L
            now += 20_000L; processor().process(batch(event(ok, time = escrito)))
            assertEquals("$f + $ok", 0, pedidos())
        }
    }
}
