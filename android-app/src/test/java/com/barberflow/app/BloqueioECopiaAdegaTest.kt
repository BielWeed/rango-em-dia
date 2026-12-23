package com.barberflow.app

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.data.RoomCustomerRepository
import com.barberflow.app.adega.domain.EraseResult
import com.barberflow.app.clientesconversas.ClientesAcoes
import com.barberflow.app.clientesconversas.FiltroClientes
import com.barberflow.app.clientesconversas.RoboAgora
import com.barberflow.app.clientesconversas.montarClientes
import com.barberflow.app.clientesconversas.montarDetalhe
import com.barberflow.app.contatos.ContatoCelular
import com.barberflow.app.contatos.ContatosEscolhas
import com.barberflow.app.contatos.ContatosFonte
import com.barberflow.app.contatos.ContatosImportacao
import com.barberflow.app.contatos.ContatosTextos
import com.barberflow.app.contatos.EscolhaContato
import com.barberflow.app.contatos.FonteDeContatos
import com.barberflow.app.contatos.LeituraContatos
import com.barberflow.app.contatos.NumeroContato
import com.barberflow.app.contatos.OrigemCliente
import com.barberflow.app.contatos.ResultadoDesfazer
import com.barberflow.app.contatos.ResultadoGravacao
import com.barberflow.app.contatos.TipoEscolha
import com.barberflow.app.contatos.encodeOrigem
import com.barberflow.app.contatos.lerAgendaParaReconhecer
import com.barberflow.app.contatos.preBlockId
import com.barberflow.app.contatos.reconhecerContatos
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.InboundEventEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.messaging.ConversationBindings
import com.barberflow.app.messaging.FakeMessagingAdapter
import com.barberflow.app.messaging.OperationalBatch
import com.barberflow.app.messaging.OperationalEvent
import com.barberflow.app.messaging.OperationalIdentitySource
import com.barberflow.app.messaging.OperationalMessageProcessor
import com.barberflow.app.messaging.PAUSE_AUTO_RESUME_MS
import com.barberflow.app.messaging.adegaRoomEngine
import com.barberflow.app.messaging.seedAdegaCatalog
import com.barberflow.app.testOrderEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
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
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.time.Instant
import java.time.ZoneId

/**
 * O pacote de bloqueio e de cópia de segurança (porte do Barber Flow 0.5.43) pelas regras que só a Adega tem: cliente apagado
 * pela LGPD continua apagado, pedido não muda de dono, o desfazer nunca solta conversa que não dá para provar, e a cópia
 * feita pela 0.4.3 e pela 0.4.4 (sem as escolhas da dona) continua restaurando. Só nomes do elenco inventado.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class BloqueioECopiaAdegaTest {
    private lateinit var db: AppDatabase
    private val fake = FakeMessagingAdapter()
    private var fonteDoApp: ContatosFonte? = null

    private val t0 = Instant.parse("2026-09-16T12:00:00Z").toEpochMilli()
    private val exportNow = t0 + 5 * 60_000L
    private val restoreNow = exportNow + 5 * 60_000L
    private val depoisDeUmaHora = restoreNow + PAUSE_AUTO_RESUME_MS + 60_000L
    private val chat = "wa:" + "a".repeat(64)
    private val chat2 = "wa:" + "b".repeat(64)

    private val bruno = ContatoCelular(41L, "k-bruno", "Bruno Lima", listOf(NumeroContato("(34) 99333-4444", null, 2, null)))

    private inner class Agenda(private vararg val contatos: ContatoCelular) : ContatosFonte {
        override suspend fun ler(): LeituraContatos = LeituraContatos.Lidos(contatos.toList(), truncado = false)
    }

    @Before fun setUp() = runBlocking {
        fonteDoApp = FonteDeContatos.atual
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        db.dao().saveSettings(BotSettingsEntity(paused = false))
        seedAdegaCatalog(db)
    }

    @After fun tearDown() {
        FonteDeContatos.atual = fonteDoApp
        db.close()
    }

    private fun copia(now: Long = exportNow): String = runBlocking { LocalDataTransfer(db, now = { now }).exportJson() }

    private fun restaurar(json: String, now: Long = restoreNow) = runBlocking {
        LocalDataTransfer(db, now = { now }).restoreJson(json)
    }

    private fun escreve(id: String, nome: String, chave: String, hora: Long, own: Boolean = false) = runBlocking {
        OperationalMessageProcessor(db, fake, { true }, now = { hora }, conversationEngine = adegaRoomEngine()).process(
            OperationalBatch(id, OperationalIdentitySource.SHORTCUT, nome, listOf(OperationalEvent(chave, "oi", hora, own))),
        )
    }

    private suspend fun clienteDosContatos(id: String, nome: String, telefone: String) = db.dao().saveClient(
        ClientEntity(id, nome, telefone, source = encodeOrigem(OrigemCliente.Contatos(nome)), nameConfirmed = false),
    )

    private fun marcador(chave: String, nome: String) = MessagingBindingEntity(
        preBlockId(chave), nome, null, paused = true, lastSeenAt = 0L, blocked = true, pausedAt = 0L,
    )

    private fun binding(id: String) = runBlocking { db.dao().messagingBinding(id) }

    private fun pedidos() = runBlocking { db.orders().ordersBetween(0L, Long.MAX_VALUE).map { it.id to it.clientId } }

    // ---- O que a cópia guarda das escolhas da dona

    @Test fun `a separated conversation is still not linked to the imported contact after a restore`() = runBlocking {
        FonteDeContatos.atual = Agenda(bruno)
        clienteDosContatos("bruno", "Bruno Lima", "34 99333-4444")
        db.dao().saveMessagingBinding(MessagingBindingEntity(chat, "Bruno Lima", "bruno", paused = false, lastSeenAt = t0))
        assertTrue(ConversationBindings(db).separate(chat, t0 + 5_000L))

        restaurar(copia())
        escreve(chat, "Bruno Lima", "depois", depoisDeUmaHora)

        assertNotEquals("o endereço e a maioridade do Bruno não vão para a conversa separada", "bruno", binding(chat)?.clientId)
        assertEquals("o robô começa do zero", "ASK_NAME", db.dao().conversation(chat)?.step)
        val brunoDepois = requireNotNull(db.dao().client("bruno"))
        assertNull(brunoDepois.age18ConfirmedAt)
        assertNull(brunoDepois.lgpdNoticeShownAt)
    }

    @Test fun `a conversation only the owner had called is still recognised after a restore`() = runBlocking {
        FonteDeContatos.atual = Agenda(bruno)
        clienteDosContatos("bruno", "Bruno Lima", "34 99333-4444")
        escreve(chat, "Bruno Lima", "dona", t0, own = true)
        assertNull(binding(chat)?.clientId)

        restaurar(copia())
        escreve(chat, "Bruno Lima", "cliente", depoisDeUmaHora)

        assertEquals("bruno", binding(chat)?.clientId)
        assertEquals("sem segundo cadastro", 1, db.dao().clients().first().size)
    }

    @Test fun `an unblock made by hand still beats the older block by name after a restore`() = runBlocking {
        db.dao().saveMessagingBinding(marcador("lookup-diego", "Diego Costa"))
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(chat, "Diego Costa", null, paused = true, lastSeenAt = t0, blocked = true, pausedAt = 0L),
        )
        assertTrue(ConversationBindings(db).unblock(chat, t0 + 1_000L))

        restaurar(copia())
        escreve(chat, "Diego Costa", "oi-depois", depoisDeUmaHora)

        assertFalse("a dona desbloqueou: continua atendido", requireNotNull(binding(chat)).blocked)
        assertNotNull("o bloqueio por nome continua para o outro número", binding(preBlockId("lookup-diego")))
    }

    @Test fun `unblocking a marker by hand drops the marks that belonged to it`() = runBlocking {
        val id = preBlockId("lookup-carlos")
        db.dao().saveMessagingBinding(marcador("lookup-carlos", "Carlos Mendes"))
        db.dao().insertEvent(InboundEventEntity("varios:$id", t0))
        db.dao().insertEvent(InboundEventEntity("marcado:$id", t0))

        assertTrue(ConversationBindings(db).unblock(id, t0 + 1_000L))

        assertEquals(0, db.dao().inboundEventCount("varios:$id"))
        assertEquals(0, db.dao().inboundEventCount("marcado:$id"))
    }

    // ---- Cópia de 0.4.3 e 0.4.4, e cliente apagado

    @Test fun `a copy made by 0_4_3 or 0_4_4 still restores with its orders on the same owners`() = runBlocking {
        db.dao().saveClient(ClientEntity("bruno", "Bruno Lima", "34 99333-4444", savedAddress = "Rua das Flores, 120"))
        db.dao().saveClient(ClientEntity("carlos", "Carlos Mendes", "34 99111-2222"))
        db.orders().insertOrder(testOrderEntity("o1", clientId = "bruno"))
        db.dao().saveMessagingBinding(MessagingBindingEntity(chat, "Bruno Lima", "bruno", paused = false, lastSeenAt = t0))
        assertTrue(RoomCustomerRepository(db).eraseClient("carlos", t0) is EraseResult.Erased)
        // A 0.4.3 e a 0.4.4 não gravavam `ownerMarks`; as tabelas são as mesmas.
        val antiga = JSONObject(copia()).apply { remove("ownerMarks") }.toString()
        val pedidosAntes = pedidos()

        restaurar(antiga)

        assertEquals(listOf("o1" to "bruno"), pedidosAntes)
        assertEquals(pedidosAntes, pedidos())
        assertEquals("bruno", binding(chat)?.clientId)
        assertEquals("Rua das Flores, 120", db.dao().client("bruno")?.savedAddress)
        assertNotNull(db.dao().client("carlos")?.anonymizedAt)
    }

    @Test fun `restoring a copy made before the erasure never brings the erased client back, marks included`() = runBlocking {
        FonteDeContatos.atual = Agenda(bruno)
        clienteDosContatos("bruno", "Bruno Lima", "34 99333-4444")
        db.orders().insertOrder(testOrderEntity("o1", clientId = "bruno", status = "DELIVERED"))
        escreve(chat2, "Bruno Lima", "dona", t0, own = true)
        db.dao().saveMessagingBinding(MessagingBindingEntity(chat, "Bruno Lima", "bruno", paused = false, lastSeenAt = t0))
        assertTrue(ConversationBindings(db).separate(chat, t0 + 5_000L))
        val anterior = copia()
        assertTrue(RoomCustomerRepository(db).eraseClient("bruno", t0 + 6_000L) is EraseResult.Erased)

        restaurar(anterior)

        val apagado = requireNotNull(db.dao().client("bruno"))
        assertNotNull(apagado.anonymizedAt)
        assertEquals("", apagado.phone)
        assertNull(apagado.savedAddress)
        escreve(chat2, "Bruno Lima", "cliente", depoisDeUmaHora)
        escreve(chat, "Bruno Lima", "cliente-2", depoisDeUmaHora + 1_000L)
        assertNotEquals("bruno", binding(chat2)?.clientId)
        assertNotEquals("bruno", binding(chat)?.clientId)
        // O APAGAR solta o pedido fechado do cliente: ele continua existindo, sem cliente e sem os dados dele.
        val pedido = db.orders().ordersBetween(0L, Long.MAX_VALUE).single()
        assertEquals("o1", pedido.id)
        assertNull(pedido.clientId)
        assertEquals("", pedido.customerPhoneSnapshot)
        assertEquals("", pedido.deliveryAddress)
        assertNotEquals("Cliente Sigiloso", pedido.customerNameSnapshot)
    }

    // ---- Arquivo que não abre

    @Test fun `a file that cannot be read says so, pauses nothing and changes nothing`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db.dao().saveClient(ClientEntity("bruno", "Bruno Lima", "34 99333-4444"))
        val falhaNoMeio = object : InputStream() {
            override fun read(): Int = throw IOException("cartão removido")
        }
        val aberturas: List<() -> InputStream?> = listOf({ null }, { throw SecurityException("permissão revogada") }, { falhaNoMeio })
        for (abrir in aberturas) {
            var pausou = false
            val erro = runCatching {
                restoreBackupFromUri(
                    context = context,
                    db = db,
                    uri = Uri.parse("content://teste/copia"),
                    openInputStream = { _, _ -> abrir() },
                    pauseBeforeWrite = { pausou = true },
                )
            }.exceptionOrNull()
            assertEquals(
                "Não foi possível ler o arquivo escolhido. Nada foi alterado.",
                (erro as? BackupValidationException)?.userMessage,
            )
            assertFalse(pausou)
        }
        assertEquals("Bruno Lima", db.dao().client("bruno")?.name)
    }

    @Test fun `the copy takes the owner marks and never a message key, and a broken mark list changes nothing`() = runBlocking {
        db.dao().insertEvent(InboundEventEntity("solta:$chat", 1_234L))
        db.dao().insertEvent(InboundEventEntity("chave-de-mensagem-do-cliente", 1_235L))
        db.dao().insertEvent(InboundEventEntity("solta;falso", 1_236L))

        val json = copia()

        val marcas = JSONObject(json).getJSONArray("ownerMarks")
        assertEquals(1, marcas.length())
        assertEquals("solta:$chat", marcas.getJSONObject(0).getString("key"))
        assertFalse(json.contains("chave-de-mensagem-do-cliente"))
        val quebradas = listOf<Any>(
            "texto",
            JSONArray().put(JSONObject().put("key", "solta:$chat")),
            JSONArray().put(JSONObject().put("key", "solta:$chat").put("at", -1L)),
        )
        for (valor in quebradas) {
            val estragada = JSONObject(json).put("ownerMarks", valor).toString()
            val erro = runCatching { restaurar(estragada) }.exceptionOrNull() as? BackupValidationException
            assertEquals(BackupValidationError.CORRUPTED_DATA, erro?.error)
        }
        assertEquals(1, db.dao().inboundEventCount("chave-de-mensagem-do-cliente"))
    }

    // ---- Desbloquear à mão

    @Test fun `a manual unblock is not undone when the name of the conversation changes`() = runBlocking {
        val bindings = ConversationBindings(db)
        db.dao().saveMessagingBinding(marcador("lookup-diego", "Diego Costa"))
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(chat, "+55 34 99333-4444", null, paused = true, lastSeenAt = t0, blocked = true, pausedAt = 0L),
        )
        assertTrue(bindings.unblock(chat, t0 + 1_000L))

        bindings.observe(chat, "Diego Costa", t0 + 2_000L)

        assertFalse("a escolha mais nova é a da dona", requireNotNull(binding(chat)).blocked)
    }

    @Test fun `unblocking one person never frees another with the same name blocked through the contacts`() = runBlocking {
        val outro = preBlockId("lookup-diego-2")
        db.dao().saveMessagingBinding(marcador("lookup-diego-2", "Diego Costa"))
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(chat, "Diego Costa", null, paused = true, lastSeenAt = t0, blocked = true, pausedAt = 0L),
        )

        assertEquals(1, ClientesAcoes(db).desbloquear(listOf(chat, outro), t0 + 1_000L))

        assertFalse(requireNotNull(binding(chat)).blocked)
        assertNotNull("quem ainda não escreveu continua bloqueado", binding(outro))
    }

    @Test fun `a registered customer saved with the same name as a blocked contact is not blocked in his place`() = runBlocking {
        val bloqueado = ContatoCelular(1L, "k-carlos-bloq", "Carlos Mendes", listOf(NumeroContato("(34) 99111-1111", null, 2, null)))
        val fregues = ContatoCelular(2L, "k-carlos-fregues", "Carlos Mendes", listOf(NumeroContato("(34) 99877-2222", null, 2, null)))
        FonteDeContatos.atual = Agenda(bloqueado, fregues)
        db.dao().saveMessagingBinding(marcador(bloqueado.chave, "Carlos Mendes"))
        db.dao().saveClient(ClientEntity("fregues", "Carlos M.", "34 99877-2222"))
        db.dao().saveMessagingBinding(MessagingBindingEntity(chat, "+55 34 99877-2222", "fregues", paused = false, lastSeenAt = t0))

        ConversationBindings(db).observe(chat, "Carlos Mendes", t0 + 1_000L)

        assertFalse("o freguês continua atendido", requireNotNull(binding(chat)).blocked)
        assertNotNull("o bloqueio do outro Carlos não é gasto", binding(preBlockId(bloqueado.chave)))
    }

    // ---- Desfazer a importação (a Adega nunca solta a conversa que nasceu do marcador)

    @Test fun `undoing keeps the conversation born from the block and says only part comes back`() = runBlocking {
        val gustavo = ContatoCelular(
            31L, "k-gustavo", "Gustavo Reis",
            listOf(NumeroContato("(34) 99111-1111", null, 2, null), NumeroContato("(34) 99222-2222", null, 2, null)),
        )
        val importacao = ContatosImportacao(db, Agenda(gustavo), agora = { t0 })
        val reconhecido = reconhecerContatos(listOf(gustavo), emptyList(), emptyList(), truncado = false).single()
        val gravado = importacao.gravar(
            ContatosEscolhas(listOf(EscolhaContato(reconhecido, TipoEscolha.BLOQUEAR, numero = null)), emptyList()),
        ) as ResultadoGravacao.Gravado
        escreve(chat, "Gustavo Reis", "primeiro-numero", t0 + 1_000L)
        assertTrue(requireNotNull(binding(chat)).blocked)

        val efeito = (importacao.desfazer(gravado.recibo) as ResultadoDesfazer.Desfeito).efeito

        assertTrue("a conversa nascida do bloqueio não é solta", requireNotNull(binding(chat)).blocked)
        assertNull("o bloqueio do número que ainda não escreveu sai", binding(preBlockId("k-gustavo")))
        val texto = ContatosTextos.desfeitoTexto(efeito)
        assertTrue(texto, texto.contains("Gustavo Reis continua bloqueado em outra conversa"))
        assertTrue(texto, texto.contains("Desbloqueie em Clientes."))
    }

    // ---- Marca com hora absurda, telefone guardado pelo robô e a mesma pessoa em linhas separadas

    private fun contatoCom(chave: String, nome: String, vararg numeros: String) =
        ContatoCelular(chave.hashCode().toLong(), chave, nome, numeros.map { NumeroContato(it, null, 2, null) })

    private suspend fun bloquearNosContatos(vararg contatos: ContatoCelular): Pair<ContatosImportacao, ResultadoGravacao.Gravado> {
        val importacao = ContatosImportacao(db, Agenda(*contatos), agora = { t0 })
        val escolhas = reconhecerContatos(contatos.toList(), emptyList(), emptyList(), truncado = false)
            .map { EscolhaContato(it, TipoEscolha.BLOQUEAR, numero = null) }
        val gravado = importacao.gravar(ContatosEscolhas(escolhas, emptyList())) as ResultadoGravacao.Gravado
        return importacao to gravado
    }

    /** O toque em Desbloquear na linha de Bloqueados que tem [id]: quantas soltou e se a tela avisa que sobrou bloqueio. */
    private suspend fun tocarDesbloquear(id: String): Pair<Int, Boolean> {
        val clientes = db.clientesDao().allClients()
        val bindings = db.clientesDao().allMessagingBindings()
        val zona = ZoneId.of("America/Sao_Paulo")
        val linha = montarClientes(
            clients = clientes, bindings = bindings, sessions = emptyList(), now = t0, zone = zona, filtro = FiltroClientes.BLOQUEADOS,
        ).linhas.single { id in it.conversationIds }
        val ids = montarDetalhe(
            linha = linha, clients = clientes, bindings = bindings, sessions = emptyList(), now = t0, zone = zona, robo = RoboAgora.RESPONDE,
        ).desbloquearConversaIds
        val acoes = ClientesAcoes(db)
        var ligado = false
        val soltas = acoes.desbloquear(ids, t0 + 2_000L) { ligado = true }
        return soltas to (ligado || acoes.marcadorQueFicou(ids))
    }

    private suspend fun conversaPeloTelefone(id: String, rotulo: String, bloqueada: Boolean = false) = db.dao().saveMessagingBinding(
        MessagingBindingEntity(id, rotulo, null, paused = bloqueada, lastSeenAt = t0, blocked = bloqueada, pausedAt = 0L),
    )

    @Test fun `a mark with an absurd hour in the copy is ignored`() = runBlocking {
        val absurda = JSONArray().put(JSONObject().put("key", "solta:$chat").put("at", Long.MAX_VALUE))

        restaurar(JSONObject(copia()).put("ownerMarks", absurda).toString())

        assertEquals(0, db.dao().inboundEventCount("solta:$chat"))
    }

    @Test fun `the phone the robot kept on the conversation proves it is not the blocked person`() = runBlocking {
        val bloqueado = contatoCom("k-carlos-bloq", "Carlos Mendes", "(34) 99111-1111")
        val fregues = contatoCom("k-carlos-fregues", "Carlos Mendes", "(34) 99877-2222")
        FonteDeContatos.atual = Agenda(bloqueado, fregues)
        db.dao().saveMessagingBinding(marcador(bloqueado.chave, "Carlos Mendes"))
        // O cliente criado pelo robô nasce sem telefone: o número fica só na conversa.
        db.dao().saveClient(ClientEntity("fregues", "Carlos", ""))
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(chat, "~Carlos", "fregues", paused = false, lastSeenAt = t0, detectedPhone = "5534998772222"),
        )

        ConversationBindings(db).observe(chat, "Carlos Mendes", t0 + 1_000L)

        assertFalse("o freguês continua atendido", requireNotNull(binding(chat)).blocked)
        assertNotNull("o bloqueio do outro Carlos não é gasto", binding(preBlockId(bloqueado.chave)))
    }

    @Test fun `a homonym born blocked is freed alone and the really blocked person stays without an answer`() = runBlocking {
        val carlos = contatoCom("k-carlos-dois", "Carlos Mendes", "(34) 99111-1111", "(34) 99111-2222")
        bloquearNosContatos(carlos)
        escreve(chat, "Carlos Mendes", "homonimo", t0 + 1_000L)
        assertTrue(requireNotNull(binding(chat)).blocked)

        assertEquals(1 to true, tocarDesbloquear(chat))

        assertFalse(requireNotNull(binding(chat)).blocked)
        assertNotNull("o marcador fica", binding(preBlockId(carlos.chave)))
        escreve(chat2, "Carlos Mendes", "bloqueado-de-verdade", t0 + 3_000L)
        assertTrue(requireNotNull(binding(chat2)).blocked)
        assertTrue("sem resposta para o bloqueado", fake.sent.isEmpty())
    }

    @Test fun `a landline shared by two blocked contacts never frees one along with the other`() = runBlocking {
        val um = contatoCom("k-forn-um", "Fornecedor Um", "(34) 3212-0000", "(34) 99111-1111")
        val dois = contatoCom("k-forn-dois", "Fornecedor Dois", "(34) 3212-0000", "(34) 99222-2222")
        conversaPeloTelefone(chat, "+55 34 3212-0000")
        bloquearNosContatos(um, dois)
        assertTrue(requireNotNull(binding(chat)).blocked)

        assertEquals(1 to true, tocarDesbloquear(preBlockId(dois.chave)))
        assertNotNull(binding(preBlockId(um.chave)))
        assertTrue(requireNotNull(binding(chat)).blocked)

        assertEquals(1 to true, tocarDesbloquear(chat))
        assertNotNull("soltar o fixo não solta o outro contato", binding(preBlockId(um.chave)))
    }

    @Test fun `with three numbers the name row says something stayed and the phone row is still blocked`() = runBlocking {
        val gustavo = contatoCom("k-gustavo-linhas", "Gustavo Reis", "(34) 99111-1111", "(34) 99222-2222", "(34) 99333-3333")
        conversaPeloTelefone(chat, "Gustavo Reis")
        conversaPeloTelefone(chat2, "+55 34 99111-1111")
        bloquearNosContatos(gustavo)

        assertEquals(2 to true, tocarDesbloquear(chat))

        assertTrue(requireNotNull(binding(chat2)).blocked)
        escreve(chat2, "Gustavo Reis", "pelo-telefone", t0 + 3_000L)
        assertTrue(requireNotNull(binding(chat2)).blocked)
        assertTrue(fake.sent.isEmpty())
    }

    @Test fun `one person with two numbers takes a second tap and then both are answered`() = runBlocking {
        val gustavo = contatoCom("k-gustavo-dois", "Gustavo Reis", "(34) 99111-1111", "(34) 99222-2222")
        conversaPeloTelefone(chat, "+55 34 99111-1111")
        bloquearNosContatos(gustavo)

        assertEquals(1 to true, tocarDesbloquear(preBlockId(gustavo.chave)))
        assertTrue(requireNotNull(binding(chat)).blocked)
        assertEquals(1 to false, tocarDesbloquear(chat))

        escreve(chat, "Gustavo Reis", "numero-um", t0 + 10_000L)
        val depoisDoPrimeiro = fake.sent.size
        assertTrue("o primeiro número é respondido", depoisDoPrimeiro > 0)
        escreve(chat2, "Gustavo Reis", "numero-dois", t0 + 11_000L)
        assertTrue("o segundo número é respondido", fake.sent.size > depoisDoPrimeiro)
    }

    @Test fun `a contact with a single number is unblocked with no warning`() = runBlocking {
        val diego = contatoCom("k-diego-um", "Diego Costa", "(34) 99444-1111")
        val bruno = contatoCom("k-bruno-um", "Bruno Lima", "(34) 99555-1111")
        conversaPeloTelefone(chat, "+55 34 99444-1111")
        bloquearNosContatos(diego, bruno)

        assertEquals(1 to false, tocarDesbloquear(chat))
        assertEquals(1 to false, tocarDesbloquear(preBlockId(bruno.chave)))
    }

    @Test fun `a conversation the owner had blocked before the import is not released along with the contact`() = runBlocking {
        val bruno = contatoCom("k-bruno-dois", "Bruno Lima", "(34) 99555-1111", "(34) 99555-2222")
        conversaPeloTelefone(chat, "+55 34 99555-1111", bloqueada = true)
        bloquearNosContatos(bruno)

        assertEquals(1, ClientesAcoes(db).desbloquear(listOf(preBlockId(bruno.chave)), t0 + 1_000L))

        assertTrue("o bloqueio dela fica", requireNotNull(binding(chat)).blocked)
    }

    @Test fun `undoing with two numbers already born blocked keeps the block of the third as the screen says`() = runBlocking {
        val gustavo = contatoCom("k-gustavo-tres", "Gustavo Reis", "(34) 99111-1111", "(34) 99222-2222", "(34) 99333-3333")
        val (importacao, gravado) = bloquearNosContatos(gustavo)
        escreve(chat, "Gustavo Reis", "numero-um", t0 + 1_000L)
        escreve(chat2, "Gustavo Reis", "numero-dois", t0 + 2_000L)
        assertTrue(requireNotNull(binding(chat)).blocked)
        assertTrue(requireNotNull(binding(chat2)).blocked)

        val efeito = (importacao.desfazer(gravado.recibo) as ResultadoDesfazer.Desfeito).efeito

        assertNotNull("o terceiro número continua bloqueado", binding(preBlockId(gustavo.chave)))
        val texto = ContatosTextos.desfeitoTexto(efeito)
        assertTrue(texto, texto.contains("Gustavo Reis continua bloqueado."))
    }

    @Test fun `the marker ids of the agenda are worked out before the database transaction`() = runBlocking {
        val bloqueado = contatoCom("k-carlos-bloq", "Carlos Mendes", "(34) 99111-1111")
        val fregues = contatoCom("k-carlos-fregues", "Carlos Mendes", "(34) 99877-2222")
        FonteDeContatos.atual = Agenda(bloqueado, fregues)
        db.dao().saveMessagingBinding(marcador(bloqueado.chave, "Carlos Mendes"))
        conversaPeloTelefone(chat, "+55 34 99877-2222")

        val lida = lerAgendaParaReconhecer(db, chat, "Carlos Mendes") as LeituraContatos.Lidos

        assertEquals(setOf(preBlockId(bloqueado.chave), preBlockId(fregues.chave)), lida.contatoPorMarcador?.keys)
    }
}
