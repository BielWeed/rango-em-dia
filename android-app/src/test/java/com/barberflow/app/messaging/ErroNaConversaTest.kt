package com.barberflow.app.messaging

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteFullException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.conversation.OrderStep
import com.barberflow.app.adega.conversation.ProductionOrderEngine
import com.barberflow.app.adega.conversation.RoomOrderSessionStore
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.ResultadoDaMudanca
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.cardapio.Cardapio
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.Categoria
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.Parte
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicReference

/**
 * Um erro numa conversa não para a casa inteira (decisão de 24/12/2026). Banco, motor do restaurante, processador e porta de envio são os
 * de verdade; o motor é só embrulhado para lançar na hora pedida. Só nomes inventados.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ErroNaConversaTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager: NotificationManager get() = context.getSystemService(NotificationManager::class.java)
    private val inicio: Long =
        LocalDate.of(2026, 12, 22).atTime(12, 0).atZone(ZoneId.of("America/Sao_Paulo")).toInstant().toEpochMilli()

    private val ana = "wa:" + "a".repeat(64)
    private val bruno = "wa:" + "b".repeat(64)
    private val caio = "wa:" + "c".repeat(64)
    private val dora = "wa:" + "d".repeat(64)
    private val eva = "wa:" + "e".repeat(64)
    private val nomes = mapOf(ana to "Ana", bruno to "Bruno", caio to "Caio", dora to "Dora", eva to "Eva")

    private lateinit var db: AppDatabase
    private lateinit var bindings: ConversationBindings
    private lateinit var settings: MessagingSettings
    private lateinit var motor: MotorQueErra
    private val fake = FakeMessagingAdapter()
    private val avisos = mutableListOf<OwnerNotice>()

    @Volatile private var t: Long = inicio
    @Volatile private var expected: ConversationBinding? = null
    private var semEnvio = false
    private var seq = 0

    /** O motor de verdade, que lança o que [erro] devolver: antes do turno, ou depois de ele ter gravado tudo ([depois]). */
    private class MotorQueErra(private val real: InboundConversationEngine = ProductionOrderEngine) : InboundConversationEngine by real {
        @Volatile var erro: (InboundTurn) -> Throwable? = { null }
        @Volatile var depois = false
        @Volatile var turnos = 0
        @Volatile var aoVerMidia: () -> Unit = {}

        override fun handlesMedia(kind: MediaKind): Boolean {
            aoVerMidia()
            return real.handlesMedia(kind)
        }

        override fun open(db: AppDatabase, isBlocked: suspend (conversationId: String) -> Boolean): InboundConversationCoordinator {
            val dentro = real.open(db, isBlocked)
            return object : InboundConversationCoordinator {
                override suspend fun process(turn: InboundTurn, preservePendingPrompt: Boolean): InboundTurnResult {
                    turnos += 1
                    val falha = erro(turn)
                    if (falha != null && !depois) throw falha
                    val resultado = dentro.process(turn, preservePendingPrompt)
                    if (falha != null) throw falha
                    return resultado
                }
            }
        }
    }

    /** A porta de produção: o envio só sai se vínculo, pausa e sessão deixarem. */
    private val porta = object : MessagingAdapter {
        override suspend fun send(conversationId: String, body: String): SendResult =
            if (semEnvio) SendResult.Unavailable("Notificação indisponível") else deliverOperationalReply(
                bindings = bindings,
                settings = settings,
                expected = expected,
                conversationId = conversationId,
                now = { t },
                extraPermitted = { true },
                effect = {
                    fake.sent += conversationId to body
                    SendResult.Sent
                },
            )
    }

    private fun proc(
        enabled: suspend () -> Boolean = { !settings.paused },
        snapshotCurrent: suspend () -> Boolean = { true },
        antesDeGravarAvisos: suspend (List<OwnerNotice>) -> Unit = {},
    ) = OperationalMessageProcessor(
        db = db,
        adapter = porta,
        enabled = enabled,
        now = { t },
        onDispatch = { expected = it },
        settings = settings,
        snapshotCurrent = snapshotCurrent,
        antesDeGravarAvisos = antesDeGravarAvisos,
        conversationEngine = motor,
        onOwnerNotice = { aviso ->
            avisos += aviso
            OwnerNoticeDelivery.deliver(context, db, aviso)
        },
    )

    private fun evento(id: String, texto: String, quando: Long = t, own: Boolean = false, midia: MediaKind = MediaKind.TEXT) =
        OperationalEvent(eventKey = id, body = texto, timestamp = quando, own = own, media = midia != MediaKind.TEXT, mediaKind = midia)

    private fun lote(conversa: String, vararg eventos: OperationalEvent) =
        OperationalBatch(conversa, OperationalIdentitySource.SHORTCUT, nomes.getValue(conversa), eventos.toList())

    private fun aos(minutos: Long) {
        t = inicio + minutos * 60_000L
    }

    /** Uma mensagem nova do cliente, 20 s depois da anterior. */
    private suspend fun fala(conversa: String, texto: String, id: String = "ev-${++seq}"): SendResult? {
        t += 20_000L
        return proc().process(lote(conversa, evento(id, texto)))
    }

    private fun erraCom(vararg conversas: String, novo: () -> Throwable = { IllegalStateException("defeito") }) {
        motor.erro = { turno -> if (turno.conversationId in conversas) novo() else null }
    }

    private suspend fun erroDe(bloco: suspend () -> Unit): Throwable? = try {
        bloco()
        null
    } catch (erro: Throwable) {
        erro
    }

    private fun enviadas(conversa: String): List<String> = fake.sent.filter { it.first == conversa }.map { it.second }
    private fun avisosDeErro(): List<OwnerNotice.RoboParou> = avisos.filterIsInstance<OwnerNotice.RoboParou>()
    private suspend fun esperando(conversa: String): Boolean = isWaitingForStoreNow(db, conversa)
    private suspend fun visto(id: String): Boolean = db.dao().inboundEventCount(id) == 1
    private fun aviso(conversa: String): Notification? =
        shadowOf(manager).getNotification(conversa, StoreRequestAlerts.NOTIFICATION_ID)
    private fun Notification.titulo() = extras.getCharSequence(Notification.EXTRA_TITLE).toString()
    private fun Notification.texto() = extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString()
    private fun Notification.mudo() = groupAlertBehavior == Notification.GROUP_ALERT_SUMMARY
    private suspend fun pedidos(): Int = OrderStore(db).ordersBetween(0L, Long.MAX_VALUE).size

    private suspend fun montaCarrinho(conversa: String) {
        for (texto in listOf("Oi", "1", "1")) assertEquals("'$texto'", SendResult.Sent, fala(conversa, texto))
        assertEquals(1, requireNotNull(RoomOrderSessionStore(db).load(conversa)).state.pedido.montagem.carrinho.size)
    }

    private suspend fun chegaNoResumo(conversa: String) {
        montaCarrinho(conversa)
        for (texto in listOf("1", "1", "Rua das Flores, 120, portão azul", "1", "1")) {
            assertEquals("'$texto'", SendResult.Sent, fala(conversa, texto))
        }
        assertEquals(Parte.RESUMO, requireNotNull(RoomOrderSessionStore(db).load(conversa)).state.pedido.parte)
    }

    @Before fun prepara() = runBlocking<Unit> {
        ErrosSeguidos.zerar()
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        context.getSharedPreferences("robot_diary", Context.MODE_PRIVATE).edit().clear().commit()
        settings = MessagingSettings(context)
        settings.setListenerConnected(false)
        settings.clearLocalData()
        settings.operationalEnabled = true
        settings.paused = false
        settings.setListenerConnected(true)
        context.deleteDatabase(BANCO)
        db = Room.databaseBuilder(context, AppDatabase::class.java, BANCO).build()
        bindings = ConversationBindings(db, onLeftWaiting = { StoreRequestAlerts(context).ownerReturned(it) })
        motor = MotorQueErra()
        db.dao().saveSettings(BotSettingsEntity(paused = true))
        val loja = RoomStoreRepository(db)
        loja.saveSettings(
            StoreSettings(
                storeName = "Bistrô da Praça",
                isOpen = true,
                pixKey = "pix@bistrodapraca.exemplo",
                acceptPix = true,
                acceptCardOnDelivery = true,
                acceptCash = true,
            ),
        )
        loja.saveNeighborhood(Neighborhood(id = "centro", name = "Centro", deliveryFeeCents = 500L))
        val cardapio = CardapioDaCasa(
            cardapios = listOf(Cardapio(id = "almoco", nome = "Almoço", tipo = TipoCardapio.PRINCIPAL)),
            categorias = listOf(Categoria(id = "pratos", cardapioId = "almoco", nome = "Pratos do dia")),
            itens = listOf(Item(id = "feijoada", categoriaId = "pratos", nome = "Feijoada completa", precoCents = 3_500L)),
        )
        val turnos = (1..7).map { Turno("almoco-$it", "almoco", it, 360, 360, 1_800) }
        assertEquals(ResultadoDaMudanca.Gravada, RoomCasaRepository(db).mudar { _, _ -> cardapio to turnos })
        val antes = inicio - 86_400_000L
        for ((conversa, nome) in nomes) {
            db.dao().saveClient(
                ClientEntity(
                    id = "c-$nome",
                    name = nome,
                    phone = "",
                    source = "whatsapp",
                    nameConfirmed = true,
                    age18ConfirmedAt = antes,
                    lgpdNoticeShownAt = antes,
                    createdAt = antes,
                ),
            )
            bindings.observe(conversa, nome, inicio - 60_000L)
            assertTrue(bindings.link(conversa, "c-$nome"))
            assertTrue(bindings.resume(conversa, 0L))
        }
    }

    @After fun desmonta() {
        ErrosSeguidos.zerar()
        settings.setListenerConnected(false)
        settings.clearLocalData()
        db.close()
        context.deleteDatabase(BANCO)
    }

    // ---------- só a conversa ----------

    @Test fun `erro no turno da Ana fica so na conversa dela e o Bruno e atendido em seguida`() = runBlocking<Unit> {
        erraCom(ana)
        assertEquals(SendResult.Sent, fala(ana, "Oi", id = "a1"))
        assertEquals(listOf(ErroNaConversa.SEM_CARRINHO), enviadas(ana))
        assertTrue(esperando(ana))
        assertFalse(requireNotNull(bindings.get(ana)).paused)
        assertTrue(visto("a1"))
        assertEquals("SENT", db.dao().outboxMessage("reply:a1")?.state)

        val posto = requireNotNull(aviso(ana))
        assertEquals("O robô parou na conversa de Ana", posto.titulo())
        assertEquals("Continue pelo WhatsApp. Os outros clientes seguem atendidos.", posto.texto())
        assertEquals("Um cliente precisa da casa", posto.publicVersion.titulo())

        assertEquals(SendResult.Sent, fala(bruno, "Oi"))
        assertTrue(enviadas(bruno).isNotEmpty())
        assertFalse(esperando(bruno))
        assertFalse("sem pausa geral", settings.paused)
    }

    @Test fun `erro na hora do 1 de confirmar desfaz o pedido e diz que ele nao foi confirmado`() = runBlocking<Unit> {
        chegaNoResumo(ana)
        fake.sent.clear()
        erraCom(ana)
        motor.depois = true
        assertEquals(SendResult.Sent, fala(ana, "1", id = "confirma"))
        assertEquals("nenhum pedido gravado", 0, pedidos())
        assertEquals(listOf(ErroNaConversa.COM_CARRINHO), enviadas(ana))
        assertTrue("nenhum aviso de pedido novo", avisos.none { it is OwnerNotice.OrderCreated })
        assertEquals(1, avisosDeErro().size)
        assertEquals(
            "O pedido ainda não foi confirmado. Continue pelo WhatsApp. Os outros clientes seguem atendidos.",
            requireNotNull(aviso(ana)).texto(),
        )
        val estado = requireNotNull(RoomOrderSessionStore(db).load(ana)).state
        assertEquals(OrderStep.HANDOFF, estado.step)
        assertTrue(estado.pedido.montagem.carrinho.isEmpty())
        assertEquals("o nome fica", "Ana", db.dao().client("c-Ana")?.name)
    }

    @Test fun `pedido ja gravado e ainda nao confirmado sai junto da frase e nao se perde`() = runBlocking<Unit> {
        chegaNoResumo(ana)
        fake.sent.clear()
        semEnvio = true
        t += 20_000L
        val confirma = evento("confirma", "1")
        proc().process(lote(ana, confirma))
        assertEquals(1, pedidos())
        assertTrue(enviadas(ana).isEmpty())

        semEnvio = false
        erraCom(ana)
        t += 20_000L
        assertEquals(SendResult.Sent, proc().process(lote(ana, confirma, evento("depois", "obrigada"))))
        val unica = enviadas(ana).single()
        assertTrue(unica, unica.endsWith("\n\n" + ErroNaConversa.SEM_CARRINHO))
        assertEquals("SENT", db.dao().outboxMessage("reply:confirma")?.state)
        assertEquals("o pedido gravado continua de pé", 1, pedidos())
    }

    @Test fun `com a confirmacao de um pedido na frente a frase nao diz que ele nao foi confirmado`() = runBlocking<Unit> {
        chegaNoResumo(ana)
        val sessoes = RoomOrderSessionStore(db)
        val carrinho = requireNotNull(sessoes.load(ana)).state.pedido.montagem.carrinho
        fake.sent.clear()
        semEnvio = true
        t += 20_000L
        val confirma = evento("confirma", "1")
        proc().process(lote(ana, confirma))
        assertEquals(1, pedidos())
        // Um carrinho novo já aberto quando o turno seguinte erra, com o "recebemos o pedido" ainda por sair.
        val estado = requireNotNull(sessoes.load(ana)).state
        val pedido = estado.pedido.copy(montagem = estado.pedido.montagem.copy(carrinho = carrinho))
        sessoes.save(ana, "c-Ana", estado.copy(step = OrderStep.PEDIDO, pedido = pedido), t)
        assertTrue(RoomOrderSessionStore.temCarrinhoAberto(db, ana, "c-Ana", t))
        assertEquals("PENDING", db.dao().outboxMessage("reply:confirma")?.state)

        semEnvio = false
        erraCom(ana)
        t += 20_000L
        assertEquals(SendResult.Sent, proc().process(lote(ana, confirma, evento("depois", "mais um"))))
        val unica = enviadas(ana).single()
        assertTrue(unica, unica.endsWith("\n\n" + ErroNaConversa.SEM_CARRINHO))
        assertFalse(unica, "ainda não foi confirmado" in unica)
        assertEquals("Continue pelo WhatsApp. Os outros clientes seguem atendidos.", requireNotNull(aviso(ana)).texto())
    }

    @Test fun `erro de regra da tabela e estouro de pilha isolam so a conversa`() = runBlocking<Unit> {
        erraCom(ana) { SQLiteConstraintException("UNIQUE constraint failed") }
        assertEquals(SendResult.Sent, fala(ana, "Oi"))
        assertTrue(esperando(ana))
        erraCom(bruno) { StackOverflowError() }
        assertEquals(SendResult.Sent, fala(bruno, "Oi"))
        assertTrue(esperando(bruno))
        assertEquals(2, avisosDeErro().size)
    }

    @Test fun `carrinho que nao da para ler vale a frase sem falar de pedido`() = runBlocking<Unit> {
        montaCarrinho(ana)
        db.openHelper.writableDatabase.execSQL("UPDATE conversation_menus SET itemsJson = '{quebrado' WHERE conversationId = '$ana'")
        erraCom(ana)
        assertEquals(SendResult.Sent, fala(ana, "1"))
        assertEquals(ErroNaConversa.SEM_CARRINHO, enviadas(ana).last())
        assertTrue(esperando(ana))
    }

    @Test fun `rajada em que so uma mensagem errou fica toda vista com uma frase e um aviso`() = runBlocking<Unit> {
        motor.erro = { turno -> if (turno.body == "ruim") IllegalStateException("defeito") else null }
        t += 20_000L
        val rajada = lote(ana, evento("r1", "Oi", t - 2_000L), evento("r2", "ruim", t - 1_000L), evento("r3", "sem cebola", t))
        assertEquals(SendResult.Sent, proc().process(rajada))
        for (id in listOf("r1", "r2", "r3")) assertTrue(id, visto(id))
        assertEquals("a resposta da primeira foi desfeita junto", listOf(ErroNaConversa.SEM_CARRINHO), enviadas(ana))
        assertNotNull(aviso(ana))
        assertEquals(1, avisosDeErro().size)
    }

    @Test fun `reconectar e reler a bandeja nao processa a mensagem de novo`() = runBlocking<Unit> {
        erraCom(ana)
        t += 20_000L
        val mesmo = lote(ana, evento("a1", "Oi"))
        proc().process(mesmo)
        val turnos = motor.turnos
        repeat(3) {
            t += 60_000L
            proc().process(mesmo)
        }
        assertEquals(turnos, motor.turnos)
        assertEquals(1, enviadas(ana).size)
        assertEquals(1, avisosDeErro().size)
    }

    @Test fun `cliente isolado que escreve antes de a dona responder nao erra de novo nem le a frase duas vezes`() = runBlocking<Unit> {
        erraCom(ana)
        fala(ana, "Oi")
        val turnos = motor.turnos
        assertNull(fala(ana, "alô?", id = "a2"))
        assertNull(fala(ana, "tem alguém?", id = "a3"))
        assertEquals("o motor não roda na espera", turnos, motor.turnos)
        assertEquals(listOf(ErroNaConversa.SEM_CARRINHO), enviadas(ana))
        assertEquals(1, avisosDeErro().size)
        assertTrue(visto("a2"))
        assertTrue(visto("a3"))
        assertTrue(esperando(ana))
    }

    @Test fun `frase que nao saiu avisa a dona do mesmo jeito e sai uma vez so na mensagem seguinte`() = runBlocking<Unit> {
        erraCom(ana)
        semEnvio = true
        assertTrue(fala(ana, "Oi", id = "a1") is SendResult.Unavailable)
        assertTrue(enviadas(ana).isEmpty())
        assertEquals("O robô parou na conversa de Ana", requireNotNull(aviso(ana)).titulo())
        semEnvio = false
        aos(5)
        assertEquals(SendResult.Sent, fala(ana, "alô?"))
        assertNull(fala(ana, "alô??"))
        assertEquals(listOf(ErroNaConversa.SEM_CARRINHO), enviadas(ana))
        assertEquals("SENT", db.dao().outboxMessage("reply:a1")?.state)
    }

    /** A primeira leitura da mídia DENTRO da gravação lança; as de fora e as do isolamento, não. */
    private fun erraAoLerMidia() {
        var errou = false
        motor.aoVerMidia = {
            if (!errou && db.inTransaction()) {
                errou = true
                throw IllegalStateException("defeito")
            }
        }
    }

    @Test fun `releitura sem mensagem nova com resposta pendente troca a resposta pela frase uma vez so`() = runBlocking<Unit> {
        semEnvio = true
        t += 20_000L
        val mesmo = lote(ana, evento("audio", "áudio", midia = MediaKind.AUDIO))
        proc().process(mesmo)
        assertEquals("PENDING", db.dao().outboxMessage("reply:audio")?.state)
        assertTrue(enviadas(ana).isEmpty())

        semEnvio = false
        erraAoLerMidia()
        aos(2)
        assertEquals(SendResult.Sent, proc().process(mesmo))
        assertEquals(listOf(ErroNaConversa.SEM_CARRINHO), enviadas(ana))
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:audio")?.state)
        assertTrue(esperando(ana))
        assertEquals(1, avisosDeErro().size)

        aos(3)
        proc().process(mesmo)
        assertEquals(1, enviadas(ana).size)
        assertEquals(1, avisosDeErro().size)
    }

    /** O Room devolve o cancelamento na hora e a transação grava depois: a pausa segura o fio para garantir essa ordem. */
    @Test(timeout = 30_000)
    fun `servico encerrado enquanto entrega a conversa ainda avisa a casa`() = runBlocking<Unit> {
        erraCom(ana)
        t += 20_000L
        val servico = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        var dentro = false
        val robo = proc(antesDeGravarAvisos = {
            dentro = db.inTransaction()
            servico.cancel()
            Thread.sleep(300)
        })
        servico.launch { robo.process(lote(ana, evento("cortada", "Oi"))) }.join()
        assertTrue("o cancelamento precisa cair dentro da gravação", dentro)
        // Espera a transação solta (sem o conserto ela termina depois).
        db.runCommittedTransaction<Unit>({ false }, {}) { }
        assertTrue(visto("cortada"))
        assertTrue(esperando(ana))
        assertEquals("a casa precisa do aviso, uma vez", 1, avisosDeErro().size)
        assertNotNull(aviso(ana))
    }

    @Test fun `releitura sem mensagem nova e sem resposta pendente nao manda nada`() = runBlocking<Unit> {
        t += 20_000L
        val mesmo = lote(ana, evento("audio", "áudio", midia = MediaKind.AUDIO))
        assertEquals(SendResult.Sent, proc().process(mesmo))
        val antes = enviadas(ana)
        erraAoLerMidia()
        aos(2)
        assertNull(proc().process(mesmo))
        assertEquals(antes, enviadas(ana))
        assertFalse(esperando(ana))
        assertTrue(avisosDeErro().isEmpty())
    }

    @Test fun `cliente que apagou os dados ganha um cadastro provisorio e espera a casa`() = runBlocking<Unit> {
        val apagada = requireNotNull(db.dao().client("c-Ana")).copy(name = "Cliente removido", nameConfirmed = false, anonymizedAt = t)
        db.dao().saveClient(apagada)
        erraCom(ana)
        assertEquals(SendResult.Sent, fala(ana, "Oi", id = "a1"))
        assertEquals(listOf(ErroNaConversa.SEM_CARRINHO), enviadas(ana))
        assertTrue(esperando(ana))
        val novo = requireNotNull(db.dao().client(requireNotNull(bindings.get(ana)?.clientId)))
        assertNotEquals("c-Ana", novo.id)
        assertNull(novo.anonymizedAt)
        assertEquals(novo.id, db.dao().conversation(ana)?.clientId)
        assertEquals("o cadastro apagado não volta", apagada, db.dao().client("c-Ana"))
        assertNotNull(aviso(ana))

        fala(ana, "alô?")
        assertEquals("nenhum outro provisório", novo.id, bindings.get(ana)?.clientId)
        assertEquals(nomes.size + 1, db.dao().clients().first().size)
        assertEquals(1, enviadas(ana).size)
    }

    // ---------- o aviso no lembrete ----------

    @Test fun `o lembrete mantem o aviso do erro com o pedido nao confirmado e sem tocar`() = runBlocking<Unit> {
        montaCarrinho(ana)
        erraCom(ana)
        aos(5)
        fala(ana, "1")
        assertFalse("o primeiro toca", requireNotNull(aviso(ana)).mudo())
        aos(16)
        assertEquals(SendResult.Sent, fala(ana, "alô?"))
        val posto = requireNotNull(aviso(ana))
        assertEquals("O robô parou na conversa de Ana", posto.titulo())
        assertTrue(posto.texto(), "ainda não foi confirmado" in posto.texto())
        assertTrue("o lembrete não toca", posto.mudo())
    }

    @Test fun `o lembrete poe de volta o aviso dispensado e toca de novo depois de 30 minutos`() = runBlocking<Unit> {
        erraCom(ana)
        fala(ana, "Oi")
        manager.cancel(ana, StoreRequestAlerts.NOTIFICATION_ID)
        aos(12)
        fala(ana, "alô?")
        assertTrue(requireNotNull(aviso(ana)).mudo())
        aos(35)
        fala(ana, "tem alguém?")
        val posto = requireNotNull(aviso(ana))
        assertFalse(posto.mudo())
        assertEquals("O robô parou na conversa de Ana", posto.titulo())
        assertEquals("Continue pelo WhatsApp. Os outros clientes seguem atendidos.", posto.texto())
    }

    @Test fun `quem mandou 0 depois do erro e pediu uma pessoa tem o aviso de sempre no lembrete`() = runBlocking<Unit> {
        erraCom(ana)
        fala(ana, "Oi")
        motor.erro = { null }
        fala(ana, "0")
        fala(ana, "atendente")
        assertTrue(esperando(ana))
        aos(15)
        fala(ana, "alô?")
        assertEquals("Ana quer falar com a casa", requireNotNull(aviso(ana)).titulo())
        assertEquals(1, avisosDeErro().size)
    }

    @Test fun `fala da dona no turno desfeito continua pausando e o robo nao fala por cima`() = runBlocking<Unit> {
        aos(70)
        assertTrue(bindings.pause(ana, now = inicio))
        erraAoLerMidia()
        val dela = evento("dona", "Já estou vendo aqui com a cozinha", t - 1_000L, own = true)
        proc().process(lote(ana, dela, evento("audio", "áudio", t, midia = MediaKind.AUDIO)))
        val vinculo = requireNotNull(bindings.get(ana))
        assertTrue(vinculo.paused)
        assertTrue("a pausa conta da fala nova", vinculo.pausedAt > inicio)
        assertTrue(visto("dona"))
        assertTrue(visto("audio"))
        assertTrue(enviadas(ana).isEmpty())
        assertEquals(1, avisosDeErro().size)
    }

    // ---------- o 0 e a segunda vez ----------

    @Test fun `o 0 recomeca limpo depois do primeiro erro`() = runBlocking<Unit> {
        montaCarrinho(ana)
        erraCom(ana)
        fala(ana, "1")
        motor.erro = { null }
        assertEquals(SendResult.Sent, fala(ana, "0"))
        assertFalse(esperando(ana))
        assertNull(bindings.get(ana)?.attentionReason)
        assertNull("o aviso da casa sai junto", aviso(ana))
        assertTrue(requireNotNull(RoomOrderSessionStore(db).load(ana)).state.pedido.montagem.carrinho.isEmpty())
    }

    /** Dois erros da Ana no mesmo dia: o segundo aos 10 minutos. */
    private suspend fun erraDuasVezes() {
        erraCom(ana)
        fala(ana, "Oi")
        motor.erro = { null }
        fala(ana, "0")
        assertFalse(esperando(ana))
        aos(10)
        erraCom(ana)
        fala(ana, "1")
        motor.erro = { null }
    }

    @Test fun `na segunda vez em 24 horas a frase e o aviso mudam e o 0 e o tempo nao devolvem`() = runBlocking<Unit> {
        erraDuasVezes()
        assertEquals(ErroNaConversa.DE_NOVO, enviadas(ana).last())
        val posto = requireNotNull(aviso(ana))
        assertEquals("O robô parou de novo na conversa de Ana", posto.titulo())
        assertEquals("Atenda este cliente pelo WhatsApp até o fim. Os outros clientes seguem atendidos.", posto.texto())
        val turnos = motor.turnos

        aos(30)
        assertEquals(SendResult.Sent, fala(ana, "0"))
        assertEquals("o lembrete não oferece o 0", "A casa já foi avisada e vai te responder em breve.", enviadas(ana).last())
        assertTrue(esperando(ana))
        assertEquals("o lembrete mantém o aviso", "O robô parou de novo na conversa de Ana", requireNotNull(aviso(ana)).titulo())
        aos(5 * 60)
        fala(ana, "oi")
        assertTrue("três horas sem resposta não devolvem", esperando(ana))
        assertEquals(turnos, motor.turnos)
    }

    @Test fun `completadas 24 horas do segundo erro o 0 volta a valer`() = runBlocking<Unit> {
        erraDuasVezes()
        aos(23 * 60)
        fala(ana, "oi")
        assertTrue(esperando(ana))
        aos(24 * 60 + 5)
        fala(ana, "0")
        assertTrue("ainda não deu 24 h do segundo erro", esperando(ana))
        aos(24 * 60 + 15)
        assertEquals(SendResult.Sent, fala(ana, "0"))
        assertFalse(esperando(ana))
    }

    @Test fun `completadas 24 horas a espera esquecida tambem volta a valer`() = runBlocking<Unit> {
        erraDuasVezes()
        aos(24 * 60 + 15)
        assertEquals(SendResult.Sent, fala(ana, "oi"))
        assertFalse(esperando(ana))
    }

    @Test fun `a dona devolve a conversa a qualquer momento mesmo na segunda vez`() = runBlocking<Unit> {
        erraDuasVezes()
        t += 20_000L
        assertEquals(ReturnToRobotResult.RETURNED, bindings.returnToRobot(ana, requireWaitingForStore = true, now = t))
        assertNull(aviso(ana))
        assertEquals(SendResult.Sent, fala(ana, "Oi"))
        assertFalse(esperando(ana))
    }

    @Test fun `erro mais de 24 horas depois do primeiro volta a ser primeira vez`() = runBlocking<Unit> {
        erraCom(ana)
        fala(ana, "Oi")
        motor.erro = { null }
        fala(ana, "0")
        aos(24 * 60 + 5)
        erraCom(ana)
        fala(ana, "Oi")
        assertEquals(ErroNaConversa.SEM_CARRINHO, enviadas(ana).last())
        assertFalse(avisosDeErro().last().deNovo)
    }

    // ---------- para tudo ----------

    @Test fun `banco ruim disco cheio falta de memoria e cancelamento sobem e nada fica gravado`() = runBlocking<Unit> {
        val daCasa = listOf<() -> Throwable>(
            { SQLiteException("disk I/O error") },
            { SQLiteFullException("database or disk is full") },
            { IllegalStateException("embrulhado", SQLiteException("disk I/O error")) },
            { IllegalStateException("embrulhado", IOException("No space left on device")) },
            { OutOfMemoryError() },
            { CancellationException("parou") },
        )
        daCasa.forEachIndexed { i, novo ->
            erraCom(ana, novo = novo)
            val erro = erroDe { fala(ana, "Oi", id = "casa-$i") }
            assertEquals(novo().javaClass, erro?.javaClass)
            assertFalse("a mensagem fica por ler", visto("casa-$i"))
        }
        assertTrue(enviadas(ana).isEmpty())
        assertTrue(avisos.isEmpty())
        assertFalse(esperando(ana))
    }

    @Test fun `so e desta conversa o erro que nao tem banco nem disco em nenhuma causa`() {
        val disco = IOException("disco")
        assertFalse(ErroNaConversa.soDestaConversa(RuntimeException(RuntimeException(disco))))
        assertFalse(ErroNaConversa.soDestaConversa(IllegalStateException("x").apply { addSuppressed(SQLiteException("y")) }))
        assertFalse(ErroNaConversa.soDestaConversa(NoSuchMethodError()))
        assertTrue(ErroNaConversa.soDestaConversa(RuntimeException(SQLiteConstraintException("x"))))
        assertTrue(ErroNaConversa.soDestaConversa(NullPointerException()))
        val pilha = StackOverflowError()
        assertTrue(ErroNaConversa.paraTudo(pilha) is Exception)
        assertEquals(pilha, ErroNaConversa.paraTudo(pilha).cause)
        val memoria = OutOfMemoryError()
        assertEquals(memoria, ErroNaConversa.paraTudo(memoria))
    }

    @Test fun `erro vindo das conferencias do servico para tudo`() = runBlocking<Unit> {
        t += 20_000L
        val cheio: () -> Boolean = {
            check(!db.inTransaction()) { "disco cheio ao gravar a preferência" }
            true
        }
        assertNotNull(erroDe { proc(snapshotCurrent = { cheio() }).process(lote(ana, evento("p1", "Oi"))) })
        assertNotNull(erroDe { proc(enabled = { cheio() }).process(lote(ana, evento("p1", "Oi"))) })
        assertFalse(visto("p1"))
        assertTrue(avisos.isEmpty())
        assertFalse(esperando(ana))
    }

    @Test fun `se a gravacao do isolamento falhar para tudo sem frase nem aviso`() = runBlocking<Unit> {
        erraCom(ana)
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER falha_no_isolamento BEFORE INSERT ON outbox BEGIN SELECT RAISE(ABORT, 'teste'); END",
        )
        assertNotNull(erroDe { fala(ana, "Oi", id = "a1") })
        assertFalse("nada pela metade", visto("a1"))
        assertFalse(esperando(ana))
        assertTrue(enviadas(ana).isEmpty())
        assertTrue(avisos.isEmpty())
    }

    @Test fun `a terceira conversa seguida para tudo e religar isola a mesma mensagem como a primeira`() = runBlocking<Unit> {
        erraCom(ana, bruno, caio)
        fala(ana, "Oi")
        fala(bruno, "Oi")
        t += 20_000L
        val terceira = lote(caio, evento("c1", "Oi"))
        assertNotNull(erroDe { proc().process(terceira) })
        assertFalse("a mensagem fica por ler", visto("c1"))
        assertTrue(enviadas(caio).isEmpty())
        assertFalse(esperando(caio))
        assertEquals(2, avisosDeErro().size)

        settings.paused = true
        settings.paused = false
        t += 60_000L
        assertEquals(SendResult.Sent, proc().process(terceira))
        assertEquals(listOf(ErroNaConversa.SEM_CARRINHO), enviadas(caio))
        assertTrue(esperando(caio))
        assertEquals(3, avisosDeErro().size)
    }

    @Test fun `duas com erro uma atendida e mais uma com erro nao param a casa`() = runBlocking<Unit> {
        erraCom(ana, bruno, dora)
        fala(ana, "Oi")
        fala(bruno, "Oi")
        assertEquals(SendResult.Sent, fala(caio, "Oi"))
        assertEquals(SendResult.Sent, fala(dora, "Oi"))
        assertTrue(esperando(dora))
    }

    @Test fun `tres conversas com erro espalhadas em mais de 30 minutos nao param a casa`() = runBlocking<Unit> {
        erraCom(ana, bruno, caio)
        fala(ana, "Oi")
        aos(20)
        fala(bruno, "Oi")
        aos(40)
        assertEquals(SendResult.Sent, fala(caio, "Oi"))
        assertTrue(esperando(caio))
    }

    @Test fun `a mesma conversa errando cinco vezes nao para as outras`() = runBlocking<Unit> {
        erraCom(ana)
        repeat(5) { vez ->
            aos(2L * vez + 1)
            assertEquals("vez $vez", SendResult.Sent, fala(ana, "Oi"))
            t += 20_000L
            assertEquals(ReturnToRobotResult.RETURNED, bindings.returnToRobot(ana, now = t))
        }
        assertEquals(5, avisosDeErro().size)
        assertEquals(SendResult.Sent, fala(bruno, "Oi"))
    }

    @Test fun `na fila de verdade um erro nao fecha a fila e o terceiro seguido fecha mesmo sendo estouro de pilha`() = runBlocking<Unit> {
        motor.erro = { turno ->
            when (turno.conversationId) {
                bruno -> null
                eva -> StackOverflowError()
                else -> IllegalStateException("defeito")
            }
        }
        val fatal = AtomicReference<Exception?>(null)
        val escopo = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val fila = OperationalEventDispatcher(
            scope = escopo,
            now = { t },
            onFatalError = { fatal.set(it) },
            processAttempt = { item ->
                proc().process(item.batch, item.receivedAt, item.carriedOwnEvents)
                null
            },
        )
        fun entrega(conversa: String, id: String) = assertTrue(fila.enqueue(lote(conversa, evento(id, "Oi")), "k-$id"))
        try {
            t += 20_000L
            for ((conversa, id) in listOf(ana to "f1", bruno to "f2", caio to "f3", dora to "f4")) {
                entrega(conversa, id)
                withTimeout(20_000) { while (db.dao().outboxMessage("reply:$id")?.state != "SENT") delay(20) }
            }
            assertNull(fatal.get())
            assertFalse(fila.isClosed)
            entrega(eva, "f5")
            withTimeout(20_000) { while (!fila.isFatalHandled) delay(20) }
            assertTrue(fila.isClosed)
            assertTrue(generateSequence<Throwable>(fatal.get()) { it.cause }.take(10).any { it is StackOverflowError })
            assertFalse(visto("f5"))
        } finally {
            escopo.cancel()
        }
    }

    // ---------- aviso e diagnóstico ----------

    @Test fun `conversa sem nome conhecido avisa com um cliente`() {
        assertEquals("O robô parou na conversa de um cliente", ErroNaConversa.tituloDoAviso("Contato", deNovo = false))
        assertEquals("O robô parou de novo na conversa de um cliente", ErroNaConversa.tituloDoAviso(" ", deNovo = true))
    }

    @Test fun `o diagnostico guarda tipo ponto e etapa e nunca o texto o nome ou o telefone do cliente`() = runBlocking<Unit> {
        erraCom(ana) { IllegalStateException("Ana 34 99999-0000 mandou: portão azul; sem cebola") }
        fala(ana, "portão azul")
        val linha = RobotDiary(context).report(RobotWatchState(context), ZoneId.of("America/Sao_Paulo"))
            .single { "erro numa conversa" in it }
        assertTrue(linha, "IllegalStateException em ErroNaConversaTest.kt:" in linha)
        assertTrue(linha, linha.endsWith("ao decidir a resposta"))
        val guardado = listOf("robot_diary", "messaging_safety").joinToString {
            context.getSharedPreferences(it, Context.MODE_PRIVATE).all.toString()
        }
        for (dele in listOf("Ana", "99999", "portão", "cebola")) assertFalse(dele, dele in guardado + linha)
    }

    private companion object {
        const val BANCO = "erro-na-conversa-test.db"
    }
}
