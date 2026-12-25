package com.barberflow.app.clientesconversas

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.LocalDataTransfer
import com.barberflow.app.adega.data.DonoDosPedidos
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.PedidosAoApagar
import com.barberflow.app.adega.data.PedidosAoSeparar
import com.barberflow.app.adega.data.PedidosFora
import com.barberflow.app.adega.data.PedidosMudaram
import com.barberflow.app.adega.data.RoomCustomerRepository
import com.barberflow.app.adega.data.VoltaDePedidos
import com.barberflow.app.adega.data.pedidosAoApagar
import com.barberflow.app.adega.data.pedidosAoSeparar
import com.barberflow.app.adega.data.pedidosForaDe
import com.barberflow.app.adega.data.toDomain
import com.barberflow.app.adega.domain.CashierDay
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.StatusChangeResult
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.messaging.ConversationBindings
import com.barberflow.app.testOrderEntity
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Ligar a conversa ao cliente certo leva os pedidos dela, e corrigir desfaz. João é o cadastro que o robô criou pelo WhatsApp; Maria e
 * José são clientes da casa. Só nomes e telefones inventados.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PedidosSeguemAPessoaTest {
    private lateinit var db: AppDatabase
    private val zone: ZoneId = ZoneId.of("America/Sao_Paulo")
    private val wa = "wa:" + "3".repeat(64)
    private val outra = "wa:" + "4".repeat(64)
    private val now = at("09:10")
    private val dao get() = db.dao()
    private val acoes get() = ClientesAcoes(db)
    private var numero = 1

    private fun at(hhmm: String, day: String = "2026-12-20"): Long = LocalDateTime.parse("${day}T$hhmm:00").atZone(zone).toInstant().toEpochMilli()
    private fun banco() = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java).build()

    @Before fun setUp() { db = banco() }
    @After fun tearDown() = db.close()

    private val joao = ClientEntity("joao", "João", "", "whatsapp", nameConfirmed = true, savedAddress = "Rua do João, 1", createdAt = 1L)
    private val maria = ClientEntity("maria", "Maria", "34998112020", null, nameConfirmed = true, savedAddress = "Rua da Maria, 2")
    private val jose = ClientEntity("jose", "José", "34998113030", null, nameConfirmed = true)

    private suspend fun conversa(id: String, dono: String?, blocked: Boolean = false) =
        dao.saveMessagingBinding(MessagingBindingEntity(id, "Contato", dono, blocked, at("09:00"), at("08:00"), lastProcessedAt = at("08:30"), blocked = blocked))

    private suspend fun pedido(id: String, dono: String, conversa: String?, status: String = "DELIVERED", nome: String = "João", em: Long = at("08:30")) = db.orders().insertOrder(
        testOrderEntity(id, numero++, clientId = dono, status = status, createdAt = em)
            .copy(conversationId = conversa, customerNameSnapshot = nome, customerPhoneSnapshot = "34900000000", deliveryAddress = "Rua Sigilosa, 1", acceptedAt = em, deliveredAt = em.takeIf { status == "DELIVERED" }),
    )

    /** João pediu duas vezes pelo WhatsApp; Maria tem um pedido lançado antes e um de outra conversa. */
    private suspend fun cenario() {
        for (c in listOf(joao.copy(lastOrderAt = at("08:40")), maria.copy(lastOrderAt = at("12:00", "2026-12-01")), jose)) dao.saveClient(c)
        pedido("m-casa", "maria", null, nome = "Maria", em = at("11:00", "2026-12-01")); pedido("m-outra", "maria", outra, nome = "Maria", em = at("12:00", "2026-12-01"))
        pedido("j-entregue", "joao", wa, em = at("08:30")); pedido("j-aberto", "joao", wa, "ACCEPTED", em = at("08:40"))
        conversa(wa, "joao")
    }

    private suspend fun dono(p: String) = db.orders().order(p)?.clientId
    private suspend fun ligar(a: String, id: String = wa, em: Long = now) = acoes.religarELimpar(id, a, em)
    private suspend fun marcas() = db.orders().recentEventsFlow().first()
    /** Tudo o que não pode mudar: valores, hora, estado e o retrato do cliente. */
    private suspend fun semDono() = (db.orders().openOrdersFlow().first() + db.orders().ordersSinceFlow(0L).first()).distinctBy { it.id }.sortedBy { it.id }.map { it.copy(clientId = null) }
    private suspend fun vendido() = db.orders().ordersSinceFlow(0L).first().map { it.toDomain() }.filter { it.status.countsInCashier }
        .groupBy { CashierDay.businessDate(it.createdAt, zone) }.mapValues { (_, l) -> l.sumOf { it.totalCents } to l.groupBy { it.paymentMethod }.mapValues { (_, p) -> p.sumOf { it.totalCents } } }

    @Test fun `linking the conversation to a client of the house brings the orders the robot had recorded`() = runBlocking {
        cenario(); val antes = semDono(); val caixa = vendido()
        assertTrue(ligar("maria"))
        for (p in listOf("m-casa", "m-outra", "j-entregue", "j-aberto")) assertEquals(p, "maria", dono(p))
        assertEquals("nome, telefone, endereço e valores gravados no pedido não mudam", antes, semDono()); assertEquals(caixa, vendido())
        assertEquals("a última compra acompanha", at("08:40"), dao.client("maria")?.lastOrderAt); assertEquals("Rua da Maria, 2", dao.client("maria")?.savedAddress)
        assertEquals("3 vezes que comprou", 3, db.orders().deliveredCountForClient("maria"))
        assertNotNull("o cadastro do robô fica, para dar para voltar", dao.client("joao")); assertNull(dao.client("joao")?.lastOrderAt)
    }

    @Test fun `a wrong link is undone by picking the right record again`() = runBlocking {
        cenario(); val antes = semDono(); val caixa = vendido(); val eventos = marcas(); val clientes = listOf("joao", "maria", "jose").map { dao.client(it) }
        assertTrue(ligar("maria")); assertTrue(ligar("joao", em = now + 1))
        assertEquals("joao", dono("j-entregue")); assertEquals("joao", dono("j-aberto")); assertEquals("maria", dono("m-casa")); assertEquals("maria", dono("m-outra"))
        assertEquals("cadastros como estavam", clientes, listOf("joao", "maria", "jose").map { dao.client(it) })
        assertEquals(antes, semDono()); assertEquals(caixa, vendido()); assertEquals("sem marca sobrando", eventos, marcas())
    }

    /** Sem pedido, o cadastro que sobrou some como sempre. Com pedido levado, ele é o caminho de volta. */
    @Test fun `the record of the robot stays after handing over its orders even when the name was never confirmed`() = runBlocking {
        cenario(); dao.saveClient(joao.copy(nameConfirmed = false, lastOrderAt = at("08:40"))); assertTrue(ligar("maria")); assertNotNull(dao.client("joao"))
        assertTrue(ligar("joao", em = now + 1)); assertEquals("joao", dono("j-aberto"))
        dao.saveClient(ClientEntity("vazio", "Contato", "", "whatsapp", nameConfirmed = false)); conversa(outra, "vazio"); assertTrue(ligar("jose", outra)); assertNull(dao.client("vazio"))
    }

    @Test fun `correcting to another client of the house takes only what came by this conversation, as many times as needed`() = runBlocking {
        cenario()
        assertTrue(ligar("maria")); pedido("m-depois", "maria", wa, nome = "Maria", em = at("09:11"))
        for ((i, alvo) in listOf("jose", "maria", "jose", "joao", "jose").withIndex()) {
            assertTrue(ligar(alvo, em = now + i + 1))
            assertEquals("$i", alvo, dono("j-entregue")); assertEquals("$i", alvo, dono("j-aberto"))
            for (p in listOf("m-casa", "m-outra", "m-depois")) assertEquals("$i $p: pedido dela não sai", "maria", dono(p))
        }
        assertEquals("última compra da Maria é a dela", at("09:11"), dao.client("maria")?.lastOrderAt ?: 0L)
        assertEquals(at("08:40"), dao.client("jose")?.lastOrderAt); assertNull(dao.client("joao")?.lastOrderAt)
        assertEquals("uma marca por pedido", 2, marcas().count { it.id.startsWith("dono-anterior:") })
    }

    /** Se o cadastro anterior é da casa, não há como saber se o pedido é da pessoa do cadastro ou da outra: fica. */
    @Test fun `orders of a client of the house stay, open ones too, and the screen is told`() = runBlocking {
        dao.saveClient(jose)
        val daCasa = listOf(
            maria, ClientEntity("com-telefone", "João", "34990000009", "whatsapp"), ClientEntity("importado", "João", "", "contatos"),
            // A casa trocou o nome depois do pedido: virou cadastro dela.
            ClientEntity("renomeado", "João da Rua 7", "", "whatsapp"),
        )
        for ((i, c) in daCasa.withIndex()) {
            val conv = "wa:" + "e$i".padEnd(64, '0'); val alvo = "alvo-$i"
            dao.saveClient(c); dao.saveClient(ClientEntity(alvo, "Alvo", "3499000030$i")); conversa(conv, c.id)
            pedido("aberto-$i", c.id, conv, "ACCEPTED"); pedido("fechado-$i", c.id, conv)
            assertEquals(c.id, PedidosDaTroca(ficam = 2, ficamAbertos = 1), acoes.pedidosDaTroca(conv))
            assertTrue(ligar(alvo, conv)); assertEquals(c.id, dono("aberto-$i")); assertEquals(c.id, dono("fechado-$i"))
        }
        assertTrue(marcas().isEmpty())
    }

    @Test fun `an order of the robot record that did not come by this conversation stays with it`() = runBlocking {
        cenario(); pedido("j-balcao", "joao", null, em = at("08:35")); pedido("j-outro-numero", "joao", outra, em = at("08:36"))
        assertEquals(listOf("j-entregue", "j-aberto"), acoes.pedidosDaTroca(wa).passam.map { it.id }); assertTrue(ligar("maria"))
        for (p in listOf("j-balcao", "j-outro-numero")) assertEquals(p, "joao", dono(p))
        assertEquals("maria", dono("j-entregue")); assertEquals("a última compra dele é a que ficou", at("08:36"), dao.client("joao")?.lastOrderAt)
    }

    @Test fun `two conversations of the same person are corrected one at a time`() = runBlocking {
        cenario(); dao.saveClient(joao.copy(id = "joao-2", name = "Jô")); conversa(outra, "joao-2"); pedido("j2", "joao-2", outra, nome = "Jô")
        assertTrue(ligar("maria")); assertTrue(ConversationBindings(db).block(wa)); assertTrue(ligar("maria", outra))
        assertEquals("maria", dono("j2")); assertEquals("maria", dono("j-aberto"))
        assertTrue(ligar("jose", outra, now + 5))
        assertEquals("jose", dono("j2")); assertEquals("maria", dono("j-aberto")); assertEquals("maria", dono("j-entregue")); assertEquals("maria", dono("m-outra"))
    }

    private suspend fun limpo(p: String) {
        val o = requireNotNull(db.orders().order(p)); assertNull(p, o.clientId); assertNull(p, o.conversationId)
        assertEquals(p, "", o.deliveryAddress); assertEquals(p, "", o.customerPhoneSnapshot); assertEquals(p, "Cliente removido", o.customerNameSnapshot)
    }

    private suspend fun terminar(p: String) {
        OrderStore(db).moveStatus(p, OrderStatus.OUT_FOR_DELIVERY, now + 60_000); OrderStore(db).moveStatus(p, OrderStatus.DELIVERED, now + 120_000)
    }

    @Test fun `erasing Joao after the exchange erases his orders wherever they are and nothing of Maria`() = runBlocking {
        cenario(); assertTrue(ligar("maria")); val caixa = vendido(); val dela = listOf("m-casa", "m-outra").map { db.orders().order(it) }
        RoomCustomerRepository(db).eraseClientByOwner("joao", now + 10)
        limpo("j-entregue"); assertEquals("a entrega em andamento segue até o fim", "Rua Sigilosa, 1", db.orders().order("j-aberto")?.deliveryAddress)
        terminar("j-aberto"); limpo("j-aberto")
        assertEquals(dela, listOf("m-casa", "m-outra").map { db.orders().order(it) }); assertEquals("a última compra volta a ser a dela", at("12:00", "2026-12-01"), dao.client("maria")?.lastOrderAt)
        assertEquals(caixa, vendido()); assertFalse("a marca não guarda de qual conversa era", marcas().any { wa in it.id })
        // Corrigir depois não traz nada de volta.
        assertTrue(ligar("jose", em = now + 200_000)); limpo("j-entregue"); limpo("j-aberto")
    }

    @Test fun `erasing tells which orders are with somebody else and stops if they changed meanwhile`() = runBlocking {
        cenario(); assertEquals("nada fora, nada a dizer", PedidosFora(), pedidosForaDe(db, "joao")); assertEquals(PedidosFora(), pedidosForaDe(db, "maria"))
        assertTrue(ligar("maria")); val vistos = pedidosAoApagar(db, "joao")
        assertEquals(PedidosFora(listOf("j-entregue", "j-aberto"), 1, listOf(DonoDosPedidos("maria", "Maria"))), vistos.fora); assertEquals(PedidosFora(), vistos.deOutros); assertEquals("os que vieram não são dela", PedidosFora(), pedidosForaDe(db, "maria"))
        assertTrue(ligar("jose", em = now + 1)); val repo = RoomCustomerRepository(db); val antes = semDono()
        assertTrue(runCatching { repo.eraseClientByOwner("joao", now + 10, vistos) }.exceptionOrNull() is PedidosMudaram)
        assertNull(dao.client("joao")?.anonymizedAt); assertEquals(antes, semDono()); assertEquals("jose", dono("j-entregue")); assertEquals(2, marcas().count { it.id.startsWith("dono-anterior:") })
        // Entregue no meio: a frase falava de um em andamento.
        val agora = pedidosAoApagar(db, "joao"); terminar("j-aberto"); assertTrue(runCatching { repo.eraseClientByOwner("joao", now + 200_000, agora) }.exceptionOrNull() is PedidosMudaram)
        repo.eraseClientByOwner("joao", now + 200_001, pedidosAoApagar(db, "joao")); limpo("j-entregue"); limpo("j-aberto")
    }

    private val doJoao = PedidosFora(listOf("j-entregue", "j-aberto"), 1, listOf(DonoDosPedidos("joao", "João")))

    @Test fun `erasing Maria tells which orders came from Joao and stops if they changed meanwhile`() = runBlocking {
        cenario(); assertEquals("nada veio", PedidosAoApagar(), pedidosAoApagar(db, "maria")); assertTrue(ligar("maria"))
        val vistos = pedidosAoApagar(db, "maria"); assertEquals(PedidosAoApagar(deOutros = doJoao, separar = 1), vistos)
        terminar("j-aberto"); val repo = RoomCustomerRepository(db); val antes = semDono(); val eventos = marcas()
        for (velho in listOf(vistos, PedidosAoApagar())) assertTrue(runCatching { repo.eraseClientByOwner("maria", now + 200_000, velho) }.exceptionOrNull() is PedidosMudaram)
        assertNull(dao.client("maria")?.anonymizedAt); assertEquals(antes, semDono()); assertEquals(eventos, marcas()); for (p in listOf("j-entregue", "j-aberto", "m-casa")) assertEquals(p, "maria", dono(p))
        // Confirmado com a conta à vista: vai tudo o que está com ela, e o cadastro do João continua inteiro.
        val dele = dao.client("joao"); repo.eraseClientByOwner("maria", now + 200_001, pedidosAoApagar(db, "maria"))
        for (p in listOf("j-entregue", "j-aberto", "m-casa")) limpo(p); assertEquals(dele, dao.client("joao"))
    }

    @Test fun `after separating, erasing Maria leaves the orders of Joao alone`() = runBlocking {
        cenario(); assertTrue(ligar("maria")); val vistos = pedidosAoApagar(db, "maria"); assertTrue(separar()); val repo = RoomCustomerRepository(db)
        assertTrue("o que a tela mostrou já não vale", runCatching { repo.eraseClientByOwner("maria", now + 5, vistos) }.exceptionOrNull() is PedidosMudaram)
        val dele = listOf("j-entregue", "j-aberto").map { db.orders().order(it) }; assertEquals(PedidosAoApagar(), pedidosAoApagar(db, "maria"))
        repo.eraseClientByOwner("maria", now + 6, PedidosAoApagar()); limpo("m-casa"); assertEquals(dele, listOf("j-entregue", "j-aberto").map { db.orders().order(it) }); assertEquals("joao", dono("j-aberto"))
    }

    @Test fun `an origin that was removed or erased is not mentioned`() = runBlocking {
        cenario(); assertTrue(ligar("maria")); val vivo = requireNotNull(dao.client("joao"))
        dao.saveClient(vivo.copy(anonymizedAt = now)); assertEquals(PedidosAoApagar(), pedidosAoApagar(db, "maria"))
        dao.saveClient(vivo); assertEquals(doJoao, pedidosAoApagar(db, "maria").deOutros)
        assertEquals(ResultadoRemocao.Removido, acoes.removerCliente("joao", now + 1)); assertEquals(PedidosAoApagar(), pedidosAoApagar(db, "maria"))
    }

    @Test fun `it only sends to separar when the conversation can be separated from here`() = runBlocking {
        cenario(); assertTrue(ligar("maria")); val vistos = pedidosAoApagar(db, "maria"); val conversa = requireNotNull(dao.messagingBinding(wa))
        for (c in listOf(conversa.copy(clientId = null), conversa.copy(clientId = "jose"), conversa.copy(clientId = "jose", blocked = true))) {
            dao.saveMessagingBinding(c); assertEquals(PedidosAoApagar(deOutros = doJoao, separar = 0), pedidosAoApagar(db, "maria"))
        }
        dao.saveMessagingBinding(conversa.copy(blocked = true)); assertEquals(PedidosAoApagar(deOutros = doJoao, separar = 1, desbloquear = true), pedidosAoApagar(db, "maria"))
        // O caminho que a tela mostrou deixou de existir: ela pede para olhar de novo.
        assertTrue(runCatching { RoomCustomerRepository(db).eraseClientByOwner("maria", now + 5, vistos) }.exceptionOrNull() is PedidosMudaram); assertNull(dao.client("maria")?.anonymizedAt)
    }

    @Test fun `the same record can have orders elsewhere and orders of somebody else`() = runBlocking {
        cenario(); dao.saveClient(joao.copy(id = "ana", name = "Ana")); pedido("a-1", "ana", outra, nome = "Ana"); conversa(outra, "ana")
        assertTrue(ligar("jose", outra)); assertTrue(ligar("ana", em = now + 1))
        assertEquals(PedidosAoApagar(PedidosFora(listOf("a-1"), 0, listOf(DonoDosPedidos("jose", "José"))), doJoao, separar = 1), pedidosAoApagar(db, "ana"))
    }

    @Test fun `the phrase about orders of somebody else`() {
        fun frase(n: Int, abertos: Int, separar: Int, vararg nomes: String) = ClientesTextos.apagarDadosPedidosDeOutros(
            PedidosAoApagar(deOutros = PedidosFora(List(n) { "p$it" }, abertos, nomes.mapIndexed { i, nome -> DonoDosPedidos("c$i", nome) }), separar = separar),
        )
        assertNull(frase(0, 0, 0))
        assertEquals("Inclui 2 pedidos de João, 1 em andamento. Se João é outra pessoa, separe a conversa antes.", frase(2, 1, 1, "João"))
        assertEquals("Inclui 1 pedido de João. Se João é outra pessoa, separe a conversa antes.", frase(1, 0, 1, "João"))
        assertEquals("Inclui 1 pedido de João, em andamento. Se João é outra pessoa, não apague.", frase(1, 1, 0, "João"))
        assertEquals("Inclui 1 pedido de outro cliente. Se é de outra pessoa, separe a conversa antes.", frase(1, 0, 1, " "))
        fun bloqueada(separar: Int) = ClientesTextos.apagarDadosPedidosDeOutros(PedidosAoApagar(deOutros = doJoao, separar = separar, desbloquear = true))
        assertEquals("Inclui 2 pedidos de João, 1 em andamento. Se João é outra pessoa, desbloqueie e separe a conversa antes.", bloqueada(1))
        assertEquals("Inclui 2 pedidos de João, 1 em andamento. Se João é outra pessoa, desbloqueie e separe as conversas antes.", bloqueada(2))
        assertEquals("Inclui 3 pedidos de outros clientes, 2 em andamento. Se algum é de outra pessoa, separe as conversas antes.", frase(3, 2, 2, "João", "Ana"))
        assertEquals("Inclui 3 pedidos de outros clientes. Se algum é de outra pessoa, não apague.", frase(3, 0, 0, "João", ""))
        val semNome = PedidosFora(listOf("p"), 0, listOf(DonoDosPedidos("c", "")))
        assertEquals("Inclui 1 pedido que hoje está com outro cliente. Se é a mesma pessoa, use Remover cliente.", ClientesTextos.apagarDadosPedidosFora(semNome, "João", podeRemover = true))
    }

    @Test fun `the phrase about the orders that stay when the record is removed`() {
        fun frase(n: Int, vararg nomes: String) = ClientesTextos.removerPedidosFora(PedidosFora(List(n) { "p$it" }, 0, nomes.mapIndexed { i, nome -> DonoDosPedidos("c$i", nome) }))
        assertNull(frase(0)); assertEquals("O pedido que hoje está com Maria fica lá de vez.", frase(1, "Maria")); assertEquals("O pedido que hoje está com outro cliente fica lá de vez.", frase(1, ""))
        assertEquals("Os 3 pedidos que hoje estão com outros clientes ficam lá de vez.", frase(3, "Maria", "José"))
    }

    @Test fun `removing the empty record of Joao does not touch what is with Maria`() = runBlocking {
        cenario(); assertTrue(ligar("maria")); val antes = semDono(); val dela = dao.client("maria")
        assertEquals(ResultadoRemocao.Removido, acoes.removerCliente("joao", now + 5)); assertNull(dao.client("joao"))
        for (p in listOf("j-entregue", "j-aberto", "m-casa", "m-outra")) assertEquals(p, "maria", dono(p))
        assertEquals(antes, semDono()); assertEquals(dela, dao.client("maria"))
    }

    @Test fun `erasing Joao after the correction erases his orders`() = runBlocking {
        cenario(); assertTrue(ligar("maria")); assertTrue(ligar("joao", em = now + 1))
        RoomCustomerRepository(db).eraseClientByOwner("joao", now + 10); limpo("j-entregue"); terminar("j-aberto"); limpo("j-aberto"); assertEquals("maria", dono("m-casa"))
    }

    @Test fun `erasing Maria after the exchange erases what came too`() = runBlocking {
        cenario(); assertTrue(ligar("maria")); RoomCustomerRepository(db).eraseClientByOwner("maria", now + 10)
        for (p in listOf("m-casa", "m-outra", "j-entregue")) limpo(p)
        terminar("j-aberto"); limpo("j-aberto"); assertFalse(marcas().any { wa in it.id })
    }

    @Test fun `an erased record never hands over an order`() = runBlocking {
        dao.saveClient(joao.copy(name = "Cliente removido", anonymizedAt = 5L)); dao.saveClient(maria); conversa(wa, "joao"); pedido("aberto", "joao", wa, "ACCEPTED", nome = "Cliente removido")
        assertEquals(PedidosDaTroca(), acoes.pedidosDaTroca(wa)); assertTrue(ligar("maria")); assertEquals("joao", dono("aberto"))
    }

    @Test fun `failing in the middle leaves everything as it was`() = runBlocking {
        cenario()
        for (gatilho in listOf("INSERT ON order_events", "UPDATE OF lastOrderAt ON clients")) {
            val sql = db.openHelper.writableDatabase; sql.execSQL("CREATE TRIGGER falha BEFORE $gatilho BEGIN SELECT RAISE(ABORT, 'no meio'); END")
            val falhou = runCatching { ligar("maria") }.isFailure; sql.execSQL("DROP TRIGGER falha")
            assertTrue(gatilho, falhou); assertEquals("joao", dono("j-entregue")); assertEquals("joao", dono("j-aberto")); assertEquals("joao", dao.messagingBinding(wa)?.clientId)
            assertEquals(at("12:00", "2026-12-01"), dao.client("maria")?.lastOrderAt); assertTrue(marcas().isEmpty())
        }
        // De novo, e duas vezes: o segundo toque não muda nada.
        assertTrue(ligar("maria")); val depois = marcas(); assertTrue(ligar("maria", em = now + 9)); assertEquals("maria", dono("j-aberto")); assertEquals(depois, marcas())
    }

    /** O número que a tela mostrou é o que vale: chegou um pedido enquanto a dona lia, nada muda. */
    @Test fun `an order that arrives between reading and confirming stops the exchange`() = runBlocking {
        cenario(); val vista = acoes.pedidosDaTroca(wa); assertEquals(2, vista.passam.size); pedido("j-novo", "joao", wa, "NEW", em = at("09:09"))
        assertTrue(runCatching { acoes.religarELimpar(wa, "maria", now, vista) }.exceptionOrNull() is PedidosMudaram)
        assertEquals("joao", dono("j-entregue")); assertEquals("joao", dao.messagingBinding(wa)?.clientId)
        assertTrue(acoes.religarELimpar(wa, "maria", now, acoes.pedidosDaTroca(wa, "maria"))); assertEquals("maria", dono("j-novo"))
    }

    /** Conversa ainda sem cadastro: não há pedido a passar, mas o que a dona leu sobre a escolhida também vale. */
    @Test fun `the orders the chosen client made by another conversation are part of what was read`() = runBlocking {
        cenario(); conversa(wa, null); assertEquals(PedidosDaTroca(doEscolhido = 1), acoes.pedidosDaTroca(wa, "maria"))
        assertTrue(runCatching { acoes.religarELimpar(wa, "maria", now, PedidosDaTroca()) }.exceptionOrNull() is PedidosMudaram); assertNull(dao.messagingBinding(wa)?.clientId)
        assertTrue(acoes.religarELimpar(wa, "maria", now, acoes.pedidosDaTroca(wa, "maria"))); assertEquals("maria", dao.messagingBinding(wa)?.clientId)
    }

    @Test fun `a refused link moves nothing`() = runBlocking {
        cenario(); conversa(outra, "maria"); assertFalse(ligar("maria")); assertFalse(ligar("nao-existe")); assertEquals("joao", dono("j-aberto")); assertTrue(marcas().isEmpty())
    }

    private suspend fun separar(em: Long = now + 1, vista: PedidosAoSeparar? = null) = ConversationBindings(db).separate(wa, em, vista)

    @Test fun `separating sends back what came by this conversation and leaves her own orders`() = runBlocking {
        cenario(); val joaoAntes = dao.client("joao"); val mariaAntes = dao.client("maria"); val antes = semDono(); val caixa = vendido(); assertTrue(ligar("maria"))
        pedido("m-pela-conversa", "maria", wa, nome = "Maria", em = at("08:00", "2026-11-30")); val esperado = semDono(); val caixaCheia = vendido()
        assertEquals(PedidosAoSeparar(listOf(VoltaDePedidos("joao", "João", listOf("j-entregue", "j-aberto"))), outros = 3), pedidosAoSeparar(db, wa))
        assertTrue(separar(vista = pedidosAoSeparar(db, wa))); assertNull(dao.messagingBinding(wa)?.clientId)
        assertEquals("joao", dono("j-entregue")); assertEquals("joao", dono("j-aberto")); for (p in listOf("m-casa", "m-outra", "m-pela-conversa")) assertEquals(p, "maria", dono(p))
        assertEquals(joaoAntes, dao.client("joao")); assertEquals(mariaAntes, dao.client("maria")); assertEquals(esperado, semDono()); assertEquals(caixaCheia, vendido())
        assertTrue("os de antes também", semDono().containsAll(antes)); assertTrue(caixaCheia.keys.containsAll(caixa.keys)); assertTrue("sem marca sobrando", marcas().isEmpty())
    }

    @Test fun `after separating, Maria gets her real conversation and the orders of Joao are with Joao`() = runBlocking {
        cenario(); assertTrue(ligar("maria")); assertTrue(separar()); conversa(outra, null); assertTrue(ligar("maria", outra, now + 2))
        assertEquals("joao", dono("j-aberto")); assertEquals("joao", dono("j-entregue")); assertEquals("maria", dono("m-outra")); assertEquals("maria", dono("m-casa"))
        // O número passou a outra pessoa: ligar a conversa separada não leva pedido de ninguém.
        assertEquals(PedidosDaTroca(), acoes.pedidosDaTroca(wa)); assertTrue(ligar("jose", em = now + 3)); assertEquals("joao", dono("j-aberto")); assertEquals("joao", dono("j-entregue"))
    }

    @Test fun `with the record of origin removed the orders stay with Maria and nothing follows the conversation`() = runBlocking {
        cenario(); assertTrue(ligar("maria")); assertEquals(ResultadoRemocao.Removido, acoes.removerCliente("joao", now + 1)); val antes = semDono(); val caixa = vendido()
        assertEquals(PedidosAoSeparar(presos = listOf("j-entregue", "j-aberto"), nomeDosPresos = "João", outros = 2), pedidosAoSeparar(db, wa)); assertTrue(separar(now + 2))
        assertTrue("a marca não segue a conversa", marcas().none { it.id.startsWith("dono-anterior:") })
        // Ligada à Maria outra vez, e depois a quem tem o número agora: nada vai junto.
        assertTrue(ligar("maria", em = now + 3)); assertTrue(ligar("jose", em = now + 4)); conversa(outra, null); assertTrue(ligar("maria", outra, now + 5))
        for (p in listOf("j-entregue", "j-aberto", "m-casa", "m-outra")) assertEquals(p, "maria", dono(p)); assertEquals(antes, semDono()); assertEquals(caixa, vendido())
    }

    @Test fun `an erased record of origin does not receive orders back`() = runBlocking {
        cenario(); assertTrue(ligar("maria")); dao.saveClient(requireNotNull(dao.client("joao")).copy(name = "Cliente removido", anonymizedAt = now)); assertTrue(separar()); assertEquals("maria", dono("j-aberto"))
    }

    @Test fun `separating that fails in the middle or shows an old number changes nothing`() = runBlocking {
        cenario(); assertTrue(ligar("maria")); val vista = pedidosAoSeparar(db, wa); val eventos = marcas(); val clientes = listOf("joao", "maria").map { dao.client(it) }
        for (gatilho in listOf("DELETE ON order_events", "UPDATE OF lastOrderAt ON clients", "INSERT ON inbound_events")) {
            val sql = db.openHelper.writableDatabase; sql.execSQL("CREATE TRIGGER falha BEFORE $gatilho BEGIN SELECT RAISE(ABORT, 'no meio'); END")
            val falhou = runCatching { separar() }.isFailure; sql.execSQL("DROP TRIGGER falha"); assertTrue(gatilho, falhou)
            for (p in listOf("j-entregue", "j-aberto")) assertEquals("$gatilho $p", "maria", dono(p)); assertEquals(gatilho, "maria", dao.messagingBinding(wa)?.clientId)
            assertEquals(gatilho, eventos, marcas()); assertEquals(gatilho, clientes, listOf("joao", "maria").map { dao.client(it) })
        }
        pedido("m-novo", "maria", wa, "NEW", nome = "Maria"); assertTrue(runCatching { separar(vista = vista) }.exceptionOrNull() is PedidosMudaram)
        assertEquals("maria", dono("j-aberto")); assertEquals("maria", dao.messagingBinding(wa)?.clientId); assertTrue(separar(vista = pedidosAoSeparar(db, wa))); assertEquals("joao", dono("j-aberto"))
    }

    @Test fun `separating a conversation without exchanged orders is as always`() = runBlocking {
        cenario(); assertEquals(PedidosAoSeparar(), pedidosAoSeparar(db, wa)); assertTrue(separar()); assertEquals("joao", dono("j-aberto")); assertEquals("joao", dono("j-entregue"))
    }

    /** Bloquear não é dizer que a ligação estava errada: a conversa continua do mesmo cliente. */
    @Test fun `blocking and unblocking keep the orders where they are`() = runBlocking {
        cenario(); assertTrue(ligar("maria")); val b = ConversationBindings(db); assertTrue(b.block(wa)); assertEquals("maria", dono("j-aberto")); assertTrue(b.unblock(wa, now + 5)); assertEquals("maria", dono("j-aberto"))
    }

    @Test fun `putting a delivered order back in the queue keeps the way back`() = runBlocking {
        cenario(); assertTrue(ligar("maria")); assertTrue(OrderStore(db).voltarParaAFila("j-entregue", now + 5) is StatusChangeResult.Moved); assertTrue(ligar("joao", em = now + 6)); assertEquals("joao", dono("j-entregue"))
    }

    @Test fun `a backup made after the exchange restores the way back, and an erased person stays erased`() = runBlocking {
        cenario(); assertTrue(ligar("maria")); val copia = LocalDataTransfer(db, now = { now + 1_000 }).exportJson()
        // A versão anterior recusa a cópia inteira se o tipo do evento não estiver nesta lista, e o identificador repetir.
        val tiposAntigos = setOf("ORDER_CREATED", "ORDER_ACCEPTED", "ORDER_DISPATCHED", "ORDER_DELIVERED", "ORDER_CANCELLED", "CLIENT_ERASED")
        val trocas = marcas().filter { it.id.startsWith("dono-anterior:") }; assertEquals(2, trocas.size); assertTrue(trocas.all { it.kind in tiposAntigos && it.orderId != null })
        val nova = banco()
        try {
            LocalDataTransfer(nova, now = { now + 2_000 }).restoreJson(copia); assertEquals("maria", nova.orders().order("j-aberto")?.clientId)
            assertTrue(ClientesAcoes(nova).religarELimpar(wa, "joao", now + 3_000)); assertEquals("joao", nova.orders().order("j-aberto")?.clientId); assertEquals("maria", nova.orders().order("m-outra")?.clientId)
        } finally { nova.close() }
        // Apagado neste celular depois da cópia: voltar a cópia não ressuscita os pedidos que estavam com a Maria.
        RoomCustomerRepository(db).eraseClientByOwner("joao", now + 10); LocalDataTransfer(db, now = { now + 4_000 }).restoreJson(copia); limpo("j-entregue"); assertEquals("maria", dono("m-casa"))
    }

    @Test fun `ids with odd characters still lead back to the right record`() = runBlocking {
        dao.saveClient(joao.copy(id = "a|de:b|por:c")); dao.saveClient(joao.copy(id = "a")); dao.saveClient(maria); conversa(wa, "a|de:b|por:c"); pedido("o|de:x", "a|de:b|por:c", wa)
        assertTrue(ligar("maria")); RoomCustomerRepository(db).eraseClientByOwner("a", now + 1); assertEquals("maria", dono("o|de:x"))
        assertTrue(ligar("a|de:b|por:c", em = now + 2)); assertEquals("a|de:b|por:c", dono("o|de:x")); assertTrue(marcas().none { it.id.startsWith("dono-anterior:") })
    }
}
