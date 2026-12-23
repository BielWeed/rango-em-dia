package com.barberflow.app.contatos

import android.content.Context
import android.provider.ContactsContract.CommonDataKinds.Phone
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.BackupValidationError
import com.barberflow.app.BackupValidationException
import com.barberflow.app.LocalDataTransfer
import com.barberflow.app.clientesconversas.ClientesAcoes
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
import com.barberflow.app.messaging.ReturnToRobotResult
import com.barberflow.app.messaging.SendResult
import com.barberflow.app.messaging.adegaRoomEngine
import com.barberflow.app.messaging.seedAdegaCatalog
import com.barberflow.app.testOrderEntity
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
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
import java.time.Instant

/**
 * Prova por par (`outra:<marcador>:<conversa>`) e três bordas de contatos na Adega:
 * agenda cortada (`truncado`), Desfazer apagando só o `junto:` criado na importação, e pulo por
 * `CONVERSA_BLOQUEADA` considerando rótulo de telefone e `detectedPhone` sem bloquear o outro número.
 * Só nomes e telefones fictícios já usados nos testes vizinhos.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ProvaPorParEBordasTest {
    private lateinit var db: AppDatabase
    private lateinit var bindings: ConversationBindings
    private lateinit var fake: FakeMessagingAdapter
    private lateinit var fonte: FonteFalsa
    private var fonteAnterior: ContatosFonte? = null
    private var sequencia = 0

    private val t0 = Instant.parse("2026-09-16T12:00:00Z").toEpochMilli()
    private val chat1 = "wa:" + "a".repeat(64)
    private val chat2 = "wa:" + "b".repeat(64)
    private val chat3 = "wa:" + "c".repeat(64)

    private class FonteFalsa(var leitura: LeituraContatos) : ContatosFonte {
        var chamadas = 0
        override suspend fun ler(): LeituraContatos {
            chamadas++
            return leitura
        }
    }

    @Before fun setUp() = runBlocking {
        fonteAnterior = FonteDeContatos.atual
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        bindings = ConversationBindings(db)
        fake = FakeMessagingAdapter()
        fonte = FonteFalsa(LeituraContatos.Lidos(emptyList(), truncado = false))
        FonteDeContatos.atual = fonte
        db.dao().saveSettings(BotSettingsEntity(paused = false))
        seedAdegaCatalog(db)
    }

    @After fun tearDown() {
        FonteDeContatos.atual = fonteAnterior
        db.close()
    }

    private val dao get() = db.dao()
    private val clientes get() = db.clientesDao()

    private fun contato(chave: String, nome: String, vararg numeros: String) =
        ContatoCelular(chave.hashCode().toLong(), chave, nome, numeros.map { NumeroContato(it, null, Phone.TYPE_MOBILE, null) })

    private fun cliente(id: String, nome: String, telefone: String, source: String? = null, confirmado: Boolean = true) =
        ClientEntity(id, nome, telefone, source, confirmado)

    private fun conversa(
        id: String,
        rotulo: String,
        clientId: String? = null,
        bloqueada: Boolean = false,
        detectedPhone: String? = null,
        visto: Long = t0 - 5_000L,
    ) = MessagingBindingEntity(
        conversationId = id,
        displayLabel = rotulo,
        clientId = clientId,
        paused = bloqueada,
        lastSeenAt = visto,
        automationSince = t0 - 10_000L,
        lastProcessedAt = t0 - 5_000L,
        blocked = bloqueada,
        detectedPhone = detectedPhone,
    )

    private suspend fun salvarMarcador(semente: String, nome: String, marcadoEm: Long? = null, clientId: String? = null): String {
        val id = preBlockId(semente)
        dao.saveMessagingBinding(
            MessagingBindingEntity(id, nome, clientId, paused = true, lastSeenAt = 0L, blocked = true, pausedAt = 0L),
        )
        if (marcadoEm != null) gravarMarcaComHora(dao, marcadoEventKey(id), marcadoEm)
        return id
    }

    private fun processador(hora: Long) =
        OperationalMessageProcessor(db, fake, { true }, now = { hora }, conversationEngine = adegaRoomEngine())

    private fun lote(chatId: String, rotulo: String, chave: String, texto: String, hora: Long, own: Boolean = false) =
        OperationalBatch(chatId, OperationalIdentitySource.SHORTCUT, rotulo, listOf(OperationalEvent(chave, texto, hora, own)))

    // ---- 1. Prova por par (outra:<marcador>:<conversa>) -------------------------------------------------------------

    @Test
    fun `older block under previous name still blocks after agenda proves a homonym marker belongs to another person`() = runBlocking {
        val mariaOutra = contato("k-maria-outra", "Maria", "(34) 99111-1111")
        val mariaConversa = contato("k-maria-conv", "Maria", "(34) 99877-2222")
        val casos = listOf(
            "rótulo de telefone" to conversa(chat1, "+55 34 99877-2222", clientId = null),
            "~nome com detectedPhone" to conversa(chat2, "~Maria", clientId = null, detectedPhone = "5534998772222"),
        )

        for ((caso, inicial) in casos) {
            // Bloqueio antigo da pessoa com outro nome (pedido em t0), seguido de bloqueio mais novo de uma homônima (t0 + 10s).
            val mAntigo = salvarMarcador("k-maria-antigo-$caso", "Maria Trabalho", marcadoEm = t0)
            val mHomonimo = salvarMarcador(mariaOutra.chave, "Maria", marcadoEm = t0 + 10_000L)
            dao.saveMessagingBinding(inicial)
            fonte.leitura = LeituraContatos.Lidos(listOf(mariaOutra, mariaConversa), truncado = false)

            // 1. O rótulo vira "Maria": a agenda prova que mHomonimo é de outra pessoa e grava só o par (mHomonimo, conversa).
            val t1 = t0 + 20_000L
            assertEquals(caso, SendResult.Sent, processador(t1).process(lote(inicial.conversationId, "Maria", "ev-1-$caso", "Oi", t1)))
            assertFalse("não bloqueia pelo homônimo ($caso)", requireNotNull(bindings.get(inicial.conversationId)).blocked)
            assertNotNull("marcador homônimo segue intacto ($caso)", bindings.get(mHomonimo))

            // 2. Depois o rótulo vira "Maria Trabalho": o bloqueio mais antigo da própria pessoa CONTINUA valendo.
            val enviadasAntes = fake.sent.size
            val t2 = t0 + 30_000L
            assertNull(caso, processador(t2).process(lote(inicial.conversationId, "Maria Trabalho", "ev-2-$caso", "Quero pedir", t2)))
            assertTrue("bloqueio antigo continua valendo ($caso)", requireNotNull(bindings.get(inicial.conversationId)).blocked)
            assertEquals("robô fica calado ($caso)", enviadasAntes, fake.sent.size)
            assertNull("marcador antigo foi consumido ($caso)", bindings.get(mAntigo))
            assertNotNull("marcador da outra Maria segue guardado ($caso)", bindings.get(mHomonimo))
            assertEquals("grava outra: para o par ($caso)", t0 + 10_000L, dao.inboundEventAt(outraEventKey(mHomonimo, inicial.conversationId)))
            assertNull("não grava solta: para a conversa inteira ($caso)", dao.inboundEventAt(soltaEventKey(inicial.conversationId)))

            // Limpa marcadores para a próxima volta do laço.
            clientes.deleteMessagingBinding(mHomonimo)
            apagarMarcasDoMarcador(dao, mHomonimo)
        }
    }

    @Test
    fun `returned conversation proved another person by agenda records outra per pair and keeps older block under another name`() = runBlocking {
        val mariaOutra = contato("k-maria-dev-outra", "Maria", "(34) 99111-1111")
        val mariaConversa = contato("k-maria-dev-conv", "Maria", "(34) 99877-2222")
        val mAntigo = salvarMarcador("k-maria-dev-antigo", "Maria Trabalho", marcadoEm = t0)
        val mHomonimo = salvarMarcador(mariaOutra.chave, "Maria", marcadoEm = t0 + 10_000L)

        // Conversa que nasceu só pela fala da dona e foi devolvida ao robô (caminho de reconhecerNaPrimeiraMensagem).
        assertNull(processador(t0 + 11_000L).process(lote(chat1, "+55 34 99877-2222", "dona-1", "Oi", t0 + 11_000L, own = true)))
        assertEquals(ReturnToRobotResult.RETURNED, bindings.returnToRobot(chat1, now = t0 + 12_000L))
        fonte.leitura = LeituraContatos.Lidos(listOf(mariaOutra, mariaConversa), truncado = false)

        val t1 = t0 + 20_000L
        assertEquals(SendResult.Sent, processador(t1).process(lote(chat1, "Maria", "cli-1", "Oi", t1)))
        assertFalse(requireNotNull(bindings.get(chat1)).blocked)
        assertNotNull(bindings.get(mHomonimo))

        val enviadasAntes = fake.sent.size
        val t2 = t0 + 30_000L
        assertNull(processador(t2).process(lote(chat1, "Maria Trabalho", "cli-2", "Oi de novo", t2)))
        assertTrue("bloqueio antigo continua valendo", requireNotNull(bindings.get(chat1)).blocked)
        assertEquals(enviadasAntes, fake.sent.size)
        assertNull(bindings.get(mAntigo))
        assertEquals(t0 + 10_000L, dao.inboundEventAt(outraEventKey(mHomonimo, chat1)))
        assertNull("não grava solta: global", dao.inboundEventAt(soltaEventKey(chat1)))
        assertNotNull(bindings.get(mHomonimo))
    }

    @Test
    fun `proved pair stays free on later messages without agenda, re-requesting that marker blocks again, and legacy solta still holds`() = runBlocking {
        val mariaOutra = contato("k-maria-livre", "Maria", "(34) 99111-1111")
        val mariaConversa = contato("k-maria-eu", "Maria", "(34) 99877-2222")
        val mOutra = salvarMarcador(mariaOutra.chave, "Maria", marcadoEm = t0)
        dao.saveMessagingBinding(conversa(chat1, "+55 34 99877-2222"))
        fonte.leitura = LeituraContatos.Lidos(listOf(mariaOutra, mariaConversa), truncado = false)

        // 1. Primeira mudança: a agenda prova que mOutra é outra pessoa e grava outra:.
        bindings.observe(chat1, "Maria", t0 + 10_000L)
        assertFalse(requireNotNull(bindings.get(chat1)).blocked)
        assertEquals(t0, dao.inboundEventAt(outraEventKey(mOutra, chat1)))
        assertEquals(1, fonte.chamadas)

        // 2. O telefone saiu do rótulo e a agenda fica sem permissão: mesmo mudando o rótulo e voltando, o par continua livre.
        fonte.leitura = LeituraContatos.SemPermissao
        bindings.observe(chat1, "Maria Velho", t0 + 20_000L)
        bindings.observe(chat1, "Maria", t0 + 30_000L)
        assertFalse("par provado segue livre nas mensagens seguintes", requireNotNull(bindings.get(chat1)).blocked)
        assertEquals("com outra: gravada nem lê a agenda de novo", 1, fonte.chamadas)
        assertNotNull(bindings.get(mOutra))

        // 3. A dona pede de novo o bloqueio desse marcador (mesmo com relógio atrasado): marcado: supera outra: e volta a valer.
        gravarEscolhaDoDono(dao, marcadoEventKey(mOutra), t0 - 50_000L)
        val novaHora = requireNotNull(dao.inboundEventAt(marcadoEventKey(mOutra)))
        assertTrue("novo pedido supera a hora de outra:", novaHora > t0)
        bindings.observe(chat1, "Maria Velho", t0 + 40_000L)
        bindings.observe(chat1, "Maria", t0 + 50_000L)
        assertTrue("pedido mais novo do mesmo marcador volta a bloquear", requireNotNull(bindings.get(chat1)).blocked)
        assertNull("marcador foi consumido", bindings.get(mOutra))
        assertEquals("outra: saiu junto com o marcador", 0, dao.inboundEventCount(outraEventKey(mOutra, chat1)))

        // 4. Legado: solta: gravado à mão por versão antiga continua valendo contra marcador anterior.
        val mLegado = salvarMarcador("k-ana-legado", "Ana", marcadoEm = t0)
        dao.saveMessagingBinding(conversa(chat2, "+55 34 99100-0001"))
        gravarMarcaComHora(dao, soltaEventKey(chat2), t0 + 5_000L)
        bindings.observe(chat2, "Ana", t0 + 60_000L)
        assertFalse("solta: antigo continua valendo como desbloqueio à mão", requireNotNull(bindings.get(chat2)).blocked)
        assertNotNull(bindings.get(mLegado))
    }

    @Test
    fun `two markers with the same name where only one is proved another person records outra for it and blocks with the other`() = runBlocking {
        val mariaOutra = contato("k-maria-par-outra", "Maria", "(34) 99111-1111")
        val mariaMesma = contato("k-maria-par-mesma", "Maria", "(34) 99877-2222")
        fonte.leitura = LeituraContatos.Lidos(listOf(mariaOutra, mariaMesma), truncado = false)

        // Caso 1: bloquearAoMudarRotulo com dois marcadores "Maria", só um provado de outra pessoa.
        val mOutra1 = salvarMarcador(mariaOutra.chave, "Maria", marcadoEm = t0 + 1_000L)
        val mMesma1 = salvarMarcador(mariaMesma.chave, "Maria", marcadoEm = t0 + 2_000L)
        dao.saveMessagingBinding(conversa(chat1, "+55 34 99877-2222"))

        bindings.observe(chat1, "Maria", t0 + 10_000L)

        assertTrue("bloqueia pelo marcador da mesma pessoa", requireNotNull(bindings.get(chat1)).blocked)
        assertNull("marcador da mesma pessoa foi consumido", bindings.get(mMesma1))
        assertNotNull("marcador da outra pessoa continuou guardado", bindings.get(mOutra1))
        assertEquals("outra: gravada para o marcador provado de outra pessoa", t0 + 1_000L, dao.inboundEventAt(outraEventKey(mOutra1, chat1)))
        assertNull("sem solta: na conversa bloqueada", dao.inboundEventAt(soltaEventKey(chat1)))

        // Caso 2: reconhecerNaPrimeiraMensagem (conversa da dona devolvida) com dois marcadores "Maria", só um provado de outra pessoa.
        val mMesma2 = salvarMarcador(mariaMesma.chave, "Maria", marcadoEm = t0 + 3_000L)
        assertNull(processador(t0 + 11_000L).process(lote(chat2, "+55 34 99877-2222", "dona-par", "Oi", t0 + 11_000L, own = true)))
        assertEquals(ReturnToRobotResult.RETURNED, bindings.returnToRobot(chat2, now = t0 + 12_000L))

        assertNull(processador(t0 + 13_000L).process(lote(chat2, "Maria", "cli-par", "Oi", t0 + 13_000L)))

        assertTrue("bloqueia pelo marcador da mesma pessoa", requireNotNull(bindings.get(chat2)).blocked)
        assertNull("marcador da mesma pessoa foi consumido", bindings.get(mMesma2))
        assertNotNull("marcador da outra pessoa continuou guardado", bindings.get(mOutra1))
        assertEquals("outra: gravada mesmo quando o outro marcador bloqueou", t0 + 1_000L, dao.inboundEventAt(outraEventKey(mOutra1, chat2)))
        assertNull(dao.inboundEventAt(soltaEventKey(chat2)))
    }

    @Test
    fun `deleting or renaming a marker cleans up and carries outra marks keeping newest hour on merge`() = runBlocking {
        // 1. Apagar marcador pela tela (desbloquearMarcador) apaga outra: junto.
        val mApagar = salvarMarcador("k-ana-apagar", "Ana", marcadoEm = t0)
        dao.insertEvent(InboundEventEntity(outraEventKey(mApagar, chat1), t0))
        assertTrue(ClientesAcoes(db).desbloquearMarcador(mApagar))
        assertNull(dao.messagingBinding(mApagar))
        assertEquals(0, dao.inboundEventCount(outraEventKey(mApagar, chat1)))

        // 2. Troca de id em ContatosRenomeSync migra outra: para o novo id.
        dao.saveClient(cliente("c-carlos", "Carlos", "(34) 99877-1203"))
        val velhoCarlos = salvarMarcador("k-carlos-velho", "Carlos", marcadoEm = t0 + 100L, clientId = "c-carlos")
        val novoCarlos = preBlockId("k-carlos-novo")
        dao.insertEvent(InboundEventEntity(outraEventKey(velhoCarlos, chat1), t0 + 100L))
        val sync1 = ContatosRenomeSync(
            db,
            FonteFalsa(LeituraContatos.Lidos(listOf(contato("k-carlos-novo", "Carlos Silva", "(34) 99877-1203", "(34) 98888-1111")), truncado = false)),
            { true },
        ).sincronizar() as ResultadoRenomeSync.Concluido
        assertEquals(1, sync1.marcadoresAtualizados)
        assertNull(dao.inboundEventAt(outraEventKey(velhoCarlos, chat1)))
        assertEquals(t0 + 100L, dao.inboundEventAt(outraEventKey(novoCarlos, chat1)))

        // 3. Fusão de dois marcadores em ContatosRenomeSync preserva a hora mais nova de outra:, e levarJunto com mesmo id não apaga nada.
        dao.saveClient(cliente("c-diego", "Diego", "(34) 99811-2020"))
        val velhoDiego = salvarMarcador("k-diego-velho", "Diego", marcadoEm = t0 + 300L, clientId = "c-diego")
        val novoDiego = salvarMarcador("k-diego-novo", "Diego", marcadoEm = t0 + 250L, clientId = null)
        dao.insertEvent(InboundEventEntity(outraEventKey(velhoDiego, chat1), t0 + 300L))
        dao.insertEvent(InboundEventEntity(outraEventKey(novoDiego, chat1), t0 + 200L))
        dao.insertEvent(InboundEventEntity(outraEventKey(velhoDiego, chat2), t0 + 150L))
        dao.insertEvent(InboundEventEntity(outraEventKey(novoDiego, chat2), t0 + 250L))

        val sync2 = ContatosRenomeSync(
            db,
            FonteFalsa(LeituraContatos.Lidos(listOf(contato("k-diego-novo", "Diego", "(34) 99811-2020", "(34) 97777-3333")), truncado = false)),
            { true },
        ).sincronizar() as ResultadoRenomeSync.Concluido
        assertEquals(1, sync2.marcadoresAtualizados)
        assertNull(dao.inboundEventAt(outraEventKey(velhoDiego, chat1)))
        assertNull(dao.inboundEventAt(outraEventKey(velhoDiego, chat2)))
        assertEquals("fusão mantém a hora mais nova (origem maior)", t0 + 300L, dao.inboundEventAt(outraEventKey(novoDiego, chat1)))
        assertEquals("fusão mantém a hora mais nova (destino maior)", t0 + 250L, dao.inboundEventAt(outraEventKey(novoDiego, chat2)))

        levarJunto(dao, novoDiego, novoDiego)
        assertEquals("levarJunto no mesmo id preserva a marca", t0 + 300L, dao.inboundEventAt(outraEventKey(novoDiego, chat1)))
    }

    // ---- 2. Cópia de segurança com outra: ---------------------------------------------------------------------------

    @Test
    fun `backup exports and restores outra marks, restores older backup without outra, rejects malformed keys like junto, and erase clears it`() = runBlocking {
        val mOutra = salvarMarcador("k-maria-copia", "Maria", marcadoEm = t0)
        dao.saveClient(cliente("c-maria", "Maria Souza", "(34) 99877-2222"))
        dao.saveMessagingBinding(conversa(chat1, "Maria", clientId = "c-maria"))
        dao.insertEvent(InboundEventEntity(outraEventKey(mOutra, chat1), t0))
        dao.insertEvent(InboundEventEntity(juntoEventKey(mOutra, chat2), t0 + 1_000L))
        dao.insertEvent(InboundEventEntity("outra;falso", t0 + 2_000L))

        // 1. Exportação leva outra: com a hora original e ignora chave fora do prefixo.
        val exportNow = t0 + 60_000L
        val restoreNow = t0 + 120_000L
        val json = LocalDataTransfer(db, now = { exportNow }).exportJson()
        val marcasExportadas = JSONObject(json).getJSONArray("ownerMarks")
        val chavesExportadas = (0 until marcasExportadas.length()).map { marcasExportadas.getJSONObject(it).getString("key") }.toSet()
        assertTrue("outra: entra na cópia", outraEventKey(mOutra, chat1) in chavesExportadas)
        assertFalse("chave com ';' nunca entra", "outra;falso" in chavesExportadas)

        // 2. Restauração em banco novo traz outra: e mantém o par livre mesmo sem agenda.
        val outroBanco = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            LocalDataTransfer(outroBanco, now = { restoreNow }).restoreJson(json)
            assertEquals("c-maria", outroBanco.dao().messagingBinding(chat1)?.clientId)
            assertEquals(t0, outroBanco.dao().inboundEventAt(outraEventKey(mOutra, chat1)))
            assertEquals(t0 + 1_000L, outroBanco.dao().inboundEventAt(juntoEventKey(mOutra, chat2)))

            fonte.leitura = LeituraContatos.SemPermissao
            val bOutro = ConversationBindings(outroBanco)
            bOutro.observe(chat1, "Maria Velho", restoreNow + 1_000L)
            bOutro.observe(chat1, "Maria", restoreNow + 2_000L)
            assertFalse("após restaurar, outra: continua liberando o par", requireNotNull(bOutro.get(chat1)).blocked)
            assertNotNull(bOutro.get(mOutra))

            // 3. Cópia feita por versão anterior (sem nenhuma outra:, e também sem ownerMarks) continua restaurando.
            val semOutra = JSONObject(json)
            val filtradas = JSONArray()
            val originais = semOutra.getJSONArray("ownerMarks")
            for (i in 0 until originais.length()) {
                val obj = originais.getJSONObject(i)
                if (!obj.getString("key").startsWith(OUTRA_EVENT_PREFIX)) filtradas.put(obj)
            }
            semOutra.put("ownerMarks", filtradas)
            LocalDataTransfer(outroBanco, now = { restoreNow + 10_000L }).restoreJson(semOutra.toString())
            assertNotNull(outroBanco.dao().messagingBinding(mOutra))
            assertEquals(0, outroBanco.dao().inboundEventCount(outraEventKey(mOutra, chat1)))
            assertEquals(t0 + 1_000L, outroBanco.dao().inboundEventAt(juntoEventKey(mOutra, chat2)))

            val semOwnerMarks = JSONObject(json).apply { remove("ownerMarks") }.toString()
            LocalDataTransfer(outroBanco, now = { restoreNow + 20_000L }).restoreJson(semOwnerMarks)
            assertNotNull(outroBanco.dao().messagingBinding(mOutra))

            // 4. Chaves malformadas ou órfãs de outra: são descartadas exatamente como as de junto:, sem virar linha no banco.
            val marcadorAusente = preBlockId("k-nao-existe")
            val ruins = listOf(
                "outra:$mOutra" to t0,
                "outra:id-curto:$chat1" to t0,
                "outra:$mOutra:id-curto" to t0,
                "outra:${mOutra.uppercase()}:$chat1" to t0,
                "outra:$mOutra:$chat1:extra" to t0,
                outraEventKey(marcadorAusente, chat1) to t0,
                outraEventKey(mOutra, chat3) to 5_000_000_000_000L,
                "junto:$mOutra" to t0,
                "junto:$mOutra:id-curto" to t0,
                juntoEventKey(marcadorAusente, chat1) to t0,
            )
            val comRuins = JSONObject(json)
            val listaComRuins = comRuins.getJSONArray("ownerMarks")
            for ((chaveRuim, horaRuim) in ruins) {
                listaComRuins.put(JSONObject().put("key", chaveRuim).put("at", horaRuim))
            }
            LocalDataTransfer(outroBanco, now = { restoreNow + 30_000L }).restoreJson(comRuins.toString())
            for ((chaveRuim, _) in ruins) {
                assertEquals("chave malformada ou órfã não entra: $chaveRuim", 0, outroBanco.dao().inboundEventCount(chaveRuim))
            }
            assertEquals("outra: válida segue restaurada", t0, outroBanco.dao().inboundEventAt(outraEventKey(mOutra, chat1)))

            // Estrutura inválida em ownerMarks continua recusando a cópia inteira.
            val corrompida = JSONObject(json).put(
                "ownerMarks",
                JSONArray().put(JSONObject().put("key", outraEventKey(mOutra, chat1)).put("at", -5L)),
            ).toString()
            val erro = runCatching { LocalDataTransfer(outroBanco, now = { restoreNow + 40_000L }).restoreJson(corrompida) }
                .exceptionOrNull() as? BackupValidationException
            assertEquals(BackupValidationError.CORRUPTED_DATA, erro?.error)

            // 5. Apagar todos os dados remove outra: junto com o resto de inbound_events.
            LocalDataTransfer(outroBanco).erase()
            assertEquals(0, outroBanco.dao().inboundEventCount(outraEventKey(mOutra, chat1)))
        } finally {
            outroBanco.close()
        }
    }

    // ---- 3. Agenda cortada (truncado = true) ------------------------------------------------------------------------

    @Test
    fun `truncated agenda disables matching by conversation phone for phone label and detectedPhone while keeping conversaProvadaDeOutraPessoa`() {
        val mariaConfirmada = cliente("c-maria-conf", "Maria Souza", "", source = "whatsapp", confirmado = true)
        val mariaProvisoria = cliente("c-maria-prov", "Contato", "", source = "whatsapp", confirmado = false)
        val maria = contato("k-maria", "Maria Souza", "(34) 99877-1203")
        val chatRotuloConf = conversa(chat1, "+55 34 99877-1203", "c-maria-conf")
        val chatDetConf = conversa(chat2, "~Maria", "c-maria-conf", detectedPhone = "5534998771203")
        val chatRotuloProv = conversa(chat1, "+55 34 99877-1203", "c-maria-prov")
        val chatDetProv = conversa(chat2, "~Maria", "c-maria-prov", detectedPhone = "5534998771203")

        // Confirmado sem telefone: reconhecido com agenda inteira, Livre quando truncada (rótulo e detectedPhone).
        for ((caso, chat) in listOf("rótulo" to chatRotuloConf, "detectedPhone" to chatDetConf)) {
            val inteira = reconhecerContatos(listOf(maria), listOf(mariaConfirmada), listOf(chat), truncado = false).single()
            assertEquals(caso, Reconhecimento.JaEClientePeloWhatsApp("c-maria-conf"), inteira.reconhecimento)

            val cortada = reconhecerContatos(listOf(maria), listOf(mariaConfirmada), listOf(chat), truncado = true).single()
            assertEquals("agenda cortada não casa confirmado ($caso)", Reconhecimento.Livre, cortada.reconhecimento)
            assertNull(caso, cortada.conversaId)
            assertNull(caso, cortada.numeroDoRotulo)
        }

        // Provisório do robô: reconhecido com agenda inteira, Livre quando truncada (rótulo e detectedPhone).
        for ((caso, chat) in listOf("rótulo" to chatRotuloProv, "detectedPhone" to chatDetProv)) {
            val inteira = reconhecerContatos(listOf(maria), listOf(mariaProvisoria), listOf(chat), truncado = false).single()
            assertEquals(caso, Reconhecimento.JaConversou(chat.conversationId), inteira.reconhecimento)
            assertEquals(caso, "c-maria-prov", inteira.provisorioId)

            val cortada = reconhecerContatos(listOf(maria), listOf(mariaProvisoria), listOf(chat), truncado = true).single()
            assertEquals("agenda cortada não casa provisório ($caso)", Reconhecimento.Livre, cortada.reconhecimento)
            assertNull(caso, cortada.conversaId)
            assertNull(caso, cortada.provisorioId)
        }

        // Controle da Adega: conversaProvadaDeOutraPessoa só compara o contato com a conversa e continua valendo mesmo truncada.
        val anaFreguesa = cliente("c-ana", "Ana", "", source = "whatsapp", confirmado = true)
        val chatAnaOutra = conversa(chat3, "Ana", "c-ana", detectedPhone = "5534993000003")
        val anaContato = contato("k-ana-outra", "Ana", "(34) 99100-0001")
        val resAna = reconhecerContatos(listOf(anaContato), listOf(anaFreguesa), listOf(chatAnaOutra), truncado = true).single()
        assertEquals("prova local de outra pessoa continua valendo com agenda cortada", Reconhecimento.Livre, resAna.reconhecimento)
        assertNull(resAna.conversaId)
    }

    @Test
    fun `import with truncated agenda neither completes phone nor confirms provisional client by phone label or detectedPhone`() = runBlocking {
        val maria = contato("k-maria", "Maria Souza", "(34) 99877-1203")
        val casos = listOf(
            "rótulo de telefone" to conversa(chat1, "+55 34 99877-1203", "c-maria"),
            "~nome com detectedPhone" to conversa(chat2, "~Maria", "c-maria", detectedPhone = "5534998771203"),
        )

        for ((caso, chat) in casos) {
            // 1. Cliente confirmado sem telefone: mesmo vindo em completarTelefone da tela, não completa quando a leitura ao gravar é truncada.
            val bancoConf = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java)
                .allowMainThreadQueries().build()
            try {
                bancoConf.dao().saveClient(cliente("c-maria", "Maria Souza", "", source = "whatsapp", confirmado = true))
                bancoConf.dao().saveMessagingBinding(chat)
                val listaTela = reconhecerContatos(
                    listOf(maria), bancoConf.clientesDao().allClients(), bancoConf.clientesDao().allMessagingBindings(), truncado = false,
                )
                val escolhas = ContatosEscolhas(emptyList(), listaTela.filter { it.reconhecimento is Reconhecimento.JaEClientePeloWhatsApp })
                assertEquals(caso, 1, escolhas.completarTelefone.size)

                val imp = ContatosImportacao(
                    bancoConf,
                    FonteFalsa(LeituraContatos.Lidos(listOf(maria), truncado = true)),
                    agora = { t0 },
                    novoId = { "trunc-c-${++sequencia}" },
                )
                val recibo = (imp.gravar(escolhas) as ResultadoGravacao.Gravado).recibo
                assertEquals("agenda cortada não completa telefone ($caso)", 0, recibo.telefonesCompletados)
                assertEquals(caso, "", bancoConf.dao().client("c-maria")!!.phone)
            } finally {
                bancoConf.close()
            }

            // 2. Provisório do robô: com agenda cortada, não aproveita o provisório; cria cadastro novo e mantém o provisório e o pedido.
            val bancoProv = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java)
                .allowMainThreadQueries().build()
            try {
                val provAntes = cliente("c-maria", "Contato", "", source = "whatsapp", confirmado = false)
                bancoProv.dao().saveClient(provAntes)
                bancoProv.dao().saveMessagingBinding(chat)
                bancoProv.orders().insertOrder(testOrderEntity(id = "p-trunc", orderNumber = 1, clientId = "c-maria", status = "NEW"))
                val listaTela = reconhecerContatos(
                    listOf(maria), bancoProv.clientesDao().allClients(), bancoProv.clientesDao().allMessagingBindings(), truncado = true,
                )
                val escolhas = ContatosEscolhas(escolhasValidas(listaTela, mapOf(maria.chave to MarcaContato(TipoEscolha.CLIENTE))), emptyList())
                val imp = ContatosImportacao(
                    bancoProv,
                    FonteFalsa(LeituraContatos.Lidos(listOf(maria), truncado = true)),
                    agora = { t0 },
                    novoId = { "trunc-p-${++sequencia}" },
                )
                val recibo = (imp.gravar(escolhas) as ResultadoGravacao.Gravado).recibo
                assertEquals(caso, 1, recibo.clientesNovos)
                assertEquals("provisório intocado ($caso)", provAntes, bancoProv.dao().client("c-maria"))
                assertEquals(caso, 1, bancoProv.clientesDao().orderRowCount("c-maria"))
                val criado = bancoProv.clientesDao().allClients().single { it.id != "c-maria" }
                assertEquals(caso, "(34) 99877-1203", criado.phone)
                assertFalse("na Adega o nome segue por confirmar", criado.nameConfirmed)
            } finally {
                bancoProv.close()
            }
        }
    }

    // ---- 4. Desfazer preserva junto: anterior e apaga só o criado agora ---------------------------------------------

    @Test
    fun `undo of import preserves earlier junto marks and deletes only the junto created by this import if unchanged`() = runBlocking {
        val ana = contato("k-ana-junto-undo", "Ana", "(34) 99100-0001", "(34) 99200-0002", "(34) 99300-0003")
        val mAna = preBlockId(ana.chave)
        val tAntes = t0 - 60_000L
        val tAgora = t0 + 60_000L

        // Escolhas montadas como se a tela ainda não visse o marcador (igual ao caso de reimportação / corrida).
        val escolhas = ContatosEscolhas(
            escolhasValidas(reconhecerContatos(listOf(ana), emptyList(), emptyList(), truncado = false), mapOf(ana.chave to MarcaContato(TipoEscolha.BLOQUEAR))),
            emptyList(),
        )

        // Parte 1: chat1 já tinha junto: anterior (tAntes) mesmo estando desbloqueada agora; chat2 ganha junto: nesta importação (tAgora).
        dao.saveMessagingBinding(conversa(chat1, "+55 34 99100-0001", bloqueada = false))
        dao.saveMessagingBinding(conversa(chat2, "+55 34 99200-0002", bloqueada = false))
        salvarMarcador(ana.chave, "Ana", marcadoEm = tAntes)
        dao.insertEvent(InboundEventEntity(juntoEventKey(mAna, chat1), tAntes))

        fonte.leitura = LeituraContatos.Lidos(listOf(ana), truncado = false)
        val imp = ContatosImportacao(db, fonte, agora = { tAgora }, novoId = { "junto-u-${++sequencia}" })
        val recibo1 = (imp.gravar(escolhas) as ResultadoGravacao.Gravado).recibo

        assertEquals("junto: anterior manteve a hora original", tAntes, dao.inboundEventAt(juntoEventKey(mAna, chat1)))
        assertEquals("novo junto: criado com a hora desta importação", tAgora, dao.inboundEventAt(juntoEventKey(mAna, chat2)))

        assertTrue(imp.desfazer(recibo1) is ResultadoDesfazer.Desfeito)

        assertEquals("Desfazer preservou o junto: anterior", tAntes, dao.inboundEventAt(juntoEventKey(mAna, chat1)))
        assertNull("Desfazer apagou só o junto: criado nesta importação", dao.inboundEventAt(juntoEventKey(mAna, chat2)))
        assertEquals("hora do marcador renovado também voltou", tAntes, dao.inboundEventAt(marcadoEventKey(mAna)))
        assertNotNull("marcador anterior continuou no banco", dao.messagingBinding(mAna))

        // Parte 2: se o junto: criado agora mudou de hora antes do Desfazer, ele não é apagado.
        val recibo2 = (imp.gravar(escolhas) as ResultadoGravacao.Gravado).recibo
        assertEquals(tAgora, dao.inboundEventAt(juntoEventKey(mAna, chat2)))
        gravarMarcaComHora(dao, juntoEventKey(mAna, chat2), tAgora + 99_000L)

        assertTrue(imp.desfazer(recibo2) is ResultadoDesfazer.Desfeito)

        assertEquals("junto: alterado depois da importação é preservado", tAgora + 99_000L, dao.inboundEventAt(juntoEventKey(mAna, chat2)))
        assertEquals(tAntes, dao.inboundEventAt(juntoEventKey(mAna, chat1)))
    }

    // ---- 5. Número de conversa bloqueada é pulado; o outro número do mesmo contato não ------------------------------

    @Test
    fun `importing a contact whose chosen phone belongs to a blocked conversation outside atual conversaId is skipped`() = runBlocking {
        val maria = contato("k-maria-bloq", "Maria Souza", "(34) 99877-1203")
        val casos = listOf(
            "rótulo de telefone sem cliente" to conversa(chat1, "+55 34 99877-1203", clientId = null, bloqueada = true),
            "~nome com detectedPhone sem cliente" to conversa(chat2, "~Maria", clientId = null, bloqueada = true, detectedPhone = "5534998771203"),
            "outro nome com detectedPhone sem cliente" to conversa(chat3, "João", clientId = null, bloqueada = true, detectedPhone = "5534998771203"),
        )

        for ((caso, chatBloqueado) in casos) {
            val banco = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java)
                .allowMainThreadQueries().build()
            try {
                banco.dao().saveMessagingBinding(chatBloqueado)
                val lista = reconhecerContatos(
                    listOf(maria), banco.clientesDao().allClients(), banco.clientesDao().allMessagingBindings(), truncado = false,
                )
                assertNull("sem cliente, a conversa não entrou em atual.conversaId ($caso)", lista.single().conversaId)
                val escolhas = ContatosEscolhas(escolhasValidas(lista, mapOf(maria.chave to MarcaContato(TipoEscolha.CLIENTE))), emptyList())
                val imp = ContatosImportacao(
                    banco,
                    FonteFalsa(LeituraContatos.Lidos(listOf(maria), truncado = false)),
                    agora = { t0 },
                    novoId = { "bloq-tel-${++sequencia}" },
                )

                val recibo = (imp.gravar(escolhas) as ResultadoGravacao.Gravado).recibo

                assertEquals(caso, 0, recibo.clientesNovos)
                assertEquals(
                    "pula como CONVERSA_BLOQUEADA ($caso)",
                    listOf("Maria Souza" to MotivoPulo.CONVERSA_BLOQUEADA),
                    recibo.linhas.filterIsInstance<LinhaImportacao.Pulado>().map { it.nome to it.motivo },
                )
                assertTrue(caso, banco.clientesDao().allClients().isEmpty())
            } finally {
                banco.close()
            }
        }
    }

    @Test
    fun `two-number contact skips when choosing the blocked number and imports cleanly when choosing the other number`() = runBlocking {
        val mariaDois = contato("k-maria-dois-bloq", "Maria Souza", "(34) 99877-1203", "(34) 3214-5566")
        val casos = listOf<Pair<String, Pair<ClientEntity?, MessagingBindingEntity>>>(
            "rótulo sem cliente" to (null to conversa(chat1, "+55 34 99877-1203", clientId = null, bloqueada = true)),
            "~nome com detectedPhone sem cliente" to (null to conversa(chat2, "~Maria", clientId = null, bloqueada = true, detectedPhone = "5534998771203")),
        )

        for ((caso, par) in casos) {
            val (provisorio, chatBloqueado) = par
            val banco = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java)
                .allowMainThreadQueries().build()
            try {
                if (provisorio != null) banco.dao().saveClient(provisorio)
                banco.dao().saveMessagingBinding(chatBloqueado)
                val imp = ContatosImportacao(
                    banco,
                    FonteFalsa(LeituraContatos.Lidos(listOf(mariaDois), truncado = false)),
                    agora = { t0 },
                    novoId = { "dois-bloq-${++sequencia}" },
                )
                val lista = reconhecerContatos(
                    listOf(mariaDois), banco.clientesDao().allClients(), banco.clientesDao().allMessagingBindings(), truncado = false,
                )

                // 1. Escolhendo o número da conversa bloqueada (índice 0): pula com CONVERSA_BLOQUEADA.
                val escolhaBloqueado = ContatosEscolhas(
                    escolhasValidas(lista, mapOf(mariaDois.chave to MarcaContato(TipoEscolha.CLIENTE, indiceNumero = 0))),
                    emptyList(),
                )
                val reciboBloq = (imp.gravar(escolhaBloqueado) as ResultadoGravacao.Gravado).recibo
                assertEquals(caso, 0, reciboBloq.clientesNovos)
                assertEquals(
                    "número bloqueado é pulado ($caso)",
                    listOf("Maria Souza" to MotivoPulo.CONVERSA_BLOQUEADA),
                    reciboBloq.linhas.filterIsInstance<LinhaImportacao.Pulado>().map { it.nome to it.motivo },
                )

                // 2. Escolhendo o OUTRO número do mesmo contato (índice 1): NÃO é pulado, cria cliente com o outro número.
                val escolhaOutro = ContatosEscolhas(
                    escolhasValidas(lista, mapOf(mariaDois.chave to MarcaContato(TipoEscolha.CLIENTE, indiceNumero = 1))),
                    emptyList(),
                )
                val reciboOutro = (imp.gravar(escolhaOutro) as ResultadoGravacao.Gravado).recibo
                assertEquals("outro número do contato não é pulado ($caso)", 1, reciboOutro.clientesNovos)
                assertTrue(caso, reciboOutro.linhas.filterIsInstance<LinhaImportacao.Pulado>().isEmpty())
                val novo = banco.clientesDao().allClients().single { it.id != provisorio?.id }
                assertEquals(caso, "Maria Souza", novo.name)
                assertEquals(caso, "(34) 3214-5566", novo.phone)
                assertFalse("na Adega o nome segue por confirmar ($caso)", novo.nameConfirmed)
                assertEquals("conversa bloqueada do 1º número continua intocada ($caso)", chatBloqueado, banco.dao().messagingBinding(chatBloqueado.conversationId))
                if (provisorio != null) {
                    assertEquals("provisório do 1º número continua intocado ($caso)", provisorio, banco.dao().client(provisorio.id))
                }
            } finally {
                banco.close()
            }
        }
    }
}
