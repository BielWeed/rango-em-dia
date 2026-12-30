package com.barberflow.app.adega.conversation

import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** So mostra: conversas de verdade depois do resumo, pelo caminho inteiro (nunca juntar). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ExemploDoOkTest : RestauranteWhatsAppHarness() {
    override val dbName: String = "exemplo-do-ok.db"

    @Test
    fun mostra() = runBlocking<Unit> {
        for (falas in listOf(listOf("troca o endereço", "sim"), listOf("troca o endereço", "sim", "4"), listOf("não quero mais", "sim"), listOf("sem cebola", "sim"), listOf("troca o endereço", "ok", "ok"), listOf("não quero mais", "ok", "ok"), listOf("ok", "oi", "quero uma feijoada"))) {
            seedCasaDaPraca(); reachSummary()
            println("@@T No resumo: " + falas.joinToString(" / "))
            println("@@X " + fake.sent.last().second.replace("\n", "\u00b6"))
            for (f in falas) {
                val antes = fake.sent.size
                println("@@C $f"); say(f, stepMs = 20_000L)
                fake.sent.drop(antes).forEach { println("@@R " + it.second.replace("\n", "\u00b6")) }
            }
            println("@@N pedidos=" + allOrders().size)
            tearDown(); setUp()
        }
    }
}
