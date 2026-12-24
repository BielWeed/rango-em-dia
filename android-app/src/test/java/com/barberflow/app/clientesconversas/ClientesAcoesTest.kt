package com.barberflow.app.clientesconversas

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.contatos.isContactPreBlock
import com.barberflow.app.contatos.juntoEventKey
import com.barberflow.app.contatos.marcadoEventKey
import com.barberflow.app.contatos.preBlockId
import com.barberflow.app.contatos.soltaEventKey
import com.barberflow.app.contatos.variosEventKey
import com.barberflow.app.conversation.ConversationMenuEntity
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.ConversationSessionEntity
import com.barberflow.app.data.InboundEventEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.data.OutboxEntity
import com.barberflow.app.testOrderEntity
import com.barberflow.app.messaging.ConversationBindings
import com.barberflow.app.messaging.ConversationDisplayState
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.messaging.conversationDisplayState
import com.barberflow.app.messaging.pauseExpired
import com.barberflow.app.messaging.recordUnsentConfirmationWarning
import com.barberflow.app.messaging.sharedClientIds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * As ações de dados da tela Clientes: desfazer bloqueio, remover cliente, bloquear antes de escrever e religar.
 * Elenco inventado do desenho. Agora são 09:10 de 20/12/2026 em São Paulo. "Remover" só vale para quem tem ZERO pedidos, de qualquer
 * estado (a Adega não tem horário marcado: o que impede é a linha em `orders`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ClientesAcoesTest {
    private lateinit var db: AppDatabase
    private lateinit var bindings: ConversationBindings
    private lateinit var acoes: ClientesAcoes
    private val saiuDaEspera = mutableListOf<String>()
    private val zone: ZoneId = ZoneId.of("America/Sao_Paulo")

    private fun at(hhmm: String, day: String = "2026-12-20"): Long =
        LocalDateTime.parse("${day}T$hhmm:00").atZone(zone).toInstant().toEpochMilli()

    private val now = at("09:10")
    private val brunoId = "wa:" + "1".repeat(64)
    private val felipeId = "wa:" + "2".repeat(64)
    private val gustavoId = "wa:" + "3".repeat(64)
    private val outraId = "wa:" + "4".repeat(64)

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java).build()
        bindings = ConversationBindings(db)
        acoes = ClientesAcoes(db, onLeftWaiting = { saiuDaEspera += it })
    }

    @After fun tearDown() = db.close()

    private val dao get() = db.dao()

    /**
     * A foto de ANTES de bloquear, tirada à parte: os testes do desfazer bloqueiam com o [ConversationBindings] direto para
     * simular o que mexeu na conversa entre o bloqueio e o desfazer. Nulo se não existe ou já está bloqueada.
     */
    private suspend fun fotografar(id: String): FotoBloqueio? = db.withTransaction {
        val binding = dao.messagingBinding(id) ?: return@withTransaction null
        if (binding.blocked) return@withTransaction null
        FotoBloqueio(binding, dao.conversation(id), db.menus().get(id))
    }
    private val clientes get() = db.clientesDao()

    private fun cliente(
        id: String,
        nome: String,
        telefone: String = "",
        source: String? = null,
        confirmado: Boolean = true,
    ) = ClientEntity(id, nome, telefone, source, confirmado)

    private fun conversa(
        id: String,
        rotulo: String,
        clientId: String?,
        paused: Boolean = false,
        pausedAt: Long = 0L,
        invalidStreak: Int = 0,
        automationSince: Long = at("08:00"),
        lastSeenAt: Long = at("09:00"),
        blocked: Boolean = false,
        attentionReason: String? = null,
    ) = MessagingBindingEntity(
        id, rotulo, clientId, paused, lastSeenAt, automationSince, lastProcessedAt = at("08:30"),
        blocked = blocked, invalidStreak = invalidStreak, pausedAt = pausedAt, attentionReason = attentionReason,
    )

    private fun sessao(id: String, clientId: String, step: String, updatedAt: Long = at("09:06")) =
        ConversationSessionEntity(id, clientId, step, updatedAt, "k-$id")

    private var proximoNumero = 1

    /** Uma linha em `orders` do cliente, no estado dado (NEW, DELIVERED, CANCELLED...). */
    private suspend fun pedido(clientId: String, status: String = "NEW", createdAt: Long = at("09:00", "2026-12-03")) =
        db.orders().insertOrder(testOrderEntity(id = "p-${proximoNumero}", orderNumber = proximoNumero++, clientId = clientId, status = status, createdAt = createdAt))

    // ------------------------------------------------------------------ desfazer bloqueio

    @Test
    fun `undoing a block gives back the earlier manual unblock with its original time`() = runBlocking {
        dao.saveMessagingBinding(conversa(brunoId, "Bruno Lima", null, lastSeenAt = at("08:00")).copy(blocked = true, paused = true))
        assertTrue(bindings.unblock(brunoId, at("08:30")))
        assertEquals(at("08:30"), dao.inboundEventAt(soltaEventKey(brunoId)))

        val fotos = acoes.bloquearComFotos(listOf(brunoId))
        assertNull("bloquear apaga o desbloqueio anterior", dao.inboundEventAt(soltaEventKey(brunoId)))
        assertTrue(acoes.desfazerBloqueios(fotos, at("09:12")))
        assertFalse(requireNotNull(dao.messagingBinding(brunoId)).blocked)
        assertEquals("volta com a hora de antes", at("08:30"), dao.inboundEventAt(soltaEventKey(brunoId)))
    }

    @Test
    fun `undo after block restores com voce volta 09 58 and the attention request session`() = runBlocking {
        dao.saveClient(cliente("c-bruno", "Bruno Lima", "34997023344"))
        dao.saveClient(cliente("c-felipe", "Felipe Ramos", "34995401188"))
        dao.saveMessagingBinding(conversa(brunoId, "Bruno Lima", "c-bruno", paused = true, pausedAt = at("08:58")))
        dao.saveMessagingBinding(conversa(felipeId, "Felipe Ramos", "c-felipe", lastSeenAt = at("09:06"), attentionReason = "HUMAN"))
        val sessaoBruno = sessao(brunoId, "c-bruno", "SERVICE", at("08:50"))
        val pedidoDeAtendimento = sessao(felipeId, "c-felipe", "HANDOFF")
        dao.saveConversation(sessaoBruno)
        dao.saveConversation(pedidoDeAtendimento)

        // Bruno: bloquear zera a pausa e apaga a sessão; desfazer devolve tudo.
        val fotoBruno = requireNotNull(fotografar(brunoId))
        assertTrue(bindings.block(brunoId))
        val bloqueado = requireNotNull(dao.messagingBinding(brunoId))
        assertTrue(bloqueado.blocked)
        assertEquals(0L, bloqueado.pausedAt)
        assertNull(dao.conversation(brunoId))

        assertTrue(acoes.desfazerBloqueio(fotoBruno, at("09:12")))
        val bruno = requireNotNull(dao.messagingBinding(brunoId))
        assertFalse(bruno.blocked)
        assertTrue(bruno.paused)
        assertEquals(at("08:58"), bruno.pausedAt)
        assertEquals(0, bruno.invalidStreak)
        assertEquals("c-bruno", bruno.clientId)
        assertTrue("geração nova", bruno.automationSince > fotoBruno.binding.automationSince)
        assertEquals(sessaoBruno, dao.conversation(brunoId))
        assertEquals(
            ConversaEstado.ComVoceRespondeu(at("09:58")),
            estadoDaConversa(bruno, dao.conversation(brunoId), emptySet(), at("09:12"), roboGeralLigado = true),
        )

        // Felipe: o pedido de atendimento (sessão HANDOFF com o motivo HUMAN) volta como era.
        val fotoFelipe = requireNotNull(fotografar(felipeId))
        assertTrue(bindings.block(felipeId))
        assertNull(dao.conversation(felipeId))
        assertTrue(acoes.desfazerBloqueio(fotoFelipe, at("09:12")))
        val felipe = requireNotNull(dao.messagingBinding(felipeId))
        assertFalse(felipe.blocked)
        assertFalse(felipe.paused)
        assertEquals(pedidoDeAtendimento, dao.conversation(felipeId))
        assertEquals(
            ConversaEstado.PediuAtendimento(null),
            estadoDaConversa(felipe, dao.conversation(felipeId), emptySet(), at("09:12"), roboGeralLigado = true),
        )
        // O aviso do celular que o bloqueio tirou NÃO volta: desfazer nunca chama o "saiu da espera".
        assertTrue(saiuDaEspera.isEmpty())
    }

    @Test
    fun `undo is refused when someone unblocked or changed the conversation meanwhile`() = runBlocking {
        dao.saveClient(cliente("c-bruno", "Bruno Lima", "34997023344"))
        dao.saveMessagingBinding(conversa(brunoId, "Bruno Lima", "c-bruno", paused = true, pausedAt = at("08:58")))

        // Já bloqueada, não há o que fotografar; conversa que não existe também não.
        assertNull(fotografar("wa:" + "9".repeat(64)))
        val foto = requireNotNull(fotografar(brunoId))

        // (a) Alguém desbloqueou: o desfazer não pode bloquear nem pausar de novo, e a conversa fica como o desbloqueio deixou.
        assertTrue(bindings.block(brunoId))
        assertNull(fotografar(brunoId))
        assertTrue(bindings.unblock(brunoId, at("09:11")))
        val aposDesbloqueio = requireNotNull(dao.messagingBinding(brunoId))
        assertFalse(acoes.desfazerBloqueio(foto, at("09:12")))
        assertEquals(aposDesbloqueio, dao.messagingBinding(brunoId))
        assertFalse(aposDesbloqueio.paused)

        // (b) Bloqueou de novo depois do desbloqueio: é outro bloqueio, o desfazer antigo não vale.
        assertTrue(bindings.block(brunoId))
        val aposSegundoBloqueio = requireNotNull(dao.messagingBinding(brunoId))
        assertFalse(acoes.desfazerBloqueio(foto, at("09:13")))
        assertEquals(aposSegundoBloqueio, dao.messagingBinding(brunoId))
        assertTrue(aposSegundoBloqueio.blocked)

        // (c) A conversa foi ligada a outro cliente enquanto estava bloqueada.
        dao.saveClient(cliente("c-outro", "Outro Cliente"))
        val foto2 = requireNotNull(fotografar(criaFelipe()))
        assertTrue(bindings.block(felipeId))
        dao.saveMessagingBinding(requireNotNull(dao.messagingBinding(felipeId)).copy(clientId = "c-outro"))
        assertFalse(acoes.desfazerBloqueio(foto2, at("09:14")))
        assertTrue(requireNotNull(dao.messagingBinding(felipeId)).blocked)

        // (d) O cliente foi removido enquanto estava bloqueado.
        dao.saveClient(cliente("c-gustavo", "Gustavo Reis"))
        dao.saveMessagingBinding(conversa(gustavoId, "Gustavo", "c-gustavo"))
        val foto3 = requireNotNull(fotografar(gustavoId))
        assertTrue(bindings.block(gustavoId))
        clientes.deleteClient("c-gustavo")
        assertFalse(acoes.desfazerBloqueio(foto3, at("09:15")))
        assertTrue(requireNotNull(dao.messagingBinding(gustavoId)).blocked)

        // (f) Outra conversa ficou com o cliente enquanto esta estava bloqueada: voltar criaria duas conversas no mesmo cliente.
        dao.saveClient(cliente("c-lucas", "Lucas Andrade"))
        val lucasA = "wa:" + "5".repeat(64)
        val lucasB = "wa:" + "6".repeat(64)
        dao.saveMessagingBinding(conversa(lucasA, "Lucas", "c-lucas"))
        val foto5 = requireNotNull(fotografar(lucasA))
        assertTrue(bindings.block(lucasA))
        dao.saveMessagingBinding(conversa(lucasB, "Lucas Andrade", "c-lucas"))
        assertFalse(acoes.desfazerBloqueio(foto5, at("09:15")))
        assertTrue(requireNotNull(dao.messagingBinding(lucasA)).blocked)

        // (e) A conversa sumiu.
        val foto4 = requireNotNull(fotografar(outraIdCriada()))
        clientes.deleteMessagingBinding(outraId)
        assertFalse(acoes.desfazerBloqueio(foto4, at("09:16")))
        assertNull(dao.messagingBinding(outraId))
    }

    /** Cria a conversa do Felipe (usada só neste teste) e devolve o id. */
    private suspend fun criaFelipe(): String {
        dao.saveClient(cliente("c-felipe", "Felipe Ramos", "34995401188"))
        dao.saveMessagingBinding(conversa(felipeId, "Felipe Ramos", "c-felipe", lastSeenAt = at("09:06")))
        return felipeId
    }

    private suspend fun outraIdCriada(): String {
        dao.saveMessagingBinding(conversa(outraId, "Outra", null))
        return outraId
    }

    @Test
    fun `undo after the return hour passed leaves the conversation back with the robot`() = runBlocking {
        dao.saveClient(cliente("c-bruno", "Bruno Lima", "34997023344"))
        dao.saveMessagingBinding(conversa(brunoId, "Bruno Lima", "c-bruno", paused = true, pausedAt = at("08:58")))
        val foto = requireNotNull(fotografar(brunoId))
        assertTrue(bindings.block(brunoId))

        // Ficou bloqueado até 10:30: a hora de voltar (09:58) já passou.
        val depois = at("10:30")
        assertTrue(acoes.desfazerBloqueio(foto, depois))
        val bruno = requireNotNull(dao.messagingBinding(brunoId))
        assertFalse(bruno.blocked)
        assertEquals(at("08:58"), bruno.pausedAt)
        assertTrue(pauseExpired(bruno, depois))
        assertEquals(ConversationDisplayState.ROBOT_ACTIVE, conversationDisplayState(bruno, null, emptySet(), depois))
        assertEquals(ConversaEstado.RoboResponde, estadoDaConversa(bruno, null, emptySet(), depois, roboGeralLigado = true))
        // E na próxima mensagem o robô de verdade retoma a conversa sozinho.
        assertTrue(bindings.autoResumeIfExpired(brunoId, at("10:31")))
        assertFalse(requireNotNull(dao.messagingBinding(brunoId)).paused)
    }

    @Test
    fun `two undos at the same time restore the conversation only once`() = runBlocking {
        dao.saveClient(cliente("c-bruno", "Bruno Lima", "34997023344"))
        dao.saveMessagingBinding(conversa(brunoId, "Bruno Lima", "c-bruno", paused = true, pausedAt = at("08:58")))
        val foto = requireNotNull(fotografar(brunoId))
        assertTrue(bindings.block(brunoId))
        val resultados = List(2) { async(Dispatchers.Default) { acoes.desfazerBloqueio(foto, at("09:12")) } }.awaitAll()
        assertEquals(listOf(false, true), resultados.sorted())
        assertFalse(requireNotNull(dao.messagingBinding(brunoId)).blocked)
    }

    // ------------------------------------------------------------------ remover cliente

    @Test
    fun `remove is refused for any client with an order whatever its status and allowed only with zero orders`() = runBlocking {
        dao.saveClient(cliente("c-livre", "Gustavo Reis"))
        dao.saveClient(cliente("c-entregue", "Bruno Lima", "34997023344"))
        dao.saveClient(cliente("c-aberto", "Joao Pedro", "34991234567"))
        dao.saveClient(cliente("c-cancelado", "Marcos Silva", "34996331290"))
        pedido("c-entregue", "DELIVERED")
        pedido("c-aberto", "NEW")
        // O pedido CANCELADO também impede: a linha continua no banco depois de cancelar e ficaria sem dono.
        pedido("c-cancelado", "CANCELLED")

        assertEquals(PodeRemover.Pode, acoes.podeRemover("c-livre"))
        assertEquals(PodeRemover.TemPedidos, acoes.podeRemover("c-entregue"))
        assertEquals(PodeRemover.TemPedidos, acoes.podeRemover("c-aberto"))
        assertEquals(PodeRemover.TemPedidos, acoes.podeRemover("c-cancelado"))
        assertEquals(PodeRemover.NaoExiste, acoes.podeRemover("nao-existe"))

        for (id in listOf("c-entregue", "c-aberto", "c-cancelado")) {
            assertEquals(id, ResultadoRemocao.Recusado(PodeRemover.TemPedidos), acoes.removerCliente(id, now))
        }
        assertEquals(ResultadoRemocao.Recusado(PodeRemover.NaoExiste), acoes.removerCliente("nao-existe", now))
        for (id in listOf("c-entregue", "c-aberto", "c-cancelado")) assertNotNull(id, dao.client(id))
        assertEquals(1, clientes.orderRowCount("c-entregue"))
        assertEquals(0, clientes.orderRowCount("c-livre"))
        assertTrue(saiuDaEspera.isEmpty())
        assertEquals("quem tem zero pedidos sai", ResultadoRemocao.Removido, acoes.removerCliente("c-livre", now))
        assertNull(dao.client("c-livre"))
    }

    @Test
    fun `remove is refused with exactly one cancelled order and keeps the client and his conversation`() = runBlocking {
        // O caso que a regra existe para pegar: um único pedido, já CANCELADO. A lista de pedidos da loja o esconde por padrão,
        // mas a linha continua em `orders` com o clientId.
        dao.saveClient(cliente("c-cancelou", "Renato Dias", "34995550000"))
        dao.saveMessagingBinding(conversa(felipeId, "Renato", "c-cancelou", lastSeenAt = at("09:00")))
        pedido("c-cancelou", "CANCELLED")
        val antes = requireNotNull(dao.messagingBinding(felipeId))

        assertEquals(ResultadoRemocao.Recusado(PodeRemover.TemPedidos), acoes.removerCliente("c-cancelou", now))

        assertNotNull(dao.client("c-cancelou"))
        assertEquals(antes, dao.messagingBinding(felipeId))
        assertEquals(1, clientes.orderRowCount("c-cancelou"))
        assertTrue(saiuDaEspera.isEmpty())
    }

    @Test
    fun `remove is refused for a client already erased by lgpd`() = runBlocking {
        dao.saveClient(cliente("c-apagado", "Rafael X").copy(anonymizedAt = at("08:00")))
        assertEquals(PodeRemover.NaoExiste, acoes.podeRemover("c-apagado"))
        assertEquals(ResultadoRemocao.Recusado(PodeRemover.NaoExiste), acoes.removerCliente("c-apagado", now))
        assertNotNull(dao.client("c-apagado"))
    }

    @Test
    fun `remove turns the conversation into nao e cliente so the robot asks the name again`() = runBlocking {
        // Dois clientes iguais, um removido pela tela e outro "separado" pelo caminho de sempre: o resultado é o mesmo.
        for ((cid, bid) in listOf("c-gustavo" to gustavoId, "c-separado" to outraId)) {
            dao.saveClient(cliente(cid, "Gustavo Reis", source = "whatsapp"))
            dao.saveMessagingBinding(
                conversa(bid, "Gustavo", cid, paused = true, pausedAt = at("08:58"), invalidStreak = 2, automationSince = at("08:00")),
            )
            dao.saveConversation(sessao(bid, cid, "TIME", at("09:00")))
            db.menus().save(ConversationMenuEntity(bid, "TIME", "[]", at("09:00")))
            dao.enqueue(OutboxEntity("o-$cid", bid, "Escolha o produto", "dk-$cid"))
        }
        // Uma segunda sessão do mesmo cliente, de uma conversa que não existe mais, também sai.
        dao.saveConversation(sessao("wa:" + "7".repeat(64), "c-gustavo", "MENU"))

        assertEquals(ResultadoRemocao.Removido, acoes.removerCliente("c-gustavo", now))
        assertTrue(bindings.separate(outraId, now))

        assertNull(dao.client("c-gustavo"))
        assertEquals(0, clientes.sessionCountOfClient("c-gustavo"))
        val removido = requireNotNull(dao.messagingBinding(gustavoId))
        val separado = requireNotNull(dao.messagingBinding(outraId))
        assertNull(removido.clientId)
        assertFalse(removido.blocked)
        assertFalse(removido.paused)
        assertEquals(0L, removido.pausedAt)
        assertEquals(0, removido.invalidStreak)
        assertEquals(separado.copy(conversationId = gustavoId), removido.copy(automationSince = separado.automationSince))
        assertNotEquals("geração nova", at("08:00"), removido.automationSince)
        assertNull(dao.conversation(gustavoId))
        assertNull(db.menus().get(gustavoId))
        assertEquals("CANCELLED", dao.outboxMessage("o-c-gustavo")?.state)
        // Quem ainda não é cliente: aparece como "não é cliente" e o aviso do celular dele sai.
        assertEquals(listOf(gustavoId), saiuDaEspera)
        assertEquals(ConversaEstado.RoboResponde, estadoDaConversa(removido, null, emptySet(), now, roboGeralLigado = true))
    }

    @Test
    fun `remove keeps a blocked conversation blocked without client`() = runBlocking {
        dao.saveClient(cliente("c-diego", "Diego Costa", "34996547788", source = "contatos"))
        dao.saveMessagingBinding(conversa(gustavoId, "Diego", "c-diego", paused = true, blocked = true))
        // O marcador de "bloquear antes de escrever" ligado ao mesmo cliente também segue bloqueado, sem cliente.
        assertTrue(acoes.preBloquearCliente("c-diego", "Diego Costa"))
        val marcadorId = preBlockId("cliente:c-diego")

        assertEquals(ResultadoRemocao.Removido, acoes.removerCliente("c-diego", now))

        assertNull(dao.client("c-diego"))
        val real = requireNotNull(dao.messagingBinding(gustavoId))
        assertTrue(real.blocked)
        assertTrue(real.paused)
        assertNull(real.clientId)
        assertEquals(estadoDaConversa(real, null, emptySet(), now, roboGeralLigado = true), ConversaEstado.Bloqueado)
        val marcador = requireNotNull(dao.messagingBinding(marcadorId))
        assertTrue(isContactPreBlock(marcador))
        assertNull(marcador.clientId)
        assertEquals("Diego Costa", marcador.displayLabel)
        // Nada estava esperando o dono: nenhum aviso sai.
        assertTrue(saiuDaEspera.isEmpty())
    }

    @Test
    fun `remove checks again inside the transaction when an order appears after the screen checked`() = runBlocking {
        dao.saveClient(cliente("c-gustavo", "Gustavo Reis", source = "whatsapp"))
        dao.saveMessagingBinding(conversa(gustavoId, "Gustavo", "c-gustavo"))
        assertEquals(PodeRemover.Pode, acoes.podeRemover("c-gustavo"))
        // Entre a tela perguntar e o dono confirmar, o robô fechou um pedido para ele.
        pedido("c-gustavo", "NEW", at("09:09"))

        assertEquals(ResultadoRemocao.Recusado(PodeRemover.TemPedidos), acoes.removerCliente("c-gustavo", now))
        assertNotNull(dao.client("c-gustavo"))
        assertEquals("c-gustavo", dao.messagingBinding(gustavoId)?.clientId)
        assertTrue(saiuDaEspera.isEmpty())
    }

    @Test
    fun `removing twice at the same time removes once and the second is told it does not exist`() = runBlocking {
        dao.saveClient(cliente("c-gustavo", "Gustavo Reis", source = "whatsapp"))
        dao.saveMessagingBinding(conversa(gustavoId, "Gustavo", "c-gustavo"))
        val resultados = List(2) { async(Dispatchers.Default) { acoes.removerCliente("c-gustavo", now) } }.awaitAll()
        assertEquals(1, resultados.count { it == ResultadoRemocao.Removido })
        assertEquals(1, resultados.count { it == ResultadoRemocao.Recusado(PodeRemover.NaoExiste) })
        assertNull(dao.client("c-gustavo"))
        assertEquals(listOf(gustavoId), saiuDaEspera)
    }

    @Test
    fun `remove that fails halfway changes nothing`() = runBlocking {
        dao.saveClient(cliente("c-gustavo", "Gustavo Reis", source = "whatsapp"))
        dao.saveMessagingBinding(conversa(gustavoId, "Gustavo", "c-gustavo", paused = true, pausedAt = at("08:58")))
        dao.saveConversation(sessao(gustavoId, "c-gustavo", "TIME"))
        dao.enqueue(OutboxEntity("o-1", gustavoId, "Escolha o produto", "dk-1"))
        val antes = requireNotNull(dao.messagingBinding(gustavoId))
        // A última escrita da remoção (apagar o cliente) falha: tudo que veio antes tem de voltar atrás.
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER nao_apaga_cliente BEFORE DELETE ON clients BEGIN SELECT RAISE(ABORT, 'falha de teste'); END",
        )
        val falhou = runCatching { acoes.removerCliente("c-gustavo", now) }
        assertTrue("a falha tem de chegar a quem chamou", falhou.isFailure)

        assertNotNull(dao.client("c-gustavo"))
        assertEquals(antes, dao.messagingBinding(gustavoId))
        assertNotNull(dao.conversation(gustavoId))
        assertEquals("PENDING", dao.outboxMessage("o-1")?.state)
        assertTrue("o aviso só sai depois de gravar", saiuDaEspera.isEmpty())
    }

    // ------------------------------------------------------------------ bloquear antes de escrever

    @Test
    fun `unblocking a placeholder deletes it and never leaves an unlinked active row`() = runBlocking {
        dao.saveClient(cliente("c-diego", "Diego Costa", "34996547788", source = "contatos"))
        assertTrue(acoes.preBloquearCliente("c-diego", "  Diego\u00A0Costa \u200E"))
        val id = preBlockId("cliente:c-diego")

        val marcador = requireNotNull(dao.messagingBinding(id))
        assertTrue(marcador.blocked)
        assertTrue(marcador.paused)
        assertEquals(0L, marcador.lastSeenAt)
        assertEquals(0L, marcador.pausedAt)
        assertEquals("c-diego", marcador.clientId)
        assertEquals("Diego Costa", marcador.displayLabel)
        assertTrue(Regex("wa:[0-9a-f]{64}").matches(id))
        assertEquals(listOf(id), clientes.contactPreBlocks().map { it.conversationId })
        // O robô ignora o marcador: não aparece no cliente, não conta como compartilhado nem na cota de 100.
        assertTrue(dao.bindingsForClient("c-diego").isEmpty())
        assertTrue(sharedClientIds(listOf(marcador, conversa(felipeId, "x", "c-diego"))).isEmpty())
        assertEquals(0, dao.unknownBindingCount())
        // Marcar de novo não duplica nem estraga.
        assertTrue(acoes.preBloquearCliente("c-diego", "Diego Costa"))
        assertEquals(1, clientes.contactPreBlocks().size)

        assertTrue(acoes.desbloquearMarcador(id))
        assertNull(dao.messagingBinding(id))
        assertEquals(0, dao.unknownBindingCount())
        assertTrue(clientes.contactPreBlocks().isEmpty())
        val sobra = dao.messagingBindings().first().filter { it.clientId == null && !it.blocked }
        assertTrue("nenhuma linha ativa sem cliente", sobra.isEmpty())
        // Desbloquear duas vezes não quebra.
        assertFalse(acoes.desbloquearMarcador(id))
    }

    @Test
    fun `unblocking a marker never deletes a real blocked conversation`() = runBlocking {
        dao.saveMessagingBinding(conversa(gustavoId, "Spam", null, paused = true, blocked = true, lastSeenAt = at("09:00")))
        assertFalse(acoes.desbloquearMarcador(gustavoId))
        assertNotNull(dao.messagingBinding(gustavoId))
        // E uma conversa ativa também não.
        dao.saveMessagingBinding(conversa(felipeId, "Felipe", null, lastSeenAt = 0L))
        assertFalse(acoes.desbloquearMarcador(felipeId))
        assertNotNull(dao.messagingBinding(felipeId))
    }

    @Test
    fun `pre-block refuses names the robot could never match and clients that do not exist`() = runBlocking {
        dao.saveClient(cliente("c-diego", "Diego Costa", "34996547788", source = "contatos"))
        assertFalse(acoes.preBloquearCliente("c-diego", "+55 34 99877-1203"))
        assertFalse(acoes.preBloquearCliente("c-diego", "~Diego"))
        assertFalse(acoes.preBloquearCliente("c-diego", "Conversa"))
        assertFalse(acoes.preBloquearCliente("c-diego", "   "))
        assertFalse(acoes.preBloquearCliente("nao-existe", "Diego Costa"))
        assertTrue(clientes.contactPreBlocks().isEmpty())
    }

    // ------------------------------------------------------------------ religar e limpar

    @Test
    fun `relink deletes the orphan provisional client but never one with orders`() = runBlocking {
        dao.saveClient(cliente("c-andre", "André Souza", "34998112020"))
        // Caso 1: provisório do robô, sem nada: sai junto com a religação.
        dao.saveClient(cliente("prov-1", "Contato Novo", source = "whatsapp", confirmado = false))
        dao.saveMessagingBinding(conversa(gustavoId, "Gustavo", "prov-1"))
        dao.saveConversation(sessao(gustavoId, "prov-1", "ASK_NAME"))
        assertTrue(acoes.religarELimpar(gustavoId, "c-andre", now))
        assertEquals("c-andre", dao.messagingBinding(gustavoId)?.clientId)
        assertNull(dao.client("prov-1"))
        assertEquals(listOf(gustavoId), saiuDaEspera)

        // Caso 2: provisório que já tem pedido (mesmo cancelado) fica.
        dao.saveClient(cliente("c-bia", "Bia Souza", "34990000001"))
        dao.saveClient(cliente("prov-2", "Contato Dois", source = "whatsapp", confirmado = false))
        pedido("prov-2", "CANCELLED")
        dao.saveMessagingBinding(conversa(felipeId, "Felipe", "prov-2"))
        assertTrue(acoes.religarELimpar(felipeId, "c-bia", now))
        assertNotNull(dao.client("prov-2"))

        // Caso 3: outra conversa ainda usa o provisório (inclusive bloqueada): fica.
        dao.saveClient(cliente("c-cadu", "Cadu Lima", "34990000002"))
        dao.saveClient(cliente("prov-3", "Contato Tres", source = "whatsapp", confirmado = false))
        dao.saveMessagingBinding(conversa(brunoId, "Bruno", "prov-3"))
        dao.saveMessagingBinding(conversa(outraId, "Outra", "prov-3", paused = true, blocked = true))
        assertTrue(acoes.religarELimpar(brunoId, "c-cadu", now))
        assertNotNull(dao.client("prov-3"))

        // Caso 4: cliente cadastrado à mão, nome confirmado, robô com telefone ou dos contatos: nunca são apagados.
        val casos = listOf(
            cliente("manual-1", "Manual Um"),
            cliente("confirmado-1", "Confirmado Um", source = "whatsapp", confirmado = true),
            cliente("telefone-1", "Telefone Um", telefone = "34990000009", source = "whatsapp", confirmado = false),
            cliente("contatos-1", "Contatos Um", source = "contatos", confirmado = false),
        )
        for ((i, c) in casos.withIndex()) {
            val conv = "wa:" + "c$i".padEnd(64, '0')
            val destino = "c-destino-$i"
            dao.saveClient(cliente(destino, "Destino $i", "3499000010$i"))
            dao.saveClient(c)
            dao.saveMessagingBinding(conversa(conv, c.name, c.id))
            assertTrue(acoes.religarELimpar(conv, destino, now))
            assertNotNull("${c.id} nunca é apagado", dao.client(c.id))
        }
    }

    private suspend fun pedidoDaConversa(id: String, clientId: String, conversa: String?, status: String = "NEW", nome: String = "Ana Paula", createdAt: Long = at("08:30")) =
        db.orders().insertOrder(
            testOrderEntity(id = id, orderNumber = proximoNumero++, clientId = clientId, status = status, createdAt = createdAt)
                .copy(conversationId = conversa, customerNameSnapshot = nome),
        )

    private suspend fun donoDe(pedido: String) = db.orders().order(pedido)?.clientId

    /** O robô cadastra e o cliente confirma o nome antes do primeiro pedido: é assim que nasce quase todo cadastro com pedido. */
    @Test
    fun `relink hands every order of the conversation to the right client and the robot record is gone`() = runBlocking {
        dao.saveClient(cliente("c-ana", "Ana da Rua 7", "34998112020").copy(lastOrderAt = at("08:00", "2026-12-01")))
        db.orders().insertOrder(testOrderEntity("dela", proximoNumero++, "c-ana", "DELIVERED", at("08:00", "2026-12-01")))
        dao.saveClient(cliente("robo", "Ana Paula", source = "whatsapp", confirmado = true))
        dao.saveMessagingBinding(conversa(gustavoId, "Ana", "robo"))
        pedidoDaConversa("entregue", "robo", gustavoId, "DELIVERED", createdAt = at("12:00", "2026-12-10"))
        pedidoDaConversa("aceito", "robo", gustavoId, "ACCEPTED", createdAt = at("08:30"))
        pedidoDaConversa("cancelado", "robo", gustavoId, "CANCELLED", createdAt = at("08:40"))
        val antes = requireNotNull(db.orders().order("aceito"))

        assertTrue(acoes.religarELimpar(gustavoId, "c-ana", now))

        for (p in listOf("dela", "entregue", "aceito", "cancelado")) assertEquals(p, "c-ana", donoDe(p))
        assertEquals("o retrato do pedido não muda", antes.copy(clientId = "c-ana"), db.orders().order("aceito"))
        assertNull("o cadastro repetido some", dao.client("robo"))
        assertEquals("o cancelado não conta", at("08:30"), dao.client("c-ana")?.lastOrderAt)
        assertEquals("não é mais cliente novo", 2, db.orders().deliveredCountForClient("c-ana"))
        assertEquals("tem pedido em andamento", listOf("aceito"), db.orders().openOrdersForClient("c-ana").map { it.id })
    }

    @Test
    fun `erasing the right client after the relink also erases the orders that came`() = runBlocking {
        dao.saveClient(cliente("c-ana", "Ana da Rua 7", "34998112020"))
        dao.saveClient(cliente("robo", "Ana Paula", source = "whatsapp", confirmado = true))
        dao.saveMessagingBinding(conversa(gustavoId, "Ana", "robo"))
        pedidoDaConversa("entregue", "robo", gustavoId, "DELIVERED")
        pedidoDaConversa("aceito", "robo", gustavoId, "ACCEPTED")
        assertTrue(acoes.religarELimpar(gustavoId, "c-ana", now))

        com.barberflow.app.adega.data.RoomCustomerRepository(db).eraseClientByOwner("c-ana", at("09:20"))
        fun conferirLimpo(id: String) = runBlocking {
            val p = requireNotNull(db.orders().order(id))
            assertNull(id, p.clientId); assertEquals(id, "", p.deliveryAddress); assertEquals(id, "", p.customerPhoneSnapshot)
            assertNotEquals(id, "Ana Paula", p.customerNameSnapshot)
        }
        conferirLimpo("entregue")
        assertEquals("a entrega em andamento segue até o fim", "Rua Sigilosa, 1", db.orders().order("aceito")?.deliveryAddress)
        val pedidos = com.barberflow.app.adega.data.OrderStore(db)
        pedidos.moveStatus("aceito", com.barberflow.app.adega.domain.OrderStatus.OUT_FOR_DELIVERY, at("09:30"))
        pedidos.moveStatus("aceito", com.barberflow.app.adega.domain.OrderStatus.DELIVERED, at("09:40"))
        conferirLimpo("aceito")
    }

    /** Passar só parte deixaria "Apagar os dados" do anterior sem alcançar o que foi. */
    @Test
    fun `relink hands nothing over when the previous record has something from elsewhere`() = runBlocking {
        suspend fun caso(n: Int, preparar: suspend (String) -> Unit) {
            val conv = "wa:" + "d$n".padEnd(64, '0'); val anterior = "robo-$n"
            dao.saveClient(cliente("certo-$n", "Certo $n", "3499000020$n"))
            dao.saveClient(cliente(anterior, "Ana Paula", source = "whatsapp", confirmado = true))
            dao.saveMessagingBinding(conversa(conv, "Ana", anterior))
            pedidoDaConversa("a-$n", anterior, conv, "ACCEPTED"); pedidoDaConversa("e-$n", anterior, conv, "DELIVERED")
            preparar(anterior)
            assertTrue(acoes.religarELimpar(conv, "certo-$n", now))
            assertEquals("caso $n: a conversa troca de dono", "certo-$n", dao.messagingBinding(conv)?.clientId)
            assertEquals("caso $n", anterior, donoDe("a-$n")); assertEquals("caso $n", anterior, donoDe("e-$n"))
            assertNotNull("caso $n: o cadastro fica", dao.client(anterior)); assertNull("caso $n", dao.client("certo-$n")?.lastOrderAt)
        }
        caso(1) { pedidoDaConversa("fora-1", it, outraId, "DELIVERED") }
        caso(2) { pedidoDaConversa("fora-2", it, null, "DELIVERED") }
        caso(3) { dao.saveMessagingBinding(conversa(felipeId, "Felipe", it, paused = true, blocked = true)) }
        caso(4) { dao.saveConversation(sessao(brunoId, it, "ASK_NAME")) }
    }

    @Test
    fun `relink never hands over orders of a client of the house or of an erased one`() = runBlocking {
        val anteriores = listOf(
            cliente("manual", "Ana Paula"),
            cliente("com-telefone", "Ana Paula", telefone = "34990000009", source = "whatsapp"),
            cliente("importado", "Ana Paula", source = "contatos", confirmado = false),
            // A casa trocou o nome depois do pedido: virou cadastro dela, mesmo sem telefone.
            cliente("renomeado", "Ana do Salão", source = "whatsapp"),
            cliente("apagado", "Cliente removido", source = "whatsapp").copy(anonymizedAt = at("08:00")),
            cliente("apagado-sem-origem", "Cliente removido", confirmado = false).copy(anonymizedAt = at("08:00")),
        )
        for ((i, c) in anteriores.withIndex()) {
            val conv = "wa:" + "e$i".padEnd(64, '0')
            dao.saveClient(cliente("certo-$i", "Certo $i", "3499000030$i")); dao.saveClient(c)
            dao.saveMessagingBinding(conversa(conv, "Ana", c.id))
            pedidoDaConversa("p-$i-aberto", c.id, conv, "ACCEPTED", nome = if (c.id.startsWith("apagado")) c.name else "Ana Paula")
            pedidoDaConversa("p-$i-fechado", c.id, conv, "DELIVERED", nome = if (c.id.startsWith("apagado")) c.name else "Ana Paula")
            assertTrue(c.id, acoes.religarELimpar(conv, "certo-$i", now))
            assertEquals(c.id, c.id, donoDe("p-$i-aberto")); assertEquals(c.id, c.id, donoDe("p-$i-fechado"))
            assertNotNull(c.id, dao.client(c.id))
        }
        // O pedido aberto de quem foi apagado continua perdendo os dados ao ser entregue.
        val pedidos = com.barberflow.app.adega.data.OrderStore(db)
        pedidos.moveStatus("p-4-aberto", com.barberflow.app.adega.domain.OrderStatus.OUT_FOR_DELIVERY, at("09:30"))
        pedidos.moveStatus("p-4-aberto", com.barberflow.app.adega.domain.OrderStatus.DELIVERED, at("09:40"))
        assertEquals("", db.orders().order("p-4-aberto")?.deliveryAddress); assertNull(donoDe("p-4-aberto"))
    }

    @Test
    fun `relink that fails in the middle keeps orders, record and conversation as they were`() = runBlocking {
        dao.saveClient(cliente("c-ana", "Ana da Rua 7", "34998112020"))
        dao.saveClient(cliente("robo", "Ana Paula", source = "whatsapp", confirmado = true))
        dao.saveMessagingBinding(conversa(gustavoId, "Ana", "robo"))
        pedidoDaConversa("aceito", "robo", gustavoId, "ACCEPTED")
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER falha_no_meio BEFORE DELETE ON clients BEGIN SELECT RAISE(ABORT, 'rollback'); END")
        val falha = runCatching { acoes.religarELimpar(gustavoId, "c-ana", now) }
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER falha_no_meio")
        assertTrue(falha.isFailure)
        assertEquals("robo", donoDe("aceito")); assertEquals("robo", dao.messagingBinding(gustavoId)?.clientId); assertNotNull(dao.client("robo"))
        // De novo, e duas vezes: o segundo toque não muda nada.
        assertTrue(acoes.religarELimpar(gustavoId, "c-ana", now)); assertTrue(acoes.religarELimpar(gustavoId, "c-ana", now))
        assertEquals("c-ana", donoDe("aceito")); assertNull(dao.client("robo"))
    }

    @Test
    fun `unsent confirmation of a robot record that is gone is warned with the right client name`() = runBlocking {
        val (acoesComAviso, settings) = acoesComRegistro()
        dao.saveClient(cliente("c-ana", "Ana da Rua 7", "34998112020"))
        dao.saveClient(cliente("robo", "Ana Paula", source = "whatsapp", confirmado = true))
        dao.saveMessagingBinding(conversa(gustavoId, "Ana", "robo"))
        pedidoDaConversa("aceito", "robo", gustavoId, "ACCEPTED")
        dao.enqueue(OutboxEntity("reply:ev-robo", gustavoId, "Pedido anotado!", "confirm:ev-robo|o:aceito"))
        assertTrue(acoesComAviso.religarELimpar(gustavoId, "c-ana", now))
        assertEquals(
            "A resposta do pedido de Ana da Rua 7 já foi gravada, mas não foi enviada. Confira a conversa no WhatsApp.",
            settings.dismissedConfirmationWarnings.single().message,
        )
    }

    @Test
    fun `relink that is refused changes nothing and deletes nothing`() = runBlocking {
        dao.saveClient(cliente("c-andre", "André Souza", "34998112020"))
        dao.saveClient(cliente("prov-1", "Contato Novo", source = "whatsapp", confirmado = false))
        dao.saveMessagingBinding(conversa(gustavoId, "Gustavo", "prov-1"))
        // O cliente de destino já tem outra conversa: o robô recusa (um veria os pedidos do outro).
        dao.saveMessagingBinding(conversa(felipeId, "Felipe", "c-andre"))
        assertFalse(acoes.religarELimpar(gustavoId, "c-andre", now))
        assertEquals("prov-1", dao.messagingBinding(gustavoId)?.clientId)
        assertNotNull(dao.client("prov-1"))
        // Conversa ou cliente que não existem.
        assertFalse(acoes.religarELimpar("wa:" + "8".repeat(64), "c-andre", now))
        assertFalse(acoes.religarELimpar(gustavoId, "nao-existe", now))
        assertNotNull(dao.client("prov-1"))
        assertTrue(saiuDaEspera.isEmpty())
        // Religar ao mesmo cliente que já tinha não apaga o cliente atual.
        assertTrue(acoes.religarELimpar(gustavoId, "prov-1", now))
        assertNotNull(dao.client("prov-1"))
    }

    // ------------------------------------------------------------------ LGPD: apagar dados depois de bloquear

    @Test
    fun `undo after the client was erased by lgpd brings back no session and no menu with his address`() = runBlocking {
        dao.saveClient(cliente("c-bruno", "Bruno Lima", "34997023344").copy(savedAddress = "Rua das Flores, 100"))
        dao.saveMessagingBinding(conversa(brunoId, "Bruno Lima", "c-bruno", paused = true, pausedAt = at("08:58")))
        dao.saveConversation(sessao(brunoId, "c-bruno", "ASK_PAYMENT", at("08:50")).copy())
        db.menus().save(ConversationMenuEntity(brunoId, "ORDER_STATE", "{\"endereco\":\"Rua das Flores, 100\"}", at("08:50")))

        // Bloquear, depois "Apagar dados" (LGPD) do cliente, depois Desfazer na faixa: o endereço não pode voltar.
        val fotos = acoes.bloquearComFotos(listOf(brunoId))
        assertEquals(1, fotos.size)
        assertTrue(com.barberflow.app.adega.data.RoomCustomerRepository(db).eraseClient("c-bruno", at("09:11")).let { true })
        assertNotNull("o cliente continua na tabela, anonimizado", dao.client("c-bruno")?.anonymizedAt)

        assertFalse("o desfazer é recusado", acoes.podeDesfazerBloqueios(fotos))
        assertFalse(acoes.desfazerBloqueios(fotos, at("09:12")))
        assertTrue("a conversa segue bloqueada", dao.messagingBinding(brunoId)!!.blocked)
        assertNull("nenhuma sessão ressuscitou", dao.conversation(brunoId))
        assertNull("nenhum menu ressuscitou", db.menus().get(brunoId))
        assertEquals(0, db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM conversation_sessions").use { it.moveToFirst(); it.getInt(0) })
        assertEquals(0, db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM conversation_menus").use { it.moveToFirst(); it.getInt(0) })
    }

    @Test
    fun `undo works for a client already erased when she blocked, bringing back only the block`() = runBlocking {
        dao.saveClient(cliente("c-bruno", "Bruno Lima", "34997023344").copy(savedAddress = "Rua das Flores, 100"))
        dao.saveMessagingBinding(conversa(brunoId, "Bruno Lima", "c-bruno", paused = true, pausedAt = at("08:58")))
        com.barberflow.app.adega.data.RoomCustomerRepository(db).eraseClient("c-bruno", at("09:00"))
        assertNotNull(dao.client("c-bruno")?.anonymizedAt)
        // Sobras de depois do apagar: nada disso pode voltar pelo Desfazer.
        dao.saveConversation(sessao(brunoId, "c-bruno", "ASK_PAYMENT", at("09:05")))
        db.menus().save(ConversationMenuEntity(brunoId, "ORDER_STATE", "{}", at("09:05")))

        val fotos = acoes.bloquearComFotos(listOf(brunoId))
        assertEquals(1, fotos.size)

        assertTrue(acoes.podeDesfazerBloqueios(fotos))
        assertTrue(acoes.desfazerBloqueios(fotos, at("09:12")))
        val conversa = requireNotNull(dao.messagingBinding(brunoId))
        assertFalse(conversa.blocked)
        assertEquals("c-bruno", conversa.clientId)
        assertNull("nenhuma sessão volta", dao.conversation(brunoId))
        assertNull("nenhum menu volta", db.menus().get(brunoId))
        assertNull("o endereço apagado não volta", dao.client("c-bruno")!!.savedAddress)
    }

    @Test
    fun `pre block refuses a client erased by lgpd`() = runBlocking {
        dao.saveClient(cliente("c-apagado", "Cliente removido").copy(anonymizedAt = at("08:00")))
        dao.saveClient(cliente("c-diego", "Diego Costa"))
        assertFalse(acoes.preBloquearCliente("c-apagado", "Diego Costa"))
        assertNull(dao.messagingBinding(preBlockId("cliente:c-apagado")))
        // Controle: um cliente comum com o mesmo nome do WhatsApp é bloqueado normalmente.
        assertTrue(acoes.preBloquearCliente("c-diego", "Diego Costa"))
    }

    @Test
    fun `relink to a client erased by lgpd is refused and deletes nothing`() = runBlocking {
        dao.saveClient(cliente("c-apagado", "Cliente removido").copy(anonymizedAt = at("08:00")))
        dao.saveClient(cliente("prov-1", "Contato Novo", source = "whatsapp", confirmado = false))
        dao.saveMessagingBinding(conversa(gustavoId, "Gustavo", "prov-1"))
        assertFalse(acoes.religarELimpar(gustavoId, "c-apagado", now))
        assertEquals("prov-1", dao.messagingBinding(gustavoId)?.clientId)
        assertNotNull(dao.client("prov-1"))
        assertTrue(saiuDaEspera.isEmpty())
    }

    // ------------------------------------------------------------------ T6: bloquear junto com a foto, numa transação só

    @Test
    fun `block with photo is one transaction and the photo is the state that was blocked`() = runBlocking {
        dao.saveClient(cliente("c-bruno", "Bruno Lima", "34997023344"))
        dao.saveMessagingBinding(conversa(brunoId, "Bruno Lima", "c-bruno", paused = true, pausedAt = at("08:58")))
        val sessaoBruno = sessao(brunoId, "c-bruno", "SERVICE", at("08:50"))
        dao.saveConversation(sessaoBruno)

        val fotos = acoes.bloquearComFotos(listOf(brunoId))
        assertEquals(1, fotos.size)
        val bloqueado = requireNotNull(dao.messagingBinding(brunoId))
        // A foto é exatamente a linha que foi bloqueada: não existe janela entre fotografar e bloquear.
        assertEquals(fotos.single().binding.copy(blocked = true, paused = true, invalidStreak = 0, pausedAt = 0L), bloqueado)
        assertEquals(sessaoBruno, fotos.single().session)
        assertNull(dao.conversation(brunoId))
        assertEquals(listOf(brunoId), saiuDaEspera)

        assertTrue(acoes.desfazerBloqueios(fotos, at("09:12")))
        val bruno = requireNotNull(dao.messagingBinding(brunoId))
        assertFalse(bruno.blocked)
        assertEquals(at("08:58"), bruno.pausedAt)
        assertEquals(sessaoBruno, dao.conversation(brunoId))
    }

    @Test
    fun `block with photo keeps the menu in the same transaction and undo puts it back only when none exists`() = runBlocking {
        dao.saveClient(cliente("c-bruno", "Bruno Lima", "34997023344"))
        dao.saveMessagingBinding(conversa(brunoId, "Bruno Lima", "c-bruno"))
        dao.saveConversation(sessao(brunoId, "c-bruno", "SERVICE", at("08:50")))
        val menu = ConversationMenuEntity(brunoId, "TIME", "{\"items\":[]}", at("08:50"))
        db.menus().save(menu)

        val fotos = acoes.bloquearComFotos(listOf(brunoId))
        assertEquals("a foto leva o menu que o bloqueio apagou", menu, fotos.single().menu)
        assertNull(db.menus().get(brunoId))

        assertTrue(acoes.desfazerBloqueios(fotos, at("09:12")))
        assertEquals("o desfazer devolve o menu", menu, db.menus().get(brunoId))

        // Se já existe um menu (o robô falou de novo antes), o do desfazer NÃO o sobrescreve.
        val fotos2 = acoes.bloquearComFotos(listOf(brunoId))
        assertNull(db.menus().get(brunoId))
        val novoMenu = menu.copy(itemsJson = "{\"items\":[1]}", createdAt = at("09:13"))
        db.menus().save(novoMenu)
        assertTrue(acoes.desfazerBloqueios(fotos2, at("09:14")))
        assertEquals(novoMenu, db.menus().get(brunoId))
    }

    @Test
    fun `block with photo that fails halfway blocks nothing and tells nobody`() = runBlocking {
        dao.saveClient(cliente("c-marcos", "Marcos Silva", "34996331290"))
        val marcosA = "wa:" + "a".repeat(64)
        val marcosB = "wa:" + "b".repeat(64)
        dao.saveMessagingBinding(conversa(marcosA, "Marcos", "c-marcos", paused = true))
        dao.saveMessagingBinding(conversa(marcosB, "Marcos Silva", "c-marcos", paused = true))
        dao.saveConversation(sessao(marcosA, "c-marcos", "TIME"))
        dao.enqueue(OutboxEntity("o-1", marcosA, "Escolha o produto", "dk-1"))
        val antesA = requireNotNull(dao.messagingBinding(marcosA))
        // A segunda conversa falha ao bloquear: a primeira (que já tinha sido bloqueada na transação) tem de voltar atrás.
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER nao_bloqueia_b BEFORE UPDATE ON messaging_bindings WHEN NEW.conversationId = '$marcosB' AND NEW.blocked = 1 " +
                "BEGIN SELECT RAISE(ABORT, 'falha de teste'); END",
        )
        val falhou = runCatching { acoes.bloquearComFotos(listOf(marcosA, marcosB)) }
        assertTrue("a falha tem de chegar a quem chamou", falhou.isFailure)

        assertEquals(antesA, dao.messagingBinding(marcosA))
        assertFalse(requireNotNull(dao.messagingBinding(marcosB)).blocked)
        assertNotNull(dao.conversation(marcosA))
        assertEquals("PENDING", dao.outboxMessage("o-1")?.state)
        assertTrue("o aviso só sai depois de gravar", saiuDaEspera.isEmpty())
    }

    @Test
    fun `block with photo skips what is already blocked or missing and two at once block once`() = runBlocking {
        dao.saveClient(cliente("c-bruno", "Bruno Lima", "34997023344"))
        dao.saveMessagingBinding(conversa(brunoId, "Bruno Lima", "c-bruno"))
        dao.saveMessagingBinding(conversa(felipeId, "Felipe", null, blocked = true, paused = true))
        val naoExiste = "wa:" + "9".repeat(64)
        val antesFelipe = requireNotNull(dao.messagingBinding(felipeId))

        assertTrue(acoes.bloquearComFotos(emptyList()).isEmpty())
        assertTrue(acoes.bloquearComFotos(listOf(felipeId, naoExiste)).isEmpty())
        assertEquals(antesFelipe, dao.messagingBinding(felipeId))
        assertTrue(saiuDaEspera.isEmpty())

        val resultados = List(2) { async(Dispatchers.Default) { acoes.bloquearComFotos(listOf(brunoId, brunoId)).size } }.awaitAll()
        assertEquals("bloqueou uma vez só, mesmo com o id repetido e duas batidas", listOf(0, 1), resultados.sorted())
        assertEquals(listOf(brunoId), saiuDaEspera)
    }

    @Test
    fun `undo of the group restores both conversations of a shared client and one by one cannot`() = runBlocking {
        dao.saveClient(cliente("c-marcos", "Marcos Silva", "34996331290"))
        val marcosA = "wa:" + "a".repeat(64)
        val marcosB = "wa:" + "b".repeat(64)
        dao.saveMessagingBinding(conversa(marcosA, "Marcos", "c-marcos", paused = true))
        dao.saveMessagingBinding(conversa(marcosB, "Marcos Silva", "c-marcos", paused = true))

        val fotos = acoes.bloquearComFotos(listOf(marcosA, marcosB))
        assertEquals(2, fotos.size)
        assertTrue(requireNotNull(dao.messagingBinding(marcosA)).blocked && requireNotNull(dao.messagingBinding(marcosB)).blocked)

        // Uma de cada vez, a segunda é recusada (a primeira já voltou e o cliente já tem conversa): só o grupo volta inteiro.
        assertTrue(acoes.desfazerBloqueio(fotos[0], at("09:12")))
        assertFalse(acoes.desfazerBloqueio(fotos[1], at("09:12")))
        assertTrue("a segunda continua bloqueada", requireNotNull(dao.messagingBinding(marcosB)).blocked)

        // Bloqueia a primeira de novo e desfaz as duas em grupo.
        val outraRodada = acoes.bloquearComFotos(listOf(marcosA, marcosB))
        assertEquals(1, outraRodada.size)
        val fotosGrupo = outraRodada + fotos[1]
        assertTrue(acoes.desfazerBloqueios(fotosGrupo, at("09:13")))
        for (id in listOf(marcosA, marcosB)) {
            val volta = requireNotNull(dao.messagingBinding(id))
            assertFalse(volta.blocked)
            assertTrue(volta.paused)
            assertEquals("c-marcos", volta.clientId)
        }
        assertEquals(
            ConversaEstado.DuasConversas,
            estadoDaConversa(dao.messagingBinding(marcosA), null, sharedClientIds(dao.messagingBindings().first()), at("09:13"), roboGeralLigado = true),
        )
    }

    @Test
    fun `undo of the group is all or nothing`() = runBlocking {
        dao.saveClient(cliente("c-marcos", "Marcos Silva", "34996331290"))
        val marcosA = "wa:" + "a".repeat(64)
        val marcosB = "wa:" + "b".repeat(64)
        dao.saveMessagingBinding(conversa(marcosA, "Marcos", "c-marcos", paused = true))
        dao.saveMessagingBinding(conversa(marcosB, "Marcos Silva", "c-marcos", paused = true))
        val fotos = acoes.bloquearComFotos(listOf(marcosA, marcosB))

        // Enquanto estavam bloqueadas, a segunda foi desbloqueada por outro caminho: o grupo inteiro é recusado.
        assertTrue(bindings.unblock(marcosB, at("09:11")))
        val antesA = requireNotNull(dao.messagingBinding(marcosA))
        assertFalse(acoes.desfazerBloqueios(fotos, at("09:12")))
        assertEquals("a primeira continua bloqueada: nada foi escrito", antesA, dao.messagingBinding(marcosA))
        // Lista vazia e foto repetida não fazem nada.
        assertFalse(acoes.desfazerBloqueios(emptyList(), at("09:12")))
        assertFalse(acoes.desfazerBloqueios(listOf(fotos[0], fotos[0]), at("09:12")))
        assertEquals(antesA, dao.messagingBinding(marcosA))
    }

    // ------------------------------------------------------------------ T6: Desbloquear de qualquer linha (marcador ou conversa)

    @Test
    fun `unblock sends a marker to deletion and a real conversation to unblock and never touches an active one`() = runBlocking {
        dao.saveClient(cliente("c-diego", "Diego Costa", "34996547788", source = "contatos"))
        assertTrue(acoes.preBloquearCliente("c-diego", "Diego Costa"))
        val marcador = preBlockId("cliente:c-diego")
        dao.saveClient(cliente("c-bruno", "Bruno Lima", "34997023344"))
        dao.saveMessagingBinding(conversa(brunoId, "Bruno Lima", "c-bruno", blocked = true, paused = true))
        dao.saveClient(cliente("c-andre", "André Souza", "34998112020"))
        dao.saveMessagingBinding(conversa(felipeId, "André Souza", "c-andre", paused = true, pausedAt = at("08:58")))
        dao.saveConversation(sessao(felipeId, "c-andre", "SERVICE"))
        val andreAntes = requireNotNull(dao.messagingBinding(felipeId))

        val feitos = acoes.desbloquear(listOf(marcador, brunoId, felipeId, "wa:" + "9".repeat(64)), at("09:12"))

        assertEquals("o marcador e a conversa de verdade; a ativa e a que não existe ficam de fora", 2, feitos)
        assertNull("o marcador é apagado, nunca vira linha ativa", dao.messagingBinding(marcador))
        val bruno = requireNotNull(dao.messagingBinding(brunoId))
        assertFalse(bruno.blocked)
        assertFalse(bruno.paused)
        assertEquals(andreAntes, dao.messagingBinding(felipeId))
        assertNotNull("a pausa de quem não estava bloqueado não é apagada", dao.conversation(felipeId))
        assertEquals(listOf(brunoId), saiuDaEspera)
        assertTrue(dao.messagingBindings().first().none { it.clientId == null && !it.blocked })
    }

    // ------------------------------------------------------------------ T6: pode remover, lido dos pedidos que a tela já tem

    @Test
    fun `can remove read from the loaded orders agrees with the database check`() = runBlocking {
        dao.saveClient(cliente("c-sem", "Gustavo Reis"))
        dao.saveClient(cliente("c-entregue", "Bruno Lima"))
        dao.saveClient(cliente("c-aberto", "Felipe Ramos"))
        dao.saveClient(cliente("c-cancelado", "Lucas Andrade"))
        pedido("c-entregue", "DELIVERED")
        pedido("c-aberto", "NEW")
        pedido("c-aberto", "ACCEPTED")
        pedido("c-cancelado", "CANCELLED")
        val idsComPedido = db.orders().ordersSinceFlow(0L).first().map { it.clientId }
        for (id in listOf("c-sem", "c-entregue", "c-aberto", "c-cancelado")) {
            assertEquals(id, acoes.podeRemover(id), podeRemoverDe(id, idsComPedido))
        }
        assertEquals(PodeRemover.TemPedidos, podeRemoverDe("c-cancelado", idsComPedido))
        assertEquals(PodeRemover.Pode, podeRemoverDe("c-sem", idsComPedido))
    }

    @Test
    fun `unblock releases the real conversation and deletes the name-matched marker in one transaction and protects a homonym marker`() = runBlocking {
        // Parte 1: conversa real + marcador solto na mesma transação (falha ao apagar o marcador reverte o desbloqueio).
        val marcadorId = preBlockId("k-caio")
        dao.saveMessagingBinding(conversa(brunoId, "Caio", null, paused = true, blocked = true))
        dao.saveMessagingBinding(conversa(marcadorId, "Caio", null, paused = true, blocked = true, lastSeenAt = 0L))
        // Contato com vários números: junto: prova que o marcador e a conversa são da mesma pessoa.
        dao.insertEvent(InboundEventEntity(variosEventKey(marcadorId), now))
        dao.insertEvent(InboundEventEntity(juntoEventKey(marcadorId, brunoId), now))
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER nao_apaga_marcador BEFORE DELETE ON messaging_bindings BEGIN SELECT RAISE(ABORT, 'falha de teste'); END",
        )
        val falhou = runCatching { acoes.desbloquear(listOf(brunoId, marcadorId), at("09:12")) }
        assertTrue(falhou.isFailure)
        assertTrue("rollback mantém a conversa bloqueada", requireNotNull(dao.messagingBinding(brunoId)).blocked)
        assertNotNull("rollback mantém o marcador", dao.messagingBinding(marcadorId))
        assertEquals("rollback mantém junto:", 1, dao.inboundEventCount(juntoEventKey(marcadorId, brunoId)))
        assertTrue("aviso só sai depois de gravar", saiuDaEspera.isEmpty())

        db.openHelper.writableDatabase.execSQL("DROP TRIGGER nao_apaga_marcador")
        assertEquals(2, acoes.desbloquear(listOf(brunoId, marcadorId), at("09:12")))
        assertFalse(requireNotNull(dao.messagingBinding(brunoId)).blocked)
        assertNull(dao.messagingBinding(marcadorId))
        assertEquals(0, dao.inboundEventCount(juntoEventKey(marcadorId, brunoId)))
        assertEquals(listOf(brunoId), saiuDaEspera)

        // Parte 2: havendo outra conversa real bloqueada com o mesmo nome (homônimo), o marcador não é apagado junto.
        val marcadorHomonimo = preBlockId("k-caio-homonimo")
        dao.saveMessagingBinding(conversa(felipeId, "Caio", null, paused = true, blocked = true))
        dao.saveMessagingBinding(conversa(gustavoId, "caio ", null, paused = true, blocked = true))
        dao.saveMessagingBinding(conversa(marcadorHomonimo, "Caio", null, paused = true, blocked = true, lastSeenAt = 0L))

        assertEquals(1, acoes.desbloquear(listOf(felipeId, marcadorHomonimo), at("09:13")))
        assertFalse("a conversa escolhida foi desbloqueada", requireNotNull(dao.messagingBinding(felipeId)).blocked)
        assertTrue("a conversa do homônimo continua bloqueada", requireNotNull(dao.messagingBinding(gustavoId)).blocked)
        assertNotNull("na dúvida de homônimo, o marcador continua", dao.messagingBinding(marcadorHomonimo))

        // Desbloquear o marcador diretamente na linha própria dele continua apagando.
        assertEquals(1, acoes.desbloquear(listOf(marcadorHomonimo), at("09:14")))
        assertNull(dao.messagingBinding(marcadorHomonimo))
    }

    @Test
    fun `unblocking one person keeps the contacts block of another person with the same name`() = runBlocking {
        // Ana 1 foi bloqueada na conversa (rótulo de telefone) e depois salva como "Ana"; Ana 2 foi bloqueada pelos contatos e não escreveu.
        val ana1 = brunoId
        val ana2 = preBlockId("k-ana-2")
        dao.saveMessagingBinding(conversa(ana1, "Ana", null, paused = true, blocked = true))
        dao.saveMessagingBinding(conversa(ana2, "Ana", null, paused = true, blocked = true, lastSeenAt = 0L))
        dao.insertEvent(InboundEventEntity(marcadoEventKey(ana2), at("09:00")))

        assertEquals(1, acoes.desbloquear(listOf(ana1, ana2), at("09:12")))
        assertFalse(requireNotNull(dao.messagingBinding(ana1)).blocked)
        assertNotNull("quem ainda não escreveu continua bloqueada", dao.messagingBinding(ana2))
        assertEquals(1, dao.inboundEventCount(marcadoEventKey(ana2)))
        assertTrue("a tela avisa que sobrou um bloqueio", acoes.marcadorQueFicou(listOf(ana1, ana2)))

        // Na linha própria, desbloquear apaga o marcador como sempre.
        assertEquals(1, acoes.desbloquear(listOf(ana2), at("09:13")))
        assertNull(dao.messagingBinding(ana2))
        assertFalse(acoes.marcadorQueFicou(listOf(ana2)))

        // A marca de "mesma pessoa" amarra o marcador a UMA conversa: a de outra conversa não solta a Ana 2.
        dao.saveMessagingBinding(conversa(ana1, "Ana", null, paused = true, blocked = true))
        dao.saveMessagingBinding(conversa(ana2, "Ana", null, paused = true, blocked = true, lastSeenAt = 0L))
        val deOutraConversa = juntoEventKey(ana2, "wa:" + "e".repeat(64))
        dao.insertEvent(InboundEventEntity(deOutraConversa, at("09:15")))
        assertEquals(1, acoes.desbloquear(listOf(ana1, ana2), at("09:16")))
        assertNotNull(dao.messagingBinding(ana2))
        // Bloqueados juntos pela importação: são a mesma pessoa, os dois saem e as marcas também.
        dao.saveMessagingBinding(conversa(ana1, "Ana", null, paused = true, blocked = true))
        dao.insertEvent(InboundEventEntity(juntoEventKey(ana2, ana1), at("09:17")))
        assertEquals(2, acoes.desbloquear(listOf(ana1, ana2), at("09:18")))
        assertNull(dao.messagingBinding(ana2))
        assertEquals(0, dao.inboundEventCount(juntoEventKey(ana2, ana1)))
        assertEquals(0, dao.inboundEventCount(deOutraConversa))
    }

    @Test
    fun `unblock manages solta and varios flags atomically and keeps varios until the last same-name conversation is unblocked`() = runBlocking {
        // Parte 1: apagar marcador por desbloquear remove varios: na mesma transação (e rollback mantém ambos).
        val mJoao = preBlockId("k-joao-varios")
        dao.saveMessagingBinding(conversa(mJoao, "João", null, paused = true, blocked = true, lastSeenAt = 0L))
        dao.insertEvent(InboundEventEntity(variosEventKey(mJoao), now))
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER bloqueia_delete_varios BEFORE DELETE ON inbound_events BEGIN SELECT RAISE(ABORT, 'falha'); END",
        )
        assertTrue(runCatching { acoes.desbloquear(listOf(mJoao), at("09:12")) }.isFailure)
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER bloqueia_delete_varios")
        assertNotNull("rollback mantém o marcador", dao.messagingBinding(mJoao))
        assertEquals("rollback mantém varios:", 1, dao.inboundEventCount(variosEventKey(mJoao)))

        assertEquals(1, acoes.desbloquear(listOf(mJoao), at("09:12")))
        assertNull(dao.messagingBinding(mJoao))
        assertEquals(0, dao.inboundEventCount(variosEventKey(mJoao)))

        // Parte 2: desbloquearMarcador também limpa varios:.
        val mPedro = preBlockId("k-pedro-varios")
        dao.saveMessagingBinding(conversa(mPedro, "Pedro", null, paused = true, blocked = true, lastSeenAt = 0L))
        dao.insertEvent(InboundEventEntity(variosEventKey(mPedro), now))
        assertTrue(acoes.desbloquearMarcador(mPedro))
        assertNull(dao.messagingBinding(mPedro))
        assertEquals(0, dao.inboundEventCount(variosEventKey(mPedro)))

        // Parte 3: desbloquear conversa real grava solta: e bloquearComFotos apaga solta:.
        dao.saveMessagingBinding(conversa(brunoId, "+55 34 99702-3344", null, paused = true, blocked = true))
        assertEquals(1, acoes.desbloquear(listOf(brunoId), at("09:13")))
        assertEquals(1, dao.inboundEventCount(soltaEventKey(brunoId)))
        assertEquals(1, acoes.bloquearComFotos(listOf(brunoId)).size)
        assertEquals(0, dao.inboundEventCount(soltaEventKey(brunoId)))

        // Parte 4: com duas conversas bloqueadas pelo marcador (varios: + junto:), o 1º desbloqueio protege o marcador e o 2º apaga marcador + marcas.
        val mCaio = preBlockId("k-caio-dois-nums")
        dao.saveMessagingBinding(conversa(felipeId, "Caio", null, paused = true, blocked = true))
        dao.saveMessagingBinding(conversa(gustavoId, "Caio", null, paused = true, blocked = true))
        dao.saveMessagingBinding(conversa(mCaio, "Caio", null, paused = true, blocked = true, lastSeenAt = 0L))
        dao.insertEvent(InboundEventEntity(variosEventKey(mCaio), now))
        dao.insertEvent(InboundEventEntity(juntoEventKey(mCaio, felipeId), now))
        dao.insertEvent(InboundEventEntity(juntoEventKey(mCaio, gustavoId), now))

        assertEquals(1, acoes.desbloquear(listOf(felipeId, mCaio), at("09:15")))
        assertFalse(dao.messagingBinding(felipeId)!!.blocked)
        assertEquals(1, dao.inboundEventCount(soltaEventKey(felipeId)))
        assertNotNull("enquanto sobra outra conversa bloqueada, o marcador fica", dao.messagingBinding(mCaio))
        assertEquals(1, dao.inboundEventCount(variosEventKey(mCaio)))
        assertEquals(1, dao.inboundEventCount(juntoEventKey(mCaio, gustavoId)))

        assertEquals(2, acoes.desbloquear(listOf(gustavoId, mCaio), at("09:16")))
        assertFalse(dao.messagingBinding(gustavoId)!!.blocked)
        assertEquals(1, dao.inboundEventCount(soltaEventKey(gustavoId)))
        assertNull("ao soltar a última bloqueada de mesmo nome, o marcador sai", dao.messagingBinding(mCaio))
        assertEquals("a marca varios: sai junto do marcador", 0, dao.inboundEventCount(variosEventKey(mCaio)))
        assertEquals("as marcas junto: saem junto do marcador", 0, dao.inboundEventCount(juntoEventKey(mCaio, felipeId)))
        assertEquals(0, dao.inboundEventCount(juntoEventKey(mCaio, gustavoId)))
    }

    @Test
    fun `unblocking one person keeps a varios marker of another person with the same name when there is no junto`() = runBlocking {
        // Ana A (2 números, nunca escreveu) foi bloqueada pelos contatos (varios:, sem junto:); Ana B tem conversa bloqueada à mão.
        val anaB = brunoId
        val marcadorAnaA = preBlockId("k-ana-a-dois-nums")
        dao.saveMessagingBinding(conversa(anaB, "Ana", null, paused = true, blocked = true))
        dao.saveMessagingBinding(conversa(marcadorAnaA, "Ana", null, paused = true, blocked = true, lastSeenAt = 0L))
        dao.insertEvent(InboundEventEntity(variosEventKey(marcadorAnaA), at("09:00")))
        dao.insertEvent(InboundEventEntity(marcadoEventKey(marcadorAnaA), at("09:00")))

        assertEquals(1, acoes.desbloquear(listOf(anaB, marcadorAnaA), at("09:12")))
        assertFalse("Ana B foi desbloqueada", requireNotNull(dao.messagingBinding(anaB)).blocked)
        assertNotNull("varios: sozinha não prova que são a mesma pessoa: marcador da Ana A fica", dao.messagingBinding(marcadorAnaA))
        assertEquals(1, dao.inboundEventCount(variosEventKey(marcadorAnaA)))
        assertEquals(1, dao.inboundEventCount(marcadoEventKey(marcadorAnaA)))
        assertTrue("a tela mostra o aviso de marcador que ficou", acoes.marcadorQueFicou(listOf(anaB, marcadorAnaA)))

        // Com junto: (a importação provou que são do mesmo contato), desbloquear a linha solta os dois e limpa tudo.
        val anaA1 = felipeId
        dao.saveMessagingBinding(conversa(anaA1, "Ana", null, paused = true, blocked = true))
        dao.insertEvent(InboundEventEntity(juntoEventKey(marcadorAnaA, anaA1), at("09:13")))
        assertEquals(2, acoes.desbloquear(listOf(anaA1, marcadorAnaA), at("09:14")))
        assertFalse(requireNotNull(dao.messagingBinding(anaA1)).blocked)
        assertNull(dao.messagingBinding(marcadorAnaA))
        assertEquals(0, dao.inboundEventCount(variosEventKey(marcadorAnaA)))
        assertEquals(0, dao.inboundEventCount(marcadoEventKey(marcadorAnaA)))
        assertEquals(0, dao.inboundEventCount(juntoEventKey(marcadorAnaA, anaA1)))
        assertFalse(acoes.marcadorQueFicou(listOf(anaA1, marcadorAnaA)))
    }

    private fun acoesComRegistro(): Pair<ClientesAcoes, MessagingSettings> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE).edit().clear().commit()
        val settings = MessagingSettings(context)
        val comRegistro = ClientesAcoes(
            db,
            onLeftWaiting = { saiuDaEspera += it },
            onCancelledConfirmations = { clientId, confirmations ->
                recordUnsentConfirmationWarning(db, settings, clientId, confirmations)
            },
        )
        return comRegistro to settings
    }

    @Test
    fun `bloquearComFotos records unsent confirmation warning after commit, keeps it after undo, skips cancelled order and skips on rollback`() = runBlocking {
        val (acoesComAviso, settings) = acoesComRegistro()
        dao.saveClient(cliente("c-paulo", "Paulo Cesar", "34997021111"))
        db.orders().insertOrder(testOrderEntity(id = "ord-paulo", orderNumber = 1, clientId = "c-paulo", status = "NEW", createdAt = at("11:00", "2026-12-21")))
        dao.saveMessagingBinding(conversa(brunoId, "Paulo Cesar", "c-paulo"))
        dao.enqueue(OutboxEntity("reply:ev-bloq-foto", brunoId, "Pedido #1 anotado!", "confirm:ev-bloq-foto|o:ord-paulo"))

        val fotos = acoesComAviso.bloquearComFotos(listOf(brunoId))

        assertEquals(1, fotos.size)
        assertEquals("CANCELLED", dao.outboxMessage("reply:ev-bloq-foto")?.state)
        assertTrue(settings.isConfirmationWarningRecorded("reply:ev-bloq-foto"))
        assertEquals(1, settings.dismissedConfirmationWarnings.size)
        assertEquals(
            "A resposta do pedido de Paulo Cesar já foi gravada, mas não foi enviada. Confira a conversa no WhatsApp.",
            settings.dismissedConfirmationWarnings.single().message,
        )

        // Desfazer o bloqueio não devolve a confirmação cancelada: o aviso continua em Funcionamento.
        assertTrue(acoesComAviso.desfazerBloqueios(fotos, at("09:11")))
        assertEquals(1, settings.dismissedConfirmationWarnings.size)
        assertTrue(settings.isConfirmationWarningRecorded("reply:ev-bloq-foto"))

        // Pedido já cancelado não gera aviso ao bloquear.
        assertEquals(1, settings.clearDismissedConfirmationWarnings())
        db.orders().insertOrder(testOrderEntity(id = "ord-paulo-canc", orderNumber = 2, clientId = "c-paulo", status = "CANCELLED", createdAt = at("11:05", "2026-12-21")))
        dao.enqueue(OutboxEntity("reply:ev-bloq-canc", brunoId, "Pedido #2 anotado!", "confirm:ev-bloq-canc|o:ord-paulo-canc"))
        assertEquals(1, acoesComAviso.bloquearComFotos(listOf(brunoId)).size)
        assertEquals("CANCELLED", dao.outboxMessage("reply:ev-bloq-canc")?.state)
        assertFalse(settings.isConfirmationWarningRecorded("reply:ev-bloq-canc"))
        assertTrue("pedido já cancelado não gera aviso", settings.dismissedConfirmationWarnings.isEmpty())

        // Rollback na transação não pode gravar aviso.
        dao.saveClient(cliente("c-luiz", "Luiz Neto", "34997022222"))
        db.orders().insertOrder(testOrderEntity(id = "ord-luiz", orderNumber = 3, clientId = "c-luiz", status = "NEW", createdAt = at("11:10", "2026-12-21")))
        dao.saveMessagingBinding(conversa(felipeId, "Luiz Neto", "c-luiz"))
        dao.enqueue(OutboxEntity("reply:ev-bloq-roll", felipeId, "Pedido #3 anotado!", "confirm:ev-bloq-roll|o:ord-luiz"))
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_bloq_foto_outbox BEFORE UPDATE ON outbox BEGIN SELECT RAISE(ABORT, 'rollback'); END",
        )
        val falha = runCatching { acoesComAviso.bloquearComFotos(listOf(felipeId)) }
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER fail_bloq_foto_outbox")
        assertTrue(falha.isFailure)
        assertEquals("PENDING", dao.outboxMessage("reply:ev-bloq-roll")?.state)
        assertFalse(settings.isConfirmationWarningRecorded("reply:ev-bloq-roll"))
        assertTrue(settings.dismissedConfirmationWarnings.isEmpty())
    }

    @Test
    fun `religarELimpar records unsent confirmation warning for the previous client after commit and skips when unchanged or rolled back`() = runBlocking {
        val (acoesComAviso, settings) = acoesComRegistro()
        dao.saveClient(cliente("c-paulo", "Paulo Cesar", "34997021111"))
        dao.saveClient(cliente("c-marcos", "Marcos Dias", "34997023333"))
        db.orders().insertOrder(testOrderEntity(id = "ord-rel", orderNumber = 1, clientId = "c-paulo", status = "NEW", createdAt = at("11:00", "2026-12-21")))
        dao.saveMessagingBinding(conversa(brunoId, "Paulo Cesar", "c-paulo"))
        dao.enqueue(OutboxEntity("reply:ev-rel-1", brunoId, "Pedido #1 anotado!", "confirm:ev-rel-1|o:ord-rel"))

        // Confirmar o mesmo cliente: nada muda, não cancela e não avisa.
        assertTrue(acoesComAviso.religarELimpar(brunoId, "c-paulo", now))
        assertEquals("PENDING", dao.outboxMessage("reply:ev-rel-1")?.state)
        assertTrue(settings.dismissedConfirmationWarnings.isEmpty())

        // Rollback durante religar não pode avisar.
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_religar_outbox BEFORE UPDATE ON outbox BEGIN SELECT RAISE(ABORT, 'rollback'); END",
        )
        val falha = runCatching { acoesComAviso.religarELimpar(brunoId, "c-marcos", now) }
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER fail_religar_outbox")
        assertTrue(falha.isFailure)
        assertEquals("PENDING", dao.outboxMessage("reply:ev-rel-1")?.state)
        assertTrue(settings.dismissedConfirmationWarnings.isEmpty())

        // Religar de verdade para outro cliente: cancela a confirmação pendente e avisa com o nome do cliente anterior.
        assertTrue(acoesComAviso.religarELimpar(brunoId, "c-marcos", now))
        assertEquals("CANCELLED", dao.outboxMessage("reply:ev-rel-1")?.state)
        assertTrue(settings.isConfirmationWarningRecorded("reply:ev-rel-1"))
        assertEquals(
            "A resposta do pedido de Paulo Cesar já foi gravada, mas não foi enviada. Confira a conversa no WhatsApp.",
            settings.dismissedConfirmationWarnings.single().message,
        )
    }
}
