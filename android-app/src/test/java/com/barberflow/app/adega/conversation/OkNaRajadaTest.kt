package com.barberflow.app.adega.conversation

import com.barberflow.app.messaging.MessagingAdapter
import com.barberflow.app.messaging.SendResult
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** So mede: o "ok" que chega junto de um pedido de mudanca, com o resumo ja lido. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class OkNaRajadaTest : RestauranteWhatsAppHarness() {
    override val dbName: String = "ok-na-rajada.db"

    private val frases = listOf(
        "sem cebola", "troca o endereço", "muda o endereço pra Rua Nova, 30", "o endereço tá errado", "só muda o endereço", "vou pagar no cartão",
        "muda pra dinheiro", "quero mais uma marmita", "tira a feijoada", "são duas", "pode ser às 19h?", "manda às 19h", "espera", "não", "vou buscar", "tem coca?", "asdf", "👍🏻 mas sem cebola",
    )

    private enum class Modo { FALHOU, INCERTO, ATRASADO, NA_FILA }

    private suspend fun mede(modo: Modo, primeira: String, segunda: String) {
        reachSummary()
        val antes = allOrders().size
        val saidas = fake.sent.size
        val ruim = object : MessagingAdapter {
            override suspend fun send(conversationId: String, body: String): SendResult =
                if (modo == Modo.INCERTO) SendResult.Failed("sem resposta") else SendResult.Unavailable("sem canal")
        }
        now += 60_000L
        when (modo) {
            Modo.FALHOU, Modo.INCERTO -> processor(adapter = ruim).process(batch(event(primeira, time = now)))
            Modo.NA_FILA -> processor(snapshotCurrent = { false }).process(batch(event(primeira, time = now)))
            Modo.ATRASADO -> processor().process(batch(event(primeira, time = now)))
        }
        val linha = db.dao().outboxForConversation(chat, 5).firstOrNull()?.state
        // ATRASADO: escrito 0,3 s depois da mudanca, antes de a resposta sair, mas so visto 20 s depois.
        val escritoEm = if (modo == Modo.ATRASADO) now - 200L else now + 20_000L
        now += 20_000L
        processor().process(batch(event(segunda, time = escritoEm)))
        val novos = allOrders()
        val criou = novos.size > antes
        val s = RoomOrderSessionStore(db).load(chat)?.state
        println("@@ $modo | $primeira + $segunda | ${if (criou) "FECHOU" else "nao fechou"} | linha=$linha obs=${novos.maxByOrNull { it.order.orderNumber }?.order?.observacao?.takeIf { criou } ?: s?.pedido?.observacao} | ${s?.step}/${s?.pedido?.parte} | " +
            fake.sent.drop(saidas).joinToString(" ## ") { it.second.replace("\n", " / ").take(200) })
        tearDown(); setUp(); seedCasaDaPraca()
    }

    @Test
    fun mede() = runBlocking<Unit> {
        seedCasaDaPraca()
        for (modo in Modo.entries) for (ok in listOf("ok", "confirmar", "1")) for (f in frases) mede(modo, f, ok)
    }
}
