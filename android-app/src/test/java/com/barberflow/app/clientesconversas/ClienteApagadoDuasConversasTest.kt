package com.barberflow.app.clientesconversas

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.data.RoomCustomerRepository
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.messaging.ConversationBindings
import com.barberflow.app.messaging.FakeMessagingAdapter
import com.barberflow.app.messaging.OperationalBatch
import com.barberflow.app.messaging.OperationalEvent
import com.barberflow.app.messaging.OperationalIdentitySource
import com.barberflow.app.messaging.OperationalMessageProcessor
import com.barberflow.app.messaging.ReturnToRobotResult
import com.barberflow.app.messaging.adegaRoomEngine
import com.barberflow.app.messaging.seedAdegaCatalog
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId

/**
 * O cliente apagado (LGPD) continua apontado pelas conversas que tinha. Ele não é dono de nenhuma: duas conversas dele não são
 * "2 conversas neste cliente", e cada uma recomeça com o seu cadastro novo. Elenco inventado.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ClienteApagadoDuasConversasTest {
    private val zone = ZoneId.of("America/Sao_Paulo")
    private val agora = Instant.parse("2026-09-16T12:00:00Z").toEpochMilli()
    private val pessoal = "wa:" + "a".repeat(64)
    private val trabalho = "wa:" + "b".repeat(64)
    private val nomes = mapOf(pessoal to "Diego Costa", trabalho to "Diego Trabalho")

    private lateinit var db: AppDatabase
    private lateinit var bindings: ConversationBindings
    private val enviado = FakeMessagingAdapter()
    private var chaves = 0

    @Before fun setUp() = runBlocking<Unit> {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java).build()
        bindings = ConversationBindings(db)
        db.dao().saveSettings(BotSettingsEntity(paused = true))
        seedAdegaCatalog(db)
        db.dao().saveClient(
            ClientEntity("c-diego", "Diego Costa", "(34) 99654-7788", nameConfirmed = true, age18ConfirmedAt = 1L, lgpdNoticeShownAt = 1L),
        )
        for ((chat, nome) in nomes) {
            bindings.observe(chat, nome, agora - 60_000L)
            db.dao().saveMessagingBinding(bindings.get(chat)!!.copy(clientId = "c-diego"))
        }
    }

    @After fun tearDown() = db.close()

    private fun apagar() = runBlocking<Unit> { RoomCustomerRepository(db).eraseClient("c-diego", agora - 30_000L) }

    private fun escreve(chat: String, texto: String, quando: Long) = runBlocking {
        OperationalMessageProcessor(db, enviado, { true }, now = { quando }, conversationEngine = adegaRoomEngine())
            .process(OperationalBatch(chat, OperationalIdentitySource.SHORTCUT, nomes.getValue(chat), listOf(OperationalEvent("e-${++chaves}", texto, quando, false))))
    }

    private fun conversaDe(chat: String) = runBlocking { db.dao().messagingBinding(chat)!! }

    private fun passo(chat: String) = runBlocking { db.dao().conversation(chat)?.step }

    /** A próxima mensagem de cada uma: resposta, cadastro próprio e novo, nome (com o aviso) e idade perguntados de novo. */
    private fun asDuasRecomecam() {
        for (chat in nomes.keys) {
            val antes = enviado.sent.count { it.first == chat }
            escreve(chat, "oi", agora)
            assertTrue("$chat sem resposta", enviado.sent.count { it.first == chat } > antes)
            assertFalse("$chat pausada", conversaDe(chat).paused)
            assertEquals("ASK_NAME", passo(chat))
        }
        val donos = nomes.keys.map { conversaDe(it).clientId!! }
        assertEquals("um cadastro para cada conversa", 2, donos.toSet().size)
        for (dono in donos) {
            assertNotEquals("c-diego", dono)
            val novo = runBlocking { db.dao().client(dono)!! }
            assertFalse(novo.nameConfirmed)
            assertNull(novo.age18ConfirmedAt)
            assertTrue("o aviso LGPD sai de novo", novo.lgpdNoticeShownAt != null)
        }
        for (chat in nomes.keys) {
            escreve(chat, "Diego", agora + 1_000L)
            assertEquals("ASK_AGE_18", passo(chat))
        }
    }

    private fun modelo() = runBlocking {
        montarClientes(db.clientesDao().allClients(), db.clientesDao().allMessagingBindings(), db.dao().conversations().first(), agora, zone)
    }

    private fun folha(linha: ClienteLinhaModelo) = runBlocking {
        montarDetalhe(linha, db.clientesDao().allClients(), db.clientesDao().allMessagingBindings(), db.dao().conversations().first(), agora, zone, RoboAgora.RESPONDE)
    }

    private fun semDuasConversasNaTela() {
        val modelo = modelo()
        for (linha in modelo.queEscreveram) {
            assertNotEquals(ConversaEstado.DuasConversas, linha.estado)
            assertFalse("folha: ${folha(linha)}", folha(linha).toString().contains(ClientesTextos.DUAS_CONVERSAS))
        }
        assertEquals("as duas aparecem", 2, modelo.queEscreveram.size)
        assertEquals("nenhuma parada", 0, modelo.comVoce)
    }

    @Test fun `both conversations of an erased client get their own record and are answered`() {
        apagar()
        asDuasRecomecam()
    }

    @Test fun `the screen never says two conversations for an erased client`() {
        apagar()
        semDuasConversasNaTela()
    }

    @Test fun `unblocking the second conversation of an erased client does not mute either`() {
        runBlocking { assertTrue(bindings.block(trabalho)) }
        apagar()
        runBlocking { assertTrue(bindings.unblock(trabalho, agora - 10_000L)) }
        asDuasRecomecam()
    }

    @Test fun `undoing the block after unblocking the other conversation does not mute either`() {
        runBlocking { assertTrue(bindings.block(trabalho)) }
        apagar()
        val acoes = ClientesAcoes(db)
        val foto = runBlocking { acoes.bloquearComFotos(listOf(pessoal)) }.single()
        runBlocking {
            assertTrue(bindings.unblock(trabalho, agora - 10_000L))
            assertTrue(acoes.desfazerBloqueio(foto, agora - 5_000L))
        }
        asDuasRecomecam()
    }

    @Test fun `a conversation already paused for good by this defect can be handed back to the robot`() {
        apagar()
        runBlocking { for (chat in nomes.keys) bindings.pause(chat, now = 0L) }
        val linhas = modelo().queEscreveram
        assertEquals(2, linhas.size)
        val botoes = linhas.map { it.conversationIds.single() to folha(it).devolverConversaId }
        runBlocking {
            for (chat in nomes.keys) assertEquals(ReturnToRobotResult.RETURNED, bindings.returnToRobot(chat, now = agora - 1_000L))
        }
        for ((chat, botao) in botoes) assertEquals("a folha oferece Devolver ao robô", chat, botao)
        asDuasRecomecam()
    }

    @Test fun `control - a client that was not erased still pauses both conversations`() {
        for (chat in nomes.keys) {
            escreve(chat, "oi", agora)
            assertTrue(conversaDe(chat).paused)
            assertEquals(0L, conversaDe(chat).pausedAt)
            assertEquals("c-diego", conversaDe(chat).clientId)
        }
        assertTrue(enviado.sent.isEmpty())
        val linha = modelo().linhas.single()
        assertEquals(ConversaEstado.DuasConversas, linha.estado)
        assertNull(folha(linha).devolverConversaId)
        runBlocking {
            for (chat in nomes.keys) assertEquals(ReturnToRobotResult.CLIENT_LINKED_ELSEWHERE, bindings.returnToRobot(chat, now = agora))
        }
    }
}
