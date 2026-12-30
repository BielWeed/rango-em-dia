package com.barberflow.app.adega.conversation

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

    private suspend fun mede(rotulo: String, primeira: String, segunda: String, junto: Boolean, espera: Long = 400L) {
        reachSummary()
        val antes = allOrders().size
        val saidas = fake.sent.size
        avisos.clear()
        if (junto) baloes(primeira, segunda) else { say(primeira); say(segunda, stepMs = espera) }
        val novos = allOrders().drop(0)
        val criou = novos.size > antes
        val o = novos.maxByOrNull { it.order.orderNumber }?.order?.takeIf { criou }
        val s = RoomOrderSessionStore(db).load(chat)?.state
        println("@@ $rotulo | $primeira + $segunda | ${if (criou) "FECHOU" else "nao fechou"} | obs=${o?.observacao ?: s?.pedido?.observacao} | passo=${s?.step}/${s?.pedido?.parte} esperaCasa=${com.barberflow.app.messaging.isWaitingForStoreNow(db, chat)} avisos=${avisos.map { it.toString().replace("\n", " ").take(160) }} | " +
            fake.sent.drop(saidas).joinToString(" ## ") { it.second.replace("\n", " / ").take(230) })
        tearDown(); setUp(); seedCasaDaPraca()
    }

    @Test
    fun comCalma() = runBlocking<Unit> {
        seedCasaDaPraca()
        for (ok in listOf("ok", "sim", "1", "beleza")) for (f in frases) mede("CALMA", f, ok, junto = false, espera = 20_000L)
    }

    @Test
    fun aoContrario() = runBlocking<Unit> {
        seedCasaDaPraca()
        for (ok in listOf("ok", "1")) for (f in frases) mede("OK-MUDA junto", ok, f, junto = true)
    }
}
