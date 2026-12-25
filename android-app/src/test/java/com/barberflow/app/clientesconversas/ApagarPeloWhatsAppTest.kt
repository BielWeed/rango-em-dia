package com.barberflow.app.clientesconversas

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.LocalDataTransfer
import com.barberflow.app.adega.data.OrderEntity
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.RoomCustomerRepository
import com.barberflow.app.adega.data.cadastroParaConferir
import com.barberflow.app.adega.data.toDomain
import com.barberflow.app.adega.domain.CashierDay
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.testOrderEntity
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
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
 * O cliente manda APAGAR: some o cadastro da conversa e os pedidos feitos por ela. Pedido que mudou de cadastro por OUTRA conversa não se
 * apaga, e o cadastro que sobrar fica anotado para a casa conferir. Só nomes e telefones inventados.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ApagarPeloWhatsAppTest {
    private lateinit var db: AppDatabase
    private val zone: ZoneId = ZoneId.of("America/Sao_Paulo")
    private val doJoao = "wa:" + "3".repeat(64)
    private val daMaria = "wa:" + "4".repeat(64)
    private val joaoNova = "wa:" + "5".repeat(64)
    private val now = at("09:10")
    private val apagou = now + 60_000L
    private val dao get() = db.dao()
    private var numero = 1

    private fun at(hhmm: String, day: String = "2026-12-20"): Long = LocalDateTime.parse("${day}T$hhmm:00").atZone(zone).toInstant().toEpochMilli()
    private fun banco() = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java).build()

    @Before fun setUp() { db = banco() }
    @After fun tearDown() = db.close()

    private suspend fun conversa(id: String, dono: String, blocked: Boolean = false) =
        dao.saveMessagingBinding(MessagingBindingEntity(id, "Contato", dono, blocked, at("09:00"), at("08:00"), lastProcessedAt = at("08:30"), blocked = blocked))

    private suspend fun pedido(id: String, dono: String, conversa: String?, status: String, nome: String, em: Long) = db.orders().insertOrder(
        testOrderEntity(id, numero++, clientId = dono, status = status, createdAt = em)
            .copy(conversationId = conversa, customerNameSnapshot = nome, customerPhoneSnapshot = "34900000000", deliveryAddress = "Rua Sigilosa, 1", acceptedAt = em, deliveredAt = em.takeIf { status == "DELIVERED" }),
    )

    private val deles = listOf("j-entregue", "j-aberto")
    private val dela = listOf("m-casa", "m-entregue", "m-aberto")

    /** João pediu pela conversa dele; Maria pediu pela dela e no balcão. */
    private suspend fun cenario() {
        dao.saveClient(ClientEntity("joao", "João W", "", "whatsapp", nameConfirmed = true, savedAddress = "Rua do João, 1", createdAt = 1L, lastOrderAt = at("08:40")))
        dao.saveClient(ClientEntity("maria", "Maria", "34998112020", null, nameConfirmed = true, savedAddress = "Rua da Maria, 2", lastOrderAt = at("08:50")))
        pedido("m-casa", "maria", null, "DELIVERED", "Maria", at("11:00", "2026-12-01"))
        pedido("m-entregue", "maria", daMaria, "DELIVERED", "Maria", at("08:20")); pedido("m-aberto", "maria", daMaria, "ACCEPTED", "Maria", at("08:50"))
        pedido("j-entregue", "joao", doJoao, "DELIVERED", "João W", at("08:30")); pedido("j-aberto", "joao", doJoao, "ACCEPTED", "João W", at("08:40"))
        conversa(doJoao, "joao")
    }

    /** A casa ligou a conversa do João à Maria, e os pedidos dele passaram para ela. */
    private suspend fun trocado() { cenario(); assertTrue(ClientesAcoes(db).religarELimpar(doJoao, "maria", now)); for (p in deles) assertEquals("maria", pedidoDe(p).clientId) }

    /** Caso B: a conversa do João está bloqueada, e a Maria escreve pela dela. */
    private suspend fun casoB() { trocado(); conversa(doJoao, "maria", blocked = true); conversa(daMaria, "maria") }

    /** Caso C: o João escreve por outra conversa, com um pedido feito por ela. */
    private suspend fun casoC() { trocado(); conversa(joaoNova, "joao"); pedido("j-novo", "joao", joaoNova, "DELIVERED", "João W", at("09:05")) }

    private suspend fun pedidoDe(id: String, em: AppDatabase = db): OrderEntity = requireNotNull(em.orders().order(id))
    private suspend fun pedidos(ids: List<String>, em: AppDatabase = db) = ids.map { pedidoDe(it, em) }
    private suspend fun eventos(em: AppDatabase = db) = em.orders().recentEventsFlow().first()
    private suspend fun aConferir(em: AppDatabase = db) = eventos(em).mapNotNull { it.cadastroParaConferir() }
    private suspend fun todos() = (db.orders().openOrdersFlow().first() + db.orders().ordersSinceFlow(0L).first()).distinctBy { it.id }.sortedBy { it.id }
    private suspend fun caixa(em: AppDatabase = db) = em.orders().ordersSinceFlow(0L).first().map { it.toDomain() }.filter { it.status.countsInCashier }
        .groupBy { CashierDay.businessDate(it.createdAt, zone) }.mapValues { (_, l) -> l.sumOf { it.totalCents } to l.groupBy { it.paymentMethod }.mapValues { (_, p) -> p.sumOf { it.totalCents } } }

    /** O vendido do dia e o caixa são os mesmos antes e depois. */
    private suspend fun apagar(cliente: String, conversa: String) {
        val antes = caixa(); RoomCustomerRepository(db).eraseClient(cliente, apagou, conversa); assertEquals("vendido e caixa", antes, caixa()); assertNotNull(dao.client(cliente)?.anonymizedAt)
    }

    private suspend fun terminar(p: String) {
        OrderStore(db).moveStatus(p, OrderStatus.OUT_FOR_DELIVERY, apagou + 60_000); OrderStore(db).moveStatus(p, OrderStatus.DELIVERED, apagou + 120_000)
    }

    private fun limpo(o: OrderEntity) {
        assertNull(o.id, o.clientId); assertNull(o.id, o.conversationId); assertEquals(o.id, "", o.deliveryAddress); assertEquals(o.id, "", o.customerPhoneSnapshot); assertEquals(o.id, "Cliente removido", o.customerNameSnapshot)
    }

    @Test fun `orders that came by another conversation go back whole before the record is erased`() = runBlocking {
        cenario(); val inteiros = pedidos(deles); val joao = dao.client("joao"); db.close(); db = banco(); numero = 1
        casoB(); apagar("maria", daMaria)
        assertEquals("com nome, telefone e endereço", inteiros, pedidos(deles)); assertEquals(joao, dao.client("joao")); assertEquals(listOf("joao"), aConferir())
        limpo(pedidoDe("m-casa")); limpo(pedidoDe("m-entregue")); assertEquals("", dao.client("maria")?.phone); assertTrue(eventos().none { it.id.startsWith("dono-anterior:") })
        terminar("j-aberto"); terminar("m-aberto"); limpo(pedidoDe("m-aberto"))
        pedidoDe("j-aberto").let { assertEquals("DELIVERED", it.status); assertEquals("joao", it.clientId); assertEquals("Rua Sigilosa, 1", it.deliveryAddress); assertEquals("João W", it.customerNameSnapshot) }
    }

    @Test fun `orders that left by another conversation stay with who has them`() = runBlocking {
        casoC(); val comEla = pedidos(deles + dela); val maria = dao.client("maria"); apagar("joao", joaoNova)
        assertEquals(comEla, pedidos(deles + dela)); assertEquals(maria, dao.client("maria")); limpo(pedidoDe("j-novo")); assertEquals(listOf("maria"), aConferir())
        terminar("j-aberto"); assertEquals("maria", pedidoDe("j-aberto").clientId); assertEquals("Rua Sigilosa, 1", pedidoDe("j-aberto").deliveryAddress)
    }

    @Test fun `the conversation that asked erases its record and its orders, and the old record waits for the house`() = runBlocking {
        trocado(); val joao = dao.client("joao"); apagar("maria", doJoao)
        limpo(pedidoDe("j-entregue")); limpo(pedidoDe("m-entregue")); assertEquals(joao, dao.client("joao")); assertEquals(listOf("joao"), aConferir()); terminar("j-aberto"); limpo(pedidoDe("j-aberto"))
        val e = eventos().single { it.cadastroParaConferir() != null }; assertEquals(apagou, e.occurredAt)
        assertFalse("não diz quem pediu", "maria" in e.id.lowercase() || doJoao in e.id || daMaria in e.id)
    }

    @Test fun `a client without exchanged orders is erased as always and nothing is left to check`() = runBlocking {
        suspend fun depois(conversa: String?): List<Any?> {
            db.close(); db = banco(); numero = 1; cenario(); conversa(daMaria, "maria"); RoomCustomerRepository(db).eraseClient("maria", apagou, conversa); assertEquals(emptyList<String>(), aConferir())
            return listOf(todos(), dao.client("maria"), dao.client("joao"), dao.messagingBinding(daMaria), dao.messagingBinding(doJoao))
        }
        assertEquals(depois(null), depois(daMaria)); limpo(pedidoDe("m-entregue")); assertEquals(1, eventos().size)
    }

    /** "Apagar dados" da dona: ela viu a conta e confirmou. */
    @Test fun `the owner erasing still takes everything she was told about`() = runBlocking {
        casoB(); val antes = caixa(); RoomCustomerRepository(db).eraseClientByOwner("maria", apagou); for (p in listOf("j-entregue", "m-entregue")) limpo(pedidoDe(p)); assertEquals(antes, caixa()); assertEquals(emptyList<String>(), aConferir())
        db.close(); db = banco(); numero = 1; casoC(); RoomCustomerRepository(db).eraseClientByOwner("joao", apagou); limpo(pedidoDe("j-entregue")); assertEquals("joao", pedidoDe("j-aberto").clientId); assertEquals(emptyList<String>(), aConferir())
    }

    private suspend fun copia() = LocalDataTransfer(db, now = { apagou + 1_000 }).exportJson()
    private suspend fun restaurar(json: String, em: AppDatabase = db) = LocalDataTransfer(em, now = { apagou + 2_000 }).restoreJson(json)
    private suspend fun retrato() = listOf(todos(), dao.client("joao"), dao.client("maria"), aConferir(), caixa())

    @Test fun `restoring a backup made before the erasure gives the same result, twice`() = runBlocking {
        for (caso in listOf("B", "C")) {
            db.close(); db = banco(); numero = 1
            if (caso == "B") casoB() else casoC(); val anterior = copia(); if (caso == "B") apagar("maria", daMaria) else apagar("joao", joaoNova); val certo = retrato()
            repeat(2) { restaurar(anterior); assertEquals("$caso, vez ${it + 1}", certo, retrato()) }
            // A cópia feita depois também leva por onde ele pediu.
            val posterior = copia(); val outroCelular = banco(); restaurar(posterior, outroCelular); assertEquals(caso, pedidos(deles), pedidos(deles, outroCelular)); assertEquals(caso, aConferir(), aConferir(outroCelular)); outroCelular.close()
        }
    }

    /** "Apagar tudo do aparelho" não esquece por onde cada um pediu: a cópia antiga, trazida depois, não apaga nem puxa pedido de outra pessoa. */
    @Test fun `erasing the whole device between the erasure and the restore changes nothing`() = runBlocking {
        for (caso in listOf("B", "C")) {
            db.close(); db = banco(); numero = 1
            if (caso == "B") casoB() else casoC(); val anterior = copia(); if (caso == "B") apagar("maria", daMaria) else apagar("joao", joaoNova); val certo = retrato()
            repeat(2) {
                LocalDataTransfer(db).erase(); assertEquals(emptyList<OrderEntity>(), todos()); assertEquals("só por onde pediu", 1, eventos().size)
                restaurar(anterior); assertEquals("$caso, vez ${it + 1}", certo, retrato())
            }
        }
    }

    @Test fun `a backup from before the exchange keeps what the house still has to check`() = runBlocking {
        cenario(); val muitoAntes = copia(); db.close(); db = banco(); numero = 1; casoB(); apagar("maria", daMaria); restaurar(muitoAntes)
        assertEquals(listOf("joao"), aConferir()); assertEquals("joao", pedidoDe("j-aberto").clientId); limpo(pedidoDe("m-entregue"))
    }

    @Test fun `without knowing by which conversation, restoring works as before`() = runBlocking {
        casoB(); val anterior = copia(); RoomCustomerRepository(db).eraseClient("maria", apagou); restaurar(anterior); limpo(pedidoDe("j-entregue")); assertEquals(emptyList<String>(), aConferir())
    }

    /** O tipo e os campos são os que a versão anterior já lê, e a linha não aponta para pedido que ela não ache. */
    @Test fun `what waits for the house goes in the backup in a way the previous version accepts`() = runBlocking {
        casoB(); apagar("maria", daMaria); val linhas = JSONObject(copia()).getJSONObject("tables").getJSONArray("order_events")
        val daCasa = (0 until linhas.length()).map { linhas.getJSONObject(it) }.filter { it.getString("kind") == "CLIENT_ERASED" }
        assertEquals(2, daCasa.size); for (l in daCasa) { assertEquals(setOf("id", "kind", "orderId", "occurredAt"), l.keys().asSequence().toSet()); assertTrue(l.isNull("orderId")); assertTrue(l.getString("id").isNotBlank()); assertFalse("João" in l.toString() || "Maria" in l.toString()) }
    }

    @Test fun `dying in the middle changes nothing at all`() = runBlocking {
        for (caso in listOf("A", "B", "C")) {
            db.close(); db = banco(); numero = 1; when (caso) { "A" -> trocado(); "B" -> casoB(); else -> casoC() }
            suspend fun tudo() = listOf(retrato(), eventos(), dao.messagingBinding(doJoao), dao.messagingBinding(daMaria), dao.messagingBinding(joaoNova), db.adegaCustomers().erasedClients())
            val antes = tudo(); val cliente = if (caso == "C") "joao" else "maria"; val por = mapOf("A" to doJoao, "B" to daMaria, "C" to joaoNova).getValue(caso)
            val passos = listOf("UPDATE ON orders", "UPDATE OF anonymizedAt ON clients", "INSERT ON order_events", "UPDATE ON messaging_bindings", "INSERT ON erased_clients") + if (caso == "B") listOf("DELETE ON order_events", "UPDATE OF lastOrderAt ON clients") else emptyList()
            for (passo in passos) {
                val sql = db.openHelper.writableDatabase; sql.execSQL("CREATE TRIGGER falha BEFORE $passo BEGIN SELECT RAISE(ABORT, 'no meio'); END")
                val falhou = runCatching { RoomCustomerRepository(db).eraseClient(cliente, apagou, por) }.isFailure; sql.execSQL("DROP TRIGGER falha")
                assertTrue("$caso $passo", falhou); assertEquals("$caso $passo", antes, tudo())
            }
            apagar(cliente, por); assertEquals(1, aConferir().size)
        }
    }
}
