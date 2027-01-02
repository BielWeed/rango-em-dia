package com.barberflow.app.messaging

import androidx.room.RoomDatabase
import com.barberflow.app.data.AppDatabase
import java.util.concurrent.Executor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 01/01/2027: o serviço encerrado enquanto o banco cancela a confirmação de um pedido, ou pausa a conversa por excesso de
 * mensagens. O banco grava assim mesmo, e a casa precisa saber: ninguém mais volta a olhar essas linhas.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AvisoPerdidoNoEncerramentoTest : OwnerNoticeHarness() {
    private lateinit var settings: MessagingSettings
    private val servico = CoroutineScope(Job() + Dispatchers.IO)
    private val confirmacao = "reply:c1"
    private val escolha get() = event("c1", "1", clock + MINUTO)

    /** O começo do SQL em que o serviço é encerrado, ainda dentro da gravação. Vale uma vez. */
    @Volatile private var encerraNo: String? = null

    override fun prepara(builder: RoomDatabase.Builder<AppDatabase>) {
        builder.setQueryCallback(
            RoomDatabase.QueryCallback { sql, _ ->
                if (encerraNo?.let { sql.startsWith(it) } == true) {
                    encerraNo = null
                    servico.cancel()
                    // Segura a transação: o cancelamento chega a quem chamou antes do COMMIT.
                    Thread.sleep(300)
                }
            },
            Executor { it.run() },
        )
    }

    @Before fun ligaORobo() {
        settings = MessagingSettings(context).apply { operationalEnabled = true; paused = false; setListenerConnected(true) }
    }

    @After fun desligaORobo() {
        settings.setListenerConnected(false)
    }

    /** O pedido foi gravado e a confirmação ao cliente ficou na fila: a notificação mudou durante a espera do envio. */
    private suspend fun confirmacaoNaFila() {
        say(chat, *untilReview)
        var valid = true
        processor(now = { clock + MINUTO }, pacing = ReplyPacing { valid = false }, snapshotCurrent = { valid }, settings = settings)
            .process(batch(chat, escolha))
        assertEquals(1, allOrders().size)
        assertEquals("PENDING", db.dao().outboxMessage(confirmacao)?.state)
        assertTrue(settings.dismissedConfirmationWarnings.isEmpty())
    }

    private suspend fun noServicoEncerradoEm(sql: String, bloco: suspend () -> Unit) {
        encerraNo = sql
        servico.launch { bloco() }.join()
        assertNull("o encerramento precisa cair dentro da gravação", encerraNo)
        // Espera a transação solta (sem o conserto ela termina depois): esta entra na fila do banco atrás dela.
        db.runCommittedTransaction<Unit>({ false }, {}) { }
    }

    private suspend fun aCasaSoube() {
        assertEquals("CANCELLED", db.dao().outboxMessage(confirmacao)?.state)
        assertEquals("a casa precisa saber, uma vez só", 1, settings.dismissedConfirmationWarnings.size)
    }

    @Test(timeout = 60_000)
    fun `servico encerrado enquanto a confirmacao vencida e cancelada ainda avisa a casa`() = runBlocking<Unit> {
        confirmacaoNaFila()
        // A mensagem já vista só vence depois de 30 minutos.
        val depois = clock + 32 * MINUTO
        noServicoEncerradoEm(CANCELA_UMA) { processor(now = { depois }, settings = settings).process(batch(chat, escolha)) }
        aCasaSoube()
    }

    @Test(timeout = 60_000)
    fun `servico encerrado enquanto fecha a confirmacao sem saida ainda avisa a casa`() = runBlocking<Unit> {
        confirmacaoNaFila()
        noServicoEncerradoEm(CANCELA_UMA) {
            processor(now = { clock + 2 * MINUTO }, settings = settings).closeUnsentConfirmations(chat)
        }
        aCasaSoube()
    }

    @Test(timeout = 60_000)
    fun `servico encerrado enquanto pausa por excesso de mensagens ainda avisa a casa`() = runBlocking<Unit> {
        val vinculo = requireNotNull(bindings.get(chat))
        var usadas = 0
        while (settings.claimOperationalReplyOutcomeIfActive(chat, clock, vinculo.automationSince) == OperationalQuotaResult.ALLOWED) {
            usadas += 1
            check(usadas < 200) { "o limite por minuto não chegou" }
        }
        var avisos = 0
        var enviadas = 0
        noServicoEncerradoEm(CANCELA_A_FILA) {
            deliverOperationalReply(
                bindings = bindings,
                settings = settings,
                expected = vinculo,
                conversationId = chat,
                now = { clock },
                extraPermitted = { true },
                onQuotaPaused = { avisos += 1 },
                effect = {
                    enviadas += 1
                    SendResult.Sent
                },
            )
        }
        assertEquals("a conversa ficou pausada", true, bindings.get(chat)?.paused)
        assertEquals(0, enviadas)
        assertEquals("a casa precisa saber, uma vez só", 1, avisos)
    }

    /** O "1" que fecha o pedido, com o serviço encerrado durante o despacho da confirmação. */
    private suspend fun fechaOPedido(adapter: MessagingAdapter = fake, pacing: ReplyPacing = ReplyPacing.None) {
        say(chat, *untilReview)
        val antes = fake.sent.size
        val robo = processor(now = { clock + MINUTO }, adapter = adapter, pacing = pacing, settings = settings)
        servico.launch { robo.process(batch(chat, escolha)) }.join()
        assertEquals("o pedido foi gravado", 1, allOrders().size)
        assertEquals("o cliente não recebeu a confirmação", antes, fake.sent.size)
    }

    @Test(timeout = 60_000)
    fun `servico encerrado enquanto o envio da confirmacao falha ainda avisa a casa`() = runBlocking<Unit> {
        fechaOPedido(
            adapter = object : MessagingAdapter {
                override suspend fun send(conversationId: String, body: String): SendResult {
                    servico.cancel()
                    return SendResult.Failed("sem envio")
                }
            },
        )
        assertEquals("FAILED", db.dao().outboxMessage(confirmacao)?.state)
        assertEquals("a casa precisa saber, uma vez só", 1, settings.dismissedConfirmationWarnings.size)
    }

    @Test(timeout = 60_000)
    fun `servico encerrado na espera depois de a casa pausar a conversa ainda avisa a casa`() = runBlocking<Unit> {
        fechaOPedido(
            pacing = ReplyPacing {
                bindings.pause(chat, now = clock + MINUTO)
                servico.cancel()
                awaitCancellation()
            },
        )
        aCasaSoube()
    }

    @Test(timeout = 60_000)
    fun `servico encerrado na espera com a confirmacao ainda na fila nao avisa a toa`() = runBlocking<Unit> {
        fechaOPedido(
            pacing = ReplyPacing {
                servico.cancel()
                awaitCancellation()
            },
        )
        assertEquals("PENDING", db.dao().outboxMessage(confirmacao)?.state)
        assertTrue(settings.dismissedConfirmationWarnings.isEmpty())
    }

    private companion object {
        const val MINUTO = 60_000L
        const val CANCELA_UMA = "UPDATE outbox SET state='CANCELLED' WHERE id="
        const val CANCELA_A_FILA = "UPDATE outbox SET state='CANCELLED' WHERE conversationId="
    }
}
