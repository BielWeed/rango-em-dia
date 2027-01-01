package com.barberflow.app.messaging

import com.barberflow.app.adega.data.ProductEntity
import com.barberflow.app.data.ClientEntity
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 31/12/2026: o serviço cancelado (`onDestroy`) no meio de uma transação. O Room devolve o cancelamento na hora e a transação
 * grava depois, sozinha. A pausa de 300 ms dentro do bloco garante essa ordem, que no CI só acontecia de vez em quando.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CanceladoDuranteAGravacaoTest : OwnerNoticeHarness() {
    private val events = CopyOnWriteArrayList<String>()

    /** Cancela o escopo de fora e segura o fio da transação, para o cancelamento chegar ao chamador antes do COMMIT. */
    private fun CoroutineScope.cancelAndHold() {
        cancel()
        Thread.sleep(300)
    }

    private fun attempt(block: suspend (CoroutineScope) -> Unit) = runBlocking {
        val service = CoroutineScope(Job() + Dispatchers.IO)
        service.launch {
            try {
                db.runCommittedTransaction<Unit>({ true }, { events += "pós-commit" }) {
                    try {
                        block(service)
                    } finally {
                        events += "fim do bloco"
                    }
                }
                events += "seguiu"
            } catch (_: CancellationException) {
                events += "cancelado"
            } catch (error: Exception) {
                events += error.javaClass.simpleName
            }
        }.join()
    }

    @Test(timeout = 30_000)
    fun `cancelado no meio do bloco grava e roda o pos-commit antes de voltar`() {
        attempt { service ->
            service.cancelAndHold()
            db.dao().saveClient(ClientEntity("gravado", "Gravado", ""))
        }
        assertEquals(listOf("fim do bloco", "pós-commit", "cancelado"), events.toList())
        assertNotNull(runBlocking { db.dao().client("gravado") })
    }

    @Test(timeout = 30_000)
    fun `cancelado e desfeito nao roda o pos-commit`() {
        attempt { service ->
            db.dao().saveClient(ClientEntity("desfeito", "Desfeito", ""))
            service.cancelAndHold()
            awaitCancellation()
        }
        assertEquals(listOf("fim do bloco", "cancelado"), events.toList())
        assertNull(runBlocking { db.dao().client("desfeito") })
    }

    /** Com a conferência adiada, a chave estrangeira só falha no COMMIT, depois de o bloco terminar bem. */
    private suspend fun orphan() {
        db.openHelper.writableDatabase.execSQL("PRAGMA defer_foreign_keys = ON")
        db.catalog().upsertProduct(ProductEntity(id = "orfao", categoryId = "nao-existe", name = "Feijoada"))
    }

    // Um teste por COMMIT que falha: depois dele a conexão fica com a transação aberta e o próximo BEGIN é recusado.
    @Test(timeout = 30_000)
    fun `commit que falha sem cancelamento chega ao chamador e nao roda o pos-commit`() {
        attempt { orphan() }
        assertEquals(listOf("fim do bloco", "SQLiteConstraintException"), events.toList())
    }

    @Test(timeout = 30_000)
    fun `commit que falha com cancelamento nao roda o pos-commit`() {
        attempt { service ->
            orphan()
            service.cancelAndHold()
        }
        assertEquals(listOf("fim do bloco", "cancelado"), events.toList())
    }

    @Test(timeout = 30_000)
    fun `cliente que chama a casa avisa a dona mesmo com o servico encerrado no meio da gravacao`() {
        runBlocking {
            val service = CoroutineScope(Job() + Dispatchers.IO)
            var held = false
            // O gancho é a última coisa antes do fim do bloco: uma transação interna depois do cancelamento desfaria tudo.
            val robo = processor(antesDeGravarAvisos = {
                held = db.inTransaction()
                service.cancelAndHold()
            })
            service.launch { robo.process(batch(chat, event("pedido", "atendente"))) }.join()
            assertTrue("o cancelamento precisa cair dentro da transação, depois do pedido", held)
            // Espera a transação solta (sem o conserto ela termina depois): esta entra na fila do banco atrás dela.
            db.runCommittedTransaction<Unit>({ false }, {}) { }
            assertEquals("o pedido foi gravado", "HANDOFF", db.dao().conversation(chat)?.step)
            assertNotNull("e a casa precisa do aviso", storeRequestPosted())
        }
    }
}
