package com.barberflow.app.contatos

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.clientesconversas.ClientesAcoes
import com.barberflow.app.conversation.ConversationMenuEntity
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.ConversationSessionEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.data.OutboxEntity
import com.barberflow.app.messaging.ConversationBindings
import com.barberflow.app.messaging.FakeMessagingAdapter
import com.barberflow.app.messaging.OperationalBatch
import com.barberflow.app.messaging.OperationalEvent
import com.barberflow.app.messaging.OperationalIdentitySource
import com.barberflow.app.messaging.OperationalMessageProcessor
import com.barberflow.app.messaging.SendResult
import com.barberflow.app.messaging.adegaRoomEngine
import com.barberflow.app.messaging.seedAdegaCatalog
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
import java.time.Instant

/**
 * O robô reconhece quem o dono já trouxe dos contatos na PRIMEIRA mensagem. Só nomes do elenco inventado do desenho.
 * Quando o assunto é "quem pode ser reconhecido", o teste de cada borda diz o que NÃO pode acontecer.
 *
 * Ligar a cliente só vale com a agenda do celular na mão (permissão, UM contato com o nome, telefone igual): o [FonteFalsa]
 * faz o papel da agenda. Marcador de bloqueio não precisa da agenda.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ReconhecerNaPrimeiraMensagemTest {
    private lateinit var db: AppDatabase
    private lateinit var bindings: ConversationBindings
    private lateinit var fonte: FonteFalsa
    private val fake = FakeMessagingAdapter()
    private val clock = Instant.parse("2026-09-16T12:00:00Z").toEpochMilli()
    private val chat = "wa:" + "a".repeat(64)
    private val chat2 = "wa:" + "b".repeat(64)
    private val telefone = "34 99877-1203"
    private val telefoneNaAgenda = "(34) 99877-1203"

    /** A agenda do celular de mentira. Marca se foi lida de dentro de uma transação do Room (não pode). */
    private inner class FonteFalsa : ContatosFonte {
        var leitura: LeituraContatos = LeituraContatos.Lidos(emptyList(), truncado = false)
        var chamadas = 0
        var lidaDentroDeTransacao = false
        override suspend fun ler(): LeituraContatos {
            chamadas++
            if (db.inTransaction()) lidaDentroDeTransacao = true
            return leitura
        }
    }

    private var fonteDoApp: ContatosFonte? = null

    @Before fun setUp() = runBlocking {
        fonteDoApp = FonteDeContatos.atual
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java).build()
        bindings = ConversationBindings(db)
        fonte = FonteFalsa()
        FonteDeContatos.atual = fonte
        db.dao().saveSettings(BotSettingsEntity(paused = true))
        seedAdegaCatalog(db)
    }

    @After fun tearDown() {
        FonteDeContatos.atual = null
        db.close()
    }

    private fun processor(now: Long = clock) = OperationalMessageProcessor(db, fake, { true }, now = { now }, conversationEngine = adegaRoomEngine())
    private fun batch(id: String, label: String, key: String, body: String = "oi", time: Long = clock, own: Boolean = false) =
        OperationalBatch(id, OperationalIdentitySource.SHORTCUT, label, listOf(OperationalEvent(key, body, time, own)))
    private suspend fun contato(id: String, nome: String, origem: OrigemCliente, phone: String = telefone) =
        // Como a importação cria: nome NÃO confirmado (na Adega o robô de pedidos continua perguntando o nome, com o aviso LGPD, e a idade).
        db.dao().saveClient(ClientEntity(id, nome, phone, source = encodeOrigem(origem), nameConfirmed = false))
    private fun celular(nome: String, numero: String = telefoneNaAgenda, id: Long = nome.hashCode().toLong()) =
        ContatoCelular(id, "k$id", nome, listOf(NumeroContato(numero, null, 2, null)))
    private fun agenda(vararg contatos: ContatoCelular) {
        fonte.leitura = LeituraContatos.Lidos(contatos.toList(), truncado = false)
    }
    private suspend fun marcador(semente: String, nome: String, clientId: String? = null): String {
        val id = preBlockId(semente)
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(id, nome, clientId, paused = true, lastSeenAt = 0, blocked = true, pausedAt = 0),
        )
        return id
    }
    private suspend fun clientCount() = db.dao().clients().first().size

    @Test fun `the app installs the real source of contacts at startup`() {
        assertTrue("o app põe a fonte da agenda ao abrir", fonteDoApp is AndroidContatosFonte)
    }

    // ---- Marcador de bloqueio ----------------------------------------------------------------------------------------

    @Test fun `pre-blocked name is born blocked and the robot stays silent`() = runBlocking {
        db.dao().saveClient(ClientEntity("bruno", "Bruno Lima", "34 99811-2020", source = encodeOrigem(OrigemCliente.Contatos("Bruno Lima"))))
        val marcadorId = marcador("lookup-bruno", "Bruno Lima", clientId = "bruno")

        // O WhatsApp põe marca invisível e caixa diferente: a chave de nome é a mesma.
        processor().process(batch(chat, "\u200Ebruno  LIMA", "e1"))

        val nasceu = bindings.get(chat)!!
        assertTrue(nasceu.blocked)
        assertTrue(nasceu.paused)
        assertEquals("bruno", nasceu.clientId)
        assertTrue("conversa de verdade tem hora: não pode parecer marcador", nasceu.lastSeenAt > 0)
        assertFalse(isContactPreBlock(nasceu))
        assertNull("o marcador é apagado", bindings.get(marcadorId))
        assertTrue(db.clientesDao().contactPreBlocks().isEmpty())
        assertTrue("robô calado", fake.sent.isEmpty())
        assertTrue(db.dao().outboxMessages().isEmpty())
        assertNull(db.dao().conversation(chat))
        assertEquals("nenhum cliente novo", 1, clientCount())
        assertEquals("a agenda só diz se há outra pessoa com o mesmo nome", 1, fonte.chamadas)

        // Segunda mensagem: continua bloqueado e calado.
        processor().process(batch(chat, "Bruno Lima", "e2", "tem gelo?"))
        assertTrue(bindings.get(chat)!!.blocked)
        assertTrue(fake.sent.isEmpty())
    }

    @Test fun `pre-block blocks even without permission to read contacts`() = runBlocking {
        fonte.leitura = LeituraContatos.SemPermissao
        marcador("lookup-gelo", "Distribuidora Gelo")
        bindings.observe(chat, "Distribuidora Gelo", clock)
        assertTrue(bindings.get(chat)!!.blocked)
    }

    /** Duas Marias na agenda, uma bloqueada: a outra não pode receber o cadastro dela no Desbloquear. */
    @Test fun `pre-block of one of two people with the same name never hands her record to the other`() = runBlocking {
        db.dao().saveClient(ClientEntity("maria", "Maria", telefone, source = encodeOrigem(OrigemCliente.Contatos("Maria"))))
        agenda(celular("Maria", id = 1), celular("Maria", numero = "(34) 99111-0000", id = 2))
        val dela = marcador("lookup-maria", "Maria", clientId = "maria")
        bindings.observe(chat, "Maria", clock)
        assertTrue("sem saber qual é, nasce bloqueada", bindings.get(chat)!!.blocked); assertNull(bindings.get(chat)!!.clientId)
        assertNotNull("a que ela bloqueou segue bloqueada para quando escrever", bindings.get(dela))
        assertTrue(bindings.unblock(chat)); assertNull("desbloquear não entrega o cadastro da outra", bindings.get(chat)!!.clientId)
        bindings.observe(chat, "Maria", clock + 1_000L); assertFalse("e não volta a bloquear sozinha", bindings.get(chat)!!.blocked)
        assertFalse(fonte.lidaDentroDeTransacao)
    }

    /** Quem pede de quinze em quinze dias: a linha some na limpeza, e o marcador da outra Maria não pode calar o robô de novo. */
    @Test fun `conversation the owner released stays released after the weekly cleanup`() = runBlocking {
        val dia = 86_400_000L
        db.dao().saveClient(ClientEntity("maria", "Maria", telefone, source = encodeOrigem(OrigemCliente.Contatos("Maria"))))
        agenda(celular("Maria", id = 1), celular("Maria", numero = "(34) 99111-0000", id = 2)); val dela = marcador("lookup-maria", "Maria", clientId = "maria")
        bindings.observe(chat, "Maria", clock); assertTrue(bindings.unblock(chat, clock))
        bindings.observe(chat2, "Outro", clock + 8 * dia); assertNull("a limpeza tirou a linha", bindings.get(chat))
        bindings.observe(chat, "Maria", clock + 8 * dia + 5_000L); assertFalse(bindings.get(chat)!!.blocked); assertNull(bindings.get(chat)!!.clientId)
        assertNotNull(bindings.get(dela))
        assertTrue(bindings.block(chat)); assertEquals("bloquear de novo apaga a marca", 0, db.dao().inboundEventCount(soltaEventKey(chat)))
    }

    /** Sem agenda para conferir, a conversa solta volta bloqueada, mas nunca com o cadastro da outra Maria. */
    @Test fun `released conversation never takes the blocked record when the contacts cannot be read`() = runBlocking {
        val dia = 86_400_000L
        db.dao().saveClient(ClientEntity("maria", "Maria", telefone, source = encodeOrigem(OrigemCliente.Contatos("Maria"))))
        agenda(celular("Maria", id = 1), celular("Maria", numero = "(34) 99111-0000", id = 2)); val dela = marcador("lookup-maria", "Maria", clientId = "maria")
        bindings.observe(chat, "Maria", clock); assertTrue(bindings.unblock(chat, clock))
        bindings.observe(chat2, "Outro", clock + 8 * dia); fonte.leitura = LeituraContatos.Falhou
        bindings.observe(chat, "Maria", clock + 8 * dia + 5_000L); assertTrue(bindings.get(chat)!!.blocked); assertNull(bindings.get(chat)!!.clientId); assertNotNull(bindings.get(dela))
    }

    /** A dona apagou o contato da Maria bloqueada: na agenda só sobrou a outra, de outro telefone. */
    @Test fun `the only contact left with the name is another person and does not get the blocked record`() = runBlocking {
        db.dao().saveClient(ClientEntity("maria", "Maria", telefone, source = encodeOrigem(OrigemCliente.Contatos("Maria"))))
        agenda(celular("Maria", numero = "(34) 99111-0000")); val dela = marcador("lookup-maria", "Maria", clientId = "maria")
        bindings.observe(chat, "Maria", clock); assertTrue(bindings.get(chat)!!.blocked); assertNull(bindings.get(chat)!!.clientId); assertNotNull(bindings.get(dela))
    }

    @Test fun `with two people of the same name both are born blocked and unreadable contacts keep the old rule`() = runBlocking {
        db.dao().saveClient(ClientEntity("maria", "Maria", telefone, source = encodeOrigem(OrigemCliente.Contatos("Maria"))))
        agenda(celular("Maria", id = 1), celular("Maria", numero = "(34) 99111-0000", id = 2)); val dela = marcador("lookup-maria", "Maria", clientId = "maria")
        for (c in listOf(chat, chat2)) { bindings.observe(c, "Maria", clock); assertTrue(c, bindings.get(c)!!.blocked); assertNull(c, bindings.get(c)!!.clientId) }
        assertNotNull(bindings.get(dela))
        // Sem conseguir ler a agenda não há prova de outra pessoa: vale o de sempre.
        val chat3 = "wa:" + "c".repeat(64)
        fonte.leitura = LeituraContatos.Falhou
        bindings.observe(chat3, "Maria", clock); assertTrue(bindings.get(chat3)!!.blocked); assertEquals("maria", bindings.get(chat3)!!.clientId); assertNull(bindings.get(dela))
    }

    @Test fun `two pre-blocks with no client and the same name block two conversations`() = runBlocking {
        val m1 = marcador("lookup-r1", "Rodrigo Alves")
        val m2 = marcador("lookup-r2", "Rodrigo Alves")

        bindings.observe(chat, "Rodrigo Alves", clock)
        bindings.observe(chat2, "Rodrigo Alves", clock)

        for (c in listOf(chat, chat2)) {
            val b = bindings.get(c)!!
            assertTrue(c, b.blocked)
            assertNull(c, b.clientId)
            assertFalse(c, isContactPreBlock(b))
        }
        assertNull(bindings.get(m1))
        assertNull(bindings.get(m2))
    }

    @Test fun `homonymous pre-blocks are born blocked without a client and consume only one marker`() = runBlocking {
        db.dao().saveClient(ClientEntity("x", "Rodrigo Alves", ""))
        db.dao().saveClient(ClientEntity("y", "Rodrigo Alves", ""))
        marcador("lookup-x", "Rodrigo Alves", clientId = "x")
        marcador("lookup-y", "Rodrigo Alves", clientId = "y")

        bindings.observe(chat, "Rodrigo Alves", clock)

        val b = bindings.get(chat)!!
        assertTrue(b.blocked)
        assertNull("sem certeza de quem é, não guarda cliente", b.clientId)
        assertEquals(1, db.clientesDao().contactPreBlocks().size)
    }

    @Test fun `two pre-blocks of the same client are the same block and both go away`() = runBlocking {
        db.dao().saveClient(ClientEntity("mae", "Mãe", ""))
        marcador("lookup-mae", "Mãe", clientId = "mae")
        marcador("cliente:mae", "Mãe", clientId = "mae")

        bindings.observe(chat, "Mãe", clock)

        assertEquals("mae", bindings.get(chat)!!.clientId)
        assertTrue(bindings.get(chat)!!.blocked)
        assertTrue(db.clientesDao().contactPreBlocks().isEmpty())
    }

    @Test fun `pre-block whose client was deleted is born blocked without client`() = runBlocking {
        marcador("lookup-fantasma", "Felipe Ramos", clientId = "apagado")
        bindings.observe(chat, "Felipe Ramos", clock)
        val b = bindings.get(chat)!!
        assertTrue(b.blocked)
        assertNull(b.clientId)
    }

    @Test fun `pre-block wins over an imported contact with the same name`() = runBlocking {
        contato("andre", "André Souza", OrigemCliente.Contatos("André Souza"))
        agenda(celular("André Souza"))
        marcador("lookup-andre", "André Souza", clientId = "andre")

        bindings.observe(chat, "André Souza", clock)

        assertTrue(bindings.get(chat)!!.blocked)
        assertEquals("andre", bindings.get(chat)!!.clientId)
        // O cliente não foi tocado: continua esperando.
        assertEquals(OrigemCliente.Contatos("André Souza"), decodeOrigem(db.dao().client("andre")!!.source))
    }

    // ---- Cliente dos contatos: ligar só com a agenda confirmando -------------------------------------------------------

    @Test fun `imported contact is linked once and the order robot still asks the name with the lgpd notice`() = runBlocking {
        contato("gustavo", "Gustavo Reis", OrigemCliente.Contatos(nomeNoWhatsApp = "Gustavo Reis", apelido = "Gu do gelo"))
        agenda(celular("Gustavo Reis"), celular("Outra Pessoa", "(34) 99000-0000"))

        processor().process(batch(chat, "Gustavo Reis", "e1"))

        val ligada = bindings.get(chat)!!
        assertEquals("gustavo", ligada.clientId)
        assertFalse(ligada.paused)
        assertFalse(ligada.blocked)
        assertEquals("Gustavo Reis", ligada.displayLabel)
        assertEquals("nenhum cliente novo", 1, clientCount())
        // O nome pendente some; o apelido fica.
        assertEquals(OrigemCliente.Contatos(null, "Gu do gelo"), decodeOrigem(db.dao().client("gustavo")!!.source))
        assertEquals(1, fake.sent.size)
        // Na Adega o contato trazido NÃO pula nenhuma pergunta do robô de pedidos: nome (com o aviso LGPD) e depois a idade.
        assertTrue("pergunta o nome: ${fake.sent[0].second}", fake.sent[0].second.contains("qual é o seu *nome*"))
        assertTrue("e mostra o aviso LGPD", fake.sent[0].second.contains("Usamos seu nome e endereço só para entregar seus pedidos"))
        assertEquals("ASK_NAME", db.dao().conversation(chat)?.step)
        val clienteLigado = db.dao().client("gustavo")!!
        assertFalse(clienteLigado.nameConfirmed)
        assertNull("a ligação nunca grava a maioridade", clienteLigado.age18ConfirmedAt)
        assertNotNull("o robô registrou o aviso LGPD ao mostrá-lo", clienteLigado.lgpdNoticeShownAt)
        assertEquals(1, fonte.chamadas)
        assertFalse("a agenda é lida FORA da transação do Room", fonte.lidaDentroDeTransacao)
    }

    @Test fun `recognizing the first message keeps the contact key and the rest of the client`() = runBlocking {
        // O cliente que a importação (T13) cria leva a chave do contato: é só por ela que o nome novo dele é aprendido (T14).
        val chave = preBlockId("k-gustavo")
        db.dao().saveClient(
            ClientEntity(
                "gustavo", "Gustavo Reis", telefone, source = encodeOrigem(OrigemCliente.Contatos("Gustavo Reis", "Gu do gelo", chave)),
                nameConfirmed = true,
            ),
        )
        val antes = db.dao().client("gustavo")!!
        agenda(celular("Gustavo Reis"))

        processor().process(batch(chat, "Gustavo Reis", "e1"))

        assertEquals("gustavo", bindings.get(chat)!!.clientId)
        val depois = db.dao().client("gustavo")!!
        assertEquals(
            "o nome pendente some; o apelido e a chave ficam",
            OrigemCliente.Contatos(nomeNoWhatsApp = null, apelido = "Gu do gelo", chaveHash = chave),
            decodeOrigem(depois.source),
        )
        assertEquals("só a origem muda no cliente", antes.copy(source = depois.source), depois)
    }

    @Test fun `linking keeps the saved address and the age and lgpd marks of the client`() = runBlocking {
        // Um cliente que veio dos contatos, a dona separou a conversa dele, e ele já tinha pedido e respondido a idade.
        db.dao().saveClient(
            ClientEntity(
                "gustavo", "Gustavo Reis", telefone, source = encodeOrigem(OrigemCliente.Contatos("Gustavo Reis")), nameConfirmed = true,
                savedAddress = "Rua das Flores, 120", savedReference = "portão azul", savedNeighborhoodId = "centro",
                age18ConfirmedAt = 1_700_000_000_000L, lgpdNoticeShownAt = 1_699_999_000_000L, createdAt = 1_699_000_000_000L,
                lastOrderAt = 1_700_100_000_000L,
            ),
        )
        val antes = db.dao().client("gustavo")!!
        agenda(celular("Gustavo Reis"))

        bindings.observe(chat, "Gustavo Reis", clock)

        assertEquals("gustavo", bindings.get(chat)!!.clientId)
        val depois = db.dao().client("gustavo")!!
        assertEquals("só a origem muda", antes.copy(source = depois.source), depois)
        assertEquals("Rua das Flores, 120", depois.savedAddress)
        assertEquals(1_700_000_000_000L, depois.age18ConfirmedAt)
        assertEquals(1_699_999_000_000L, depois.lgpdNoticeShownAt)
        assertEquals(1_700_100_000_000L, depois.lastOrderAt)
    }

    @Test fun `imported contact without alias ends with plain contatos source`() = runBlocking {
        contato("renato", "Renato Dias", OrigemCliente.Contatos("Renato Dias"))
        agenda(celular("Renato Dias"))
        bindings.observe(chat, "Renato Dias", clock)
        assertEquals("contatos", db.dao().client("renato")!!.source)
        assertEquals("renato", bindings.get(chat)!!.clientId)
    }

    @Test fun `contact matched by alias is linked too`() = runBlocking {
        contato("marcos", "Marcos Silva", OrigemCliente.Contatos(nomeNoWhatsApp = "Marcos S.", apelido = "Marquinhos"))
        agenda(celular("Marquinhos"))
        bindings.observe(chat, "marquinhos", clock)
        assertEquals("marcos", bindings.get(chat)!!.clientId)
    }

    @Test fun `two Marias in the agenda and one imported never link and the robot asks the name`() = runBlocking {
        contato("maria", "Maria Souza", OrigemCliente.Contatos("Maria"), phone = "34 99111-0001")
        agenda(celular("Maria", "(34) 99111-0001", id = 1), celular("Maria", "(34) 99222-0002", id = 2))

        // A outra Maria escreve.
        processor().process(batch(chat, "Maria", "e1"))

        val b = bindings.get(chat)!!
        assertNotEquals("maria", b.clientId)
        val novo = db.dao().client(b.clientId!!)!!
        assertEquals("whatsapp", novo.source)
        assertFalse(novo.nameConfirmed)
        assertEquals("ASK_NAME", db.dao().conversation(chat)?.step)
        assertEquals(OrigemCliente.Contatos("Maria"), decodeOrigem(db.dao().client("maria")!!.source))
        assertEquals(2, clientCount())
    }

    @Test fun `without permission to read contacts it never links`() = runBlocking {
        contato("gustavo", "Gustavo Reis", OrigemCliente.Contatos("Gustavo Reis"))
        fonte.leitura = LeituraContatos.SemPermissao
        bindings.observe(chat, "Gustavo Reis", clock)
        assertNull(bindings.get(chat)!!.clientId)
        assertEquals(OrigemCliente.Contatos("Gustavo Reis"), decodeOrigem(db.dao().client("gustavo")!!.source))
    }

    @Test fun `without a source of contacts at all it never links`() = runBlocking {
        FonteDeContatos.atual = null
        contato("gustavo", "Gustavo Reis", OrigemCliente.Contatos("Gustavo Reis"))
        bindings.observe(chat, "Gustavo Reis", clock)
        assertNull(bindings.get(chat)!!.clientId)
    }

    @Test fun `a failed read of contacts never links`() = runBlocking {
        contato("gustavo", "Gustavo Reis", OrigemCliente.Contatos("Gustavo Reis"))
        fonte.leitura = LeituraContatos.Falhou
        bindings.observe(chat, "Gustavo Reis", clock)
        assertNull(bindings.get(chat)!!.clientId)
    }

    @Test fun `a source that throws never links and never breaks observe`() = runBlocking {
        contato("gustavo", "Gustavo Reis", OrigemCliente.Contatos("Gustavo Reis"))
        FonteDeContatos.atual = object : ContatosFonte {
            override suspend fun ler(): LeituraContatos = throw IllegalStateException("celular não respondeu")
        }
        bindings.observe(chat, "Gustavo Reis", clock)
        assertNotNull(bindings.get(chat))
        assertNull(bindings.get(chat)!!.clientId)
    }

    @Test fun `an agenda without the name never links`() = runBlocking {
        contato("gustavo", "Gustavo Reis", OrigemCliente.Contatos("Gustavo Reis"))
        agenda(celular("Outra Pessoa"))
        bindings.observe(chat, "Gustavo Reis", clock)
        assertNull(bindings.get(chat)!!.clientId)
        agenda()
        bindings.observe(chat2, "Gustavo Reis", clock)
        assertNull(bindings.get(chat2)!!.clientId)
    }

    @Test fun `same name with a different phone never links`() = runBlocking {
        contato("gustavo", "Gustavo Reis", OrigemCliente.Contatos("Gustavo Reis"), phone = "34 99111-0001")
        agenda(celular("Gustavo Reis", "(34) 99222-0002"))
        bindings.observe(chat, "Gustavo Reis", clock)
        assertNull(bindings.get(chat)!!.clientId)
    }

    @Test fun `client without phone never links`() = runBlocking {
        contato("gustavo", "Gustavo Reis", OrigemCliente.Contatos("Gustavo Reis"), phone = "")
        agenda(celular("Gustavo Reis"))
        bindings.observe(chat, "Gustavo Reis", clock)
        assertNull(bindings.get(chat)!!.clientId)
    }

    @Test fun `a contact with two numbers links when any of them is the client phone`() = runBlocking {
        contato("paulo", "Paulo Freitas", OrigemCliente.Contatos("Paulo Freitas"), phone = "34 99333-0003")
        agenda(ContatoCelular(7, "k7", "Paulo Freitas", listOf(NumeroContato("(34) 3333-1111", null, 3, null), NumeroContato("(34) 99333-0003", null, 2, null))))
        bindings.observe(chat, "Paulo Freitas", clock)
        assertEquals("paulo", bindings.get(chat)!!.clientId)
    }

    @Test fun `unknown name never reads the agenda`() = runBlocking {
        bindings.observe(chat, "Estranho Total", clock)
        contato("gustavo", "Gustavo Reis", OrigemCliente.Contatos("Gustavo Reis"))
        bindings.observe(chat2, "Outro Estranho", clock)
        assertEquals(0, fonte.chamadas)
    }

    @Test fun `two imported clients with the same name never link`() = runBlocking {
        contato("rafael-1", "Rafael", OrigemCliente.Contatos("Rafael"), phone = "34 99111-0001")
        contato("rafael-2", "Rafael", OrigemCliente.Contatos("rafael"), phone = "34 99111-0002")
        agenda(celular("Rafael", "(34) 99111-0001", id = 1))

        bindings.observe(chat, "Rafael", clock)

        assertNull(bindings.get(chat)!!.clientId)
        assertFalse(bindings.get(chat)!!.blocked)
        assertEquals(OrigemCliente.Contatos("Rafael"), decodeOrigem(db.dao().client("rafael-1")!!.source))
        assertEquals(OrigemCliente.Contatos("rafael"), decodeOrigem(db.dao().client("rafael-2")!!.source))
    }

    @Test fun `name of one client equal to alias of another is ambiguous and never links`() = runBlocking {
        contato("a", "Carlos Mendes", OrigemCliente.Contatos(nomeNoWhatsApp = "Carlos Mendes"), phone = "34 99111-0003")
        contato("b", "Diego Costa", OrigemCliente.Contatos(nomeNoWhatsApp = "Diego Costa", apelido = "Carlos Mendes"), phone = "34 99111-0004")
        agenda(celular("Carlos Mendes", "(34) 99111-0003"))
        bindings.observe(chat, "Carlos Mendes", clock)
        assertNull(bindings.get(chat)!!.clientId)
    }

    @Test fun `manual client named Maria is still never linked`() = runBlocking {
        db.dao().saveClient(ClientEntity("maria-manual", "Maria", ""))
        db.dao().saveClient(ClientEntity("maria-robo", "Maria", "", source = "whatsapp", nameConfirmed = false))
        // Cliente dos contatos SEM nome pendente (nome repetido na hora de trazer): nenhuma ligação automática.
        contato("maria-contatos", "Maria", OrigemCliente.Contatos())
        agenda(celular("Maria"))

        bindings.observe(chat, "Maria", clock)

        assertNull(bindings.get(chat)!!.clientId)
        assertEquals(3, clientCount())
    }

    @Test fun `label starting with tilde or phone-like never links`() = runBlocking {
        contato("thiago", "Thiago", OrigemCliente.Contatos("~Thiago"), phone = "34 99111-0005")
        contato("fone", "Fulano", OrigemCliente.Contatos("+55 34 99877-1203"), phone = "34 99111-0006")
        contato("conv", "Conversa", OrigemCliente.Contatos("Conversa"), phone = "34 99111-0007")
        agenda(celular("~Thiago", "(34) 99111-0005", id = 1), celular("Conversa", "(34) 99111-0007", id = 2))
        val m1 = marcador("lookup-til", "~Thiago")
        val m2 = marcador("lookup-fone", "+55 34 99877-1203")
        val m3 = marcador("lookup-conv", "Conversa")

        bindings.observe(chat, "~Thiago", clock)
        bindings.observe("wa:" + "c".repeat(64), "+55 34 99877-1203", clock)
        bindings.observe("wa:" + "d".repeat(64), "\u202A+55\u00A034\u00A099877-1203\u202C", clock)
        bindings.observe("wa:" + "e".repeat(64), "Conversa", clock)
        bindings.observe("wa:" + "f".repeat(64), "", clock)

        for (id in listOf(chat, "wa:" + "c".repeat(64), "wa:" + "d".repeat(64), "wa:" + "e".repeat(64), "wa:" + "f".repeat(64))) {
            val b = bindings.get(id)!!
            assertNull(id, b.clientId)
            assertFalse(id, b.blocked)
        }
        for (m in listOf(m1, m2, m3)) assertNotNull("marcador intacto", bindings.get(m))
        assertEquals(OrigemCliente.Contatos("~Thiago"), decodeOrigem(db.dao().client("thiago")!!.source))
    }

    @Test fun `second conversation with the same name becomes a new unconfirmed client`() = runBlocking {
        contato("gustavo", "Gustavo Reis", OrigemCliente.Contatos("Gustavo Reis"))
        agenda(celular("Gustavo Reis"))
        processor().process(batch(chat, "Gustavo Reis", "e1"))
        assertEquals("gustavo", bindings.get(chat)!!.clientId)

        processor().process(batch(chat2, "Gustavo Reis", "e2"))

        val segunda = bindings.get(chat2)!!
        assertNotEquals("gustavo", segunda.clientId)
        val novo = db.dao().client(segunda.clientId!!)!!
        assertEquals("whatsapp", novo.source)
        assertFalse(novo.nameConfirmed)
        assertEquals("gustavo", bindings.get(chat)!!.clientId)
        assertEquals(2, clientCount())
    }

    @Test fun `observe of an existing conversation never runs recognition`() = runBlocking {
        bindings.observe(chat, "Paulo Freitas", clock - 1000)
        contato("paulo", "Paulo Freitas", OrigemCliente.Contatos("Paulo Freitas"))
        agenda(celular("Paulo Freitas"))
        val m = marcador("lookup-paulo", "Paulo Freitas", clientId = "paulo")

        bindings.observe(chat, "Paulo Freitas", clock)

        val b = bindings.get(chat)!!
        assertNull(b.clientId)
        assertFalse(b.blocked)
        assertEquals(clock, b.lastSeenAt)
        assertNotNull("marcador intacto", bindings.get(m))
        assertEquals(OrigemCliente.Contatos("Paulo Freitas"), decodeOrigem(db.dao().client("paulo")!!.source))
        assertEquals("nem lê a agenda", 0, fonte.chamadas)
    }

    @Test fun `recognition runs before the quota of 100 unknown conversations`() = runBlocking {
        repeat(100) { i ->
            bindings.observe("wa:" + "%064x".format(i + 1), "Desconhecido $i", clock - 1000)
        }
        // Cota cheia: um desconhecido novo continua sem vaga (comportamento de hoje).
        bindings.observe(chat2, "Estranho", clock)
        assertNull(bindings.get(chat2))

        contato("lucas", "Lucas Andrade", OrigemCliente.Contatos("Lucas Andrade"))
        agenda(celular("Lucas Andrade"))
        marcador("lookup-gelo", "Distribuidora Gelo")
        bindings.observe(chat, "Lucas Andrade", clock)
        bindings.observe("wa:" + "9".repeat(64), "Distribuidora Gelo", clock)

        assertEquals("lucas", bindings.get(chat)!!.clientId)
        assertTrue(bindings.get("wa:" + "9".repeat(64))!!.blocked)
    }

    @Test fun `client that already has any conversation is never linked again`() = runBlocking {
        contato("diego", "Diego Costa", OrigemCliente.Contatos("Diego Costa"))
        agenda(celular("Diego Costa"))
        // Conversa bloqueada pelo dono (outra) ligada ao cliente.
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(chat2, "Diego", "diego", paused = true, lastSeenAt = clock - 5000, blocked = true),
        )
        bindings.observe(chat, "Diego Costa", clock)
        assertNull(bindings.get(chat)!!.clientId)
        assertEquals(OrigemCliente.Contatos("Diego Costa"), decodeOrigem(db.dao().client("diego")!!.source))
    }

    @Test fun `client with its own pre-block under another label is not linked`() = runBlocking {
        contato("carlos", "Carlos Mendes", OrigemCliente.Contatos("Carlos Mendes"))
        agenda(celular("Carlos Mendes"))
        marcador("lookup-carlos", "Carlos M.", clientId = "carlos")
        bindings.observe(chat, "Carlos Mendes", clock)
        assertNull(bindings.get(chat)!!.clientId)
        assertFalse(bindings.get(chat)!!.blocked)
    }

    @Test fun `recognition twice is idempotent`() = runBlocking {
        contato("lucas", "Lucas Andrade", OrigemCliente.Contatos("Lucas Andrade"))
        agenda(celular("Lucas Andrade"))
        bindings.observe(chat, "Lucas Andrade", clock)
        val primeira = bindings.get(chat)!!
        bindings.observe(chat, "Lucas Andrade", clock + 10)
        assertEquals(primeira.clientId, bindings.get(chat)!!.clientId)
        assertEquals(1, clientCount())
        assertEquals(1, db.clientesDao().bindingsOfClientAll("lucas").size)
    }

    // ---- O dono escreve primeiro ---------------------------------------------------------------------------------------

    /** A conversa que o processador cria quando só a fala do dono chegou (sem passar pelo `observe`). */
    private suspend fun donaEscrevePrimeiro(id: String, label: String, key: String) {
        processor().process(batch(id, label, key, "Já respondi", time = clock - 1, own = true))
        val stub = bindings.get(id)!!
        assertTrue("premissa: é a conversa criada pela fala da dona", ehConversaDaDonaSemCliente(stub))
    }

    @Test fun `owner writes first to a pre-blocked name and the robot stays silent`() = runBlocking {
        val marcadorId = marcador("lookup-gelo", "Distribuidora Gelo")
        donaEscrevePrimeiro(chat, "Distribuidora Gelo", "dono1")

        // Depois a pessoa responde.
        processor().process(batch(chat, "Distribuidora Gelo", "e1"))

        val b = bindings.get(chat)!!
        assertTrue(b.blocked)
        assertTrue(b.paused)
        assertEquals(0L, b.pausedAt)
        assertNull(b.clientId)
        assertNull("o marcador não fica órfão", bindings.get(marcadorId))
        assertTrue(fake.sent.isEmpty())
        assertNull(db.dao().conversation(chat))
        assertEquals("nenhum cliente provisório", 0, clientCount())

        // E uma hora depois continua calado.
        processor(clock + 2 * 3_600_000L).process(batch(chat, "Distribuidora Gelo", "e2", "oi?", time = clock + 2 * 3_600_000L))
        assertTrue(fake.sent.isEmpty())
        assertTrue(bindings.get(chat)!!.blocked)
        assertEquals(0, clientCount())
    }

    @Test fun `owner writes first to a pre-blocked client and the block keeps the client`() = runBlocking {
        contato("bruno", "Bruno Lima", OrigemCliente.Contatos("Bruno Lima"))
        marcador("lookup-bruno", "Bruno Lima", clientId = "bruno")
        donaEscrevePrimeiro(chat, "Bruno Lima", "dono1")

        bindings.observe(chat, "Bruno Lima", clock)

        val b = bindings.get(chat)!!
        assertTrue(b.blocked)
        assertEquals("bruno", b.clientId)
        assertTrue(db.clientesDao().contactPreBlocks().isEmpty())
    }

    @Test fun `owner writes first to an imported contact and the link keeps the owner pause`() = runBlocking {
        contato("gustavo", "Gustavo Reis", OrigemCliente.Contatos("Gustavo Reis"))
        agenda(celular("Gustavo Reis"))
        donaEscrevePrimeiro(chat, "Gustavo Reis", "dono1")
        val pausaDaDona = bindings.get(chat)!!.pausedAt

        processor().process(batch(chat, "Gustavo Reis", "e1"))

        val b = bindings.get(chat)!!
        assertEquals("gustavo", b.clientId)
        assertTrue("a pausa da dona continua", b.paused)
        assertFalse(b.blocked)
        assertEquals(pausaDaDona, b.pausedAt)
        assertEquals("não duplica cliente", 1, clientCount())
        assertEquals("contatos", db.dao().client("gustavo")!!.source)
        assertTrue("robô calado enquanto a pausa vale", fake.sent.isEmpty())

        // Passada a hora da pausa, o robô volta e pergunta o nome (com o aviso LGPD), como para qualquer cliente novo.
        val depois = clock + 2 * 3_600_000L
        processor(depois).process(batch(chat, "Gustavo Reis", "e2", "oi", time = depois))
        assertEquals(1, fake.sent.size)
        assertTrue(fake.sent[0].second, fake.sent[0].second.contains("qual é o seu *nome*"))
        assertEquals("gustavo", bindings.get(chat)!!.clientId)
        assertEquals(1, clientCount())
    }

    @Test fun `owner writes first but the agenda does not confirm so nothing links`() = runBlocking {
        contato("maria", "Maria Souza", OrigemCliente.Contatos("Maria"), phone = "34 99111-0001")
        agenda(celular("Maria", "(34) 99111-0001", id = 1), celular("Maria", "(34) 99222-0002", id = 2))
        donaEscrevePrimeiro(chat, "Maria", "dono1")
        bindings.observe(chat, "Maria", clock)
        assertNull(bindings.get(chat)!!.clientId)
        assertEquals(OrigemCliente.Contatos("Maria"), decodeOrigem(db.dao().client("maria")!!.source))
    }

    @Test fun `conversation the owner already unblocked separated or relinked never enters the owner-first path`() = runBlocking {
        contato("bruno", "Bruno Lima", OrigemCliente.Contatos("Bruno Lima"))
        db.dao().saveClient(ClientEntity("outro", "Outro", ""))
        agenda(celular("Bruno Lima"))
        val marcadorId = marcador("lookup-bruno", "Bruno Lima", clientId = "bruno")
        val base = MessagingBindingEntity(
            conversationId = "", displayLabel = "Bruno Lima", clientId = null, paused = true,
            lastSeenAt = clock - 5000, automationSince = 0, lastProcessedAt = 0, blocked = false, invalidStreak = 0, pausedAt = clock - 4000,
        )
        val variantes = listOf(
            base.copy(automationSince = 5),
            base.copy(lastProcessedAt = 5),
            base.copy(clientId = "outro"),
            base.copy(paused = false),
            base.copy(pausedAt = 0),
            base.copy(blocked = true),
        )
        variantes.forEachIndexed { i, v ->
            val id = "wa:" + "%064x".format(0x100 + i)
            db.dao().saveMessagingBinding(v.copy(conversationId = id))
            bindings.observe(id, "Bruno Lima", clock)
            val depois = bindings.get(id)!!
            assertEquals("variante $i cliente", v.clientId, depois.clientId)
            assertEquals("variante $i bloqueada", v.blocked, depois.blocked)
            assertEquals("variante $i pausada", v.paused, depois.paused)
            assertEquals("variante $i pausedAt", v.pausedAt, depois.pausedAt)
            assertEquals("variante $i automationSince", v.automationSince, depois.automationSince)
        }
        assertNotNull("marcador intacto", bindings.get(marcadorId))
        assertEquals(OrigemCliente.Contatos("Bruno Lima"), decodeOrigem(db.dao().client("bruno")!!.source))
        assertEquals("nem lê a agenda", 0, fonte.chamadas)
    }

    @Test fun `owner-first conversation that the owner separated is no longer recognized`() = runBlocking {
        contato("bruno", "Bruno Lima", OrigemCliente.Contatos("Bruno Lima"))
        agenda(celular("Bruno Lima"))
        donaEscrevePrimeiro(chat, "Bruno Lima", "dono1")
        assertTrue(bindings.separate(chat, clock - 100))
        marcador("lookup-bruno", "Bruno Lima", clientId = "bruno")

        bindings.observe(chat, "Bruno Lima", clock)

        assertFalse(bindings.get(chat)!!.blocked)
        assertNull(bindings.get(chat)!!.clientId)
        assertEquals(1, db.clientesDao().contactPreBlocks().size)
    }

    @Test fun `a marker of a client erased by lgpd is born blocked with no client`() = runBlocking {
        db.dao().saveClient(ClientEntity("apagado", "Cliente removido", "", anonymizedAt = clock))
        marcador("lookup-bruno", "Bruno Lima", clientId = "apagado")

        processor().process(batch(chat, "Bruno Lima", "e1"))

        val nasceu = bindings.get(chat)!!
        assertTrue(nasceu.blocked)
        assertNull("o cliente apagado não volta a ter conversa", nasceu.clientId)
    }

    /** O telefone conferido seria o do próprio cliente: não prova que foi ELE quem escreveu com o nome antigo (pode ser um homônimo). */
    @Test fun `old name of a renamed contact never links when no contact in the agenda has it`() = runBlocking {
        val origem = OrigemCliente.Contatos(nomeNoWhatsApp = "Carlos Zap", apelido = "Carlos Mendes")
        contato("carlos", "Carlos Mendes", origem)
        agenda(celular("Carlos Zap"))

        bindings.observe(chat, "Carlos Mendes", clock)

        assertNull(bindings.get(chat)!!.clientId)
        assertEquals(origem, decodeOrigem(db.dao().client("carlos")!!.source))
    }

    // ---- Mesma pessoa duas vezes na agenda com mesmo nome e mesmo número -----------------------------------------------

    @Test fun `duplicate contacts with the same name and the same single client phone still link`() = runBlocking {
        contato("gustavo", "Gustavo Reis", OrigemCliente.Contatos("Gustavo Reis"))
        agenda(
            celular("Gustavo Reis", "(34) 99877-1203", id = 1),
            celular("Gustavo Reis", "+55 34 99877-1203", id = 2),
            celular("gustavo  REIS", "015 34 99877-1203", id = 3),
        )

        processor().process(batch(chat, "Gustavo Reis", "e1"))

        assertEquals("gustavo", bindings.get(chat)!!.clientId)
        assertEquals(1, clientCount())
        assertEquals("contatos", db.dao().client("gustavo")!!.source)
        // Na Adega quem vem dos contatos segue por confirmar: o robô ainda pergunta o nome, com o aviso.
        assertEquals("ASK_NAME", db.dao().conversation(chat)?.step)
    }

    @Test fun `duplicate contacts with the same name still refuse when any contact has two numbers`() = runBlocking {
        contato("paulo", "Paulo Freitas", OrigemCliente.Contatos("Paulo Freitas"))
        agenda(
            celular("Paulo Freitas", telefoneNaAgenda, id = 1),
            ContatoCelular(
                2,
                "k2",
                "Paulo Freitas",
                listOf(NumeroContato(telefoneNaAgenda, null, 2, null), NumeroContato("(34) 3212-4567", null, 3, null)),
            ),
        )

        bindings.observe(chat, "Paulo Freitas", clock)

        assertNull(bindings.get(chat)!!.clientId)
        assertEquals(OrigemCliente.Contatos("Paulo Freitas"), decodeOrigem(db.dao().client("paulo")!!.source))
    }

    @Test fun `duplicate contacts with the same name still refuse when phone differs, area codes conflict, or one has no number`() = runBlocking {
        // Mesmo número nos dois contatos, mas diferente do telefone do cliente: recusa.
        contato("paulo", "Paulo Freitas", OrigemCliente.Contatos("Paulo Freitas"), phone = "34 99111-0001")
        agenda(
            celular("Paulo Freitas", "(34) 99222-0002", id = 1),
            celular("Paulo Freitas", "(34) 99222-0002", id = 2),
        )
        bindings.observe(chat, "Paulo Freitas", clock)
        assertNull(bindings.get(chat)!!.clientId)

        // Cliente sem DDD e dois contatos com mesmo assinante mas DDDs diferentes: não são o mesmo telefone.
        contato("maria", "Maria Souza", OrigemCliente.Contatos("Maria"), phone = "99877-1203")
        agenda(
            celular("Maria", "(34) 99877-1203", id = 1),
            celular("Maria", "(11) 99877-1203", id = 2),
        )
        bindings.observe(chat2, "Maria", clock)
        assertNull(bindings.get(chat2)!!.clientId)

        // Um contato com o telefone do cliente e outro sem número: recusa.
        val chat3 = "wa:" + "c".repeat(64)
        contato("diego", "Diego Costa", OrigemCliente.Contatos("Diego Costa"))
        agenda(
            celular("Diego Costa", telefoneNaAgenda, id = 1),
            ContatoCelular(2, "k2", "Diego Costa", emptyList()),
        )
        bindings.observe(chat3, "Diego Costa", clock)
        assertNull(bindings.get(chat3)!!.clientId)
    }

    // ---- DDD diferente via normalizado e ramal ----------------------------------------------------------------------

    @Test fun `recognition never links when agenda contact normalized area code differs from client area code`() = runBlocking {
        contato("maria", "Maria", OrigemCliente.Contatos("Maria"), phone = "(11) 99877-1203")
        agenda(ContatoCelular(1L, "k-maria", "Maria", listOf(NumeroContato("99877-1203", "+5534998771203", 2, null))))

        bindings.observe(chat, "Maria", clock)

        assertNull("DDD 34 (normalizado) não pode ligar ao cliente de DDD 11", bindings.get(chat)!!.clientId)
        assertEquals(OrigemCliente.Contatos("Maria"), decodeOrigem(db.dao().client("maria")!!.source))
    }

    @Test fun `recognition links when agenda contact normalized area code matches client area code`() = runBlocking {
        contato("maria", "Maria", OrigemCliente.Contatos("Maria"), phone = "(34) 99877-1203")
        agenda(ContatoCelular(1L, "k-maria", "Maria", listOf(NumeroContato("99877-1203", "+5534998771203", 2, null))))

        bindings.observe(chat, "Maria", clock)

        assertEquals("maria", bindings.get(chat)!!.clientId)
        assertEquals("contatos", db.dao().client("maria")!!.source)
    }

    @Test fun `recognition still links when only one side has an area code`() = runBlocking {
        contato("maria-sp", "Maria SP", OrigemCliente.Contatos("Maria SP"), phone = "(11) 99877-1203")
        agenda(ContatoCelular(1L, "k-sp", "Maria SP", listOf(NumeroContato("99877-1203", null, 2, null))))
        bindings.observe(chat, "Maria SP", clock)
        assertEquals("maria-sp", bindings.get(chat)!!.clientId)

        contato("maria-local", "Maria Local", OrigemCliente.Contatos("Maria Local"), phone = "99877-1203")
        agenda(ContatoCelular(2L, "k-local", "Maria Local", listOf(NumeroContato("99877-1203", "+5534998771203", 2, null))))
        bindings.observe(chat2, "Maria Local", clock)
        assertEquals("maria-local", bindings.get(chat2)!!.clientId)
    }

    @Test fun `recognition links when agenda phone has dial extension after comma`() = runBlocking {
        contato("escritorio", "Escritório", OrigemCliente.Contatos("Escritório"), phone = "(11) 3245-6789")
        agenda(ContatoCelular(3L, "k-esc", "Escritório", listOf(NumeroContato("011 3245-6789,12", null, 3, null))))

        bindings.observe(chat, "Escritório", clock)

        assertEquals("escritorio", bindings.get(chat)!!.clientId)
    }

    // ---- Mudança de rótulo em conversa conhecida com marcador de bloqueio (B) ---------------------------------------

    @Test fun `label change to pre-blocked name blocks an unlinked known conversation, clears queue session and menu and silences the message`() = runBlocking {
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chat,
                displayLabel = "+55 34 99877-1203",
                clientId = null,
                paused = false,
                lastSeenAt = clock - 5_000L,
                automationSince = clock - 10_000L,
                lastProcessedAt = clock - 5_000L,
                blocked = false,
                invalidStreak = 2,
                pausedAt = 0L,
            ),
        )
        db.dao().saveClient(ClientEntity("c-antigo", "Antigo", ""))
        db.dao().enqueue(OutboxEntity("p1", chat, "Resposta antiga", "p1"))
        db.dao().saveConversation(ConversationSessionEntity(chat, "c-antigo", "ASK_NAME", clock - 5_000L, "bk"))
        db.menus().save(ConversationMenuEntity(chat, "MAIN", "[]", clock - 5_000L))
        marcador("lookup-j1", "João")
        marcador("lookup-j2", "João")

        assertNull(processor(clock).process(batch(chat, "\u200Ejoão ", "e1", "Oi", time = clock)))

        val b = requireNotNull(bindings.get(chat))
        assertTrue(b.blocked)
        assertTrue(b.paused)
        assertEquals(0, b.invalidStreak)
        assertEquals(0L, b.pausedAt)
        assertNull("mantém o próprio clientId (nulo)", b.clientId)
        assertEquals("\u200Ejoão ", b.displayLabel)
        assertFalse(isContactPreBlock(b))
        assertEquals("CANCELLED", db.dao().outboxMessage("p1")?.state)
        assertNull(db.dao().conversation(chat))
        assertNull(db.menus().get(chat))
        assertEquals("consome apenas um marcador sem cliente", 1, db.clientesDao().contactPreBlocks().size)
        assertTrue("mensagem que trouxe o rótulo novo não recebe resposta", fake.sent.isEmpty())
        assertEquals("nenhum cliente novo criado", 1, clientCount())
        assertEquals("não lê agenda", 0, fonte.chamadas)
    }

    @Test fun `label change to pre-blocked name blocks a confirmed-client conversation keeping its client and consuming own or unlinked marker`() = runBlocking {
        // Caso 1: conversa com cliente confirmado e marcador sem cliente.
        db.dao().saveClient(ClientEntity("c-joao", "João Confirmado", "(34) 99877-1203"))
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chat,
                displayLabel = "João Antigo",
                clientId = "c-joao",
                paused = false,
                lastSeenAt = clock - 5_000L,
                automationSince = clock - 10_000L,
                lastProcessedAt = clock - 5_000L,
            ),
        )
        db.dao().enqueue(OutboxEntity("p-joao", chat, "Oi", "p-joao"))
        db.dao().saveConversation(ConversationSessionEntity(chat, "c-joao", "ASK_NAME", clock - 5_000L, "bk1"))
        db.menus().save(ConversationMenuEntity(chat, "MAIN", "[]", clock - 5_000L))
        val mSemCliente = marcador("lookup-joao", "João")

        assertNull(processor(clock).process(batch(chat, "João", "e1", "Quero pedir", time = clock)))

        val b1 = requireNotNull(bindings.get(chat))
        assertTrue(b1.blocked)
        assertTrue(b1.paused)
        assertEquals("mantém o cliente confirmado", "c-joao", b1.clientId)
        assertEquals("João", b1.displayLabel)
        assertEquals("CANCELLED", db.dao().outboxMessage("p-joao")?.state)
        assertNull(db.dao().conversation(chat))
        assertNull(db.menus().get(chat))
        assertNull("marcador sem cliente consumido", bindings.get(mSemCliente))
        assertTrue("robô não responde", fake.sent.isEmpty())

        // Caso 2: conversa com cliente confirmado e marcador do MESMO cliente (além de outro sem cliente: consome só um, o dele).
        db.dao().saveClient(ClientEntity("c-diego", "Diego Costa", "(34) 99811-2020"))
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chat2,
                displayLabel = "+55 34 99811-2020",
                clientId = "c-diego",
                paused = false,
                lastSeenAt = clock - 5_000L,
                automationSince = clock - 10_000L,
                lastProcessedAt = clock - 5_000L,
            ),
        )
        val mMesmoCliente = marcador("cliente:c-diego", "Diego Costa", clientId = "c-diego")
        val mExtra = marcador("lookup-diego-extra", "Diego Costa")

        assertNull(processor(clock).process(batch(chat2, "Diego Costa", "e2", "Oi", time = clock)))

        val b2 = requireNotNull(bindings.get(chat2))
        assertTrue(b2.blocked)
        assertEquals("c-diego", b2.clientId)
        assertNull("marcador do mesmo cliente consumido", bindings.get(mMesmoCliente))
        assertNotNull("consome apenas um marcador", bindings.get(mExtra))
        assertTrue(fake.sent.isEmpty())
    }

    @Test fun `label change to pre-blocked name keeps own clientId and leaves another client marker untouched`() = runBlocking {
        db.dao().saveClient(ClientEntity("c-outro", "Outro Cliente", "(34) 99111-0000"))
        db.dao().saveClient(ClientEntity("c-joao", "João", "(34) 99222-0000"))
        val mOutro = marcador("cliente:c-outro", "João", clientId = "c-outro")

        // Sem cliente: bloqueia, mantém clientId nulo (nunca pega o do marcador) e o marcador do outro cliente fica.
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chat,
                displayLabel = "+55 34 99877-1203",
                clientId = null,
                paused = false,
                lastSeenAt = clock - 5_000L,
                automationSince = clock - 10_000L,
                lastProcessedAt = clock - 5_000L,
            ),
        )
        assertNull(processor(clock).process(batch(chat, "João", "e1", "Oi", time = clock)))
        val b1 = requireNotNull(bindings.get(chat))
        assertTrue(b1.blocked)
        assertNull("nunca pega o cliente do marcador", b1.clientId)
        assertNotNull("marcador de outro cliente fica", bindings.get(mOutro))
        assertTrue(fake.sent.isEmpty())

        // Com cliente confirmado: o marcador é de outro cadastro com o mesmo nome. Não bloqueia, e o robô responde.
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chat2,
                displayLabel = "João Antigo",
                clientId = "c-joao",
                paused = false,
                lastSeenAt = clock - 5_000L,
                automationSince = clock - 10_000L,
                lastProcessedAt = clock - 5_000L,
            ),
        )
        assertEquals(SendResult.Sent, processor(clock).process(batch(chat2, "João", "e2", "Oi", time = clock)))
        val b2 = requireNotNull(bindings.get(chat2))
        assertFalse(b2.blocked)
        assertEquals("mantém o próprio cliente", "c-joao", b2.clientId)
        assertEquals("João", b2.displayLabel)
        assertNotNull("marcador de outro cliente continua intacto", bindings.get(mOutro))
        assertEquals(1, fake.sent.size)
    }

    @Test fun `unblocked from screen stays unblocked on same label and fallback Conversa or blank does not count as a change`() = runBlocking {
        // Provisório do robô: com cliente confirmado, o marcador de outro cliente nem bloquearia.
        db.dao().saveClient(ClientEntity("c-joao", "João", "(34) 99222-0000", source = "whatsapp", nameConfirmed = false))
        db.dao().saveClient(ClientEntity("c-outro", "Outro", "(34) 99111-0000"))
        val mOutro = marcador("cliente:c-outro", "João", clientId = "c-outro")
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chat,
                displayLabel = "+55 34 99222-0000",
                clientId = "c-joao",
                paused = false,
                lastSeenAt = clock - 10_000L,
                automationSince = clock - 20_000L,
                lastProcessedAt = clock - 10_000L,
            ),
        )

        // Mudança de rótulo bloqueia; marcador de outro cliente fica no banco.
        assertNull(processor(clock).process(batch(chat, "João", "e1", "Oi", time = clock)))
        assertTrue(bindings.get(chat)!!.blocked)
        assertNotNull(bindings.get(mOutro))
        assertTrue(fake.sent.isEmpty())

        // Desbloqueada pela tela e nova mensagem com o mesmo rótulo: continua desbloqueada e responde.
        assertEquals(1, ClientesAcoes(db).desbloquear(listOf(chat), clock + 5_000L))
        assertFalse(bindings.get(chat)!!.blocked)

        val t2 = clock + 10_000L
        assertEquals(SendResult.Sent, processor(t2).process(batch(chat, "João", "e2", "Oi", time = t2)))
        assertFalse(bindings.get(chat)!!.blocked)
        assertEquals(1, fake.sent.size)
        assertNotNull(bindings.get(mOutro))

        // Rótulo "Conversa" ou vazio seguido do mesmo nome: rótulo guardado é preservado e não conta como mudança.
        bindings.observe(chat, "Conversa", t2 + 1_000L)
        assertEquals("João", bindings.get(chat)!!.displayLabel)
        assertFalse(bindings.get(chat)!!.blocked)
        bindings.observe(chat, "   ", t2 + 2_000L)
        assertEquals("João", bindings.get(chat)!!.displayLabel)
        assertFalse(bindings.get(chat)!!.blocked)

        val t3 = t2 + 5_000L
        assertEquals(SendResult.Sent, processor(t3).process(batch(chat, "\u200Ejoão ", "e3", "1", time = t3)))
        assertFalse(bindings.get(chat)!!.blocked)
        assertEquals(2, fake.sent.size)
        assertNotNull(bindings.get(mOutro))
    }

    @Test fun `label change to a name without a marker or to an unmatchable label does nothing`() = runBlocking {
        db.dao().saveClient(ClientEntity("c-joao", "João", "(34) 99222-0000"))
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chat,
                displayLabel = "+55 34 99222-0000",
                clientId = "c-joao",
                paused = false,
                lastSeenAt = clock - 5_000L,
                automationSince = clock - 10_000L,
                lastProcessedAt = clock - 5_000L,
            ),
        )
        val mOutroNome = marcador("lookup-pedro", "Pedro")
        val mTil = marcador("lookup-til", "~Maria")

        assertEquals(SendResult.Sent, processor(clock).process(batch(chat, "Maria", "e1", "Oi", time = clock)))
        val depois = requireNotNull(bindings.get(chat))
        assertFalse(depois.blocked)
        assertEquals("Maria", depois.displayLabel)
        assertEquals("c-joao", depois.clientId)
        assertEquals(1, fake.sent.size)
        assertNotNull(bindings.get(mOutroNome))

        // Rótulo que não serve (começa com ~) também não bloqueia mesmo havendo marcador igual.
        bindings.observe(chat, "~Maria", clock + 5_000L)
        assertFalse(bindings.get(chat)!!.blocked)
        assertNotNull(bindings.get(mTil))
    }
}
