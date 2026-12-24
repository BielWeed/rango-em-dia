package com.barberflow.app.messaging

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.Looper
import android.service.notification.StatusBarNotification
import com.barberflow.app.activation.ActivationPlan
import com.barberflow.app.activation.ActivationView
import com.barberflow.app.adega.data.CardapioCodec
import com.barberflow.app.adega.data.RestauranteEntity
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.cardapio.Cardapio
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.update.SharedPrefsUpdateCheckStore
import com.barberflow.app.update.UpdateNotification
import com.barberflow.app.update.VerifiedUpdate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowNotificationManager
import org.robolectric.util.ReflectionHelpers
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID

/**
 * P49 (24/12): no Android 16 o sistema cala o aviso solto que chega quando já há outro nosso na bandeja. Todo aviso com som vai num
 * grupo só, sem resumo; o pedido esperando a casa sai como alarme quando o "não perturbe" está desligado.
 *
 * O Robolectric daqui vai até o Android 15 (SDK 35): o Android 16 é o 35 com o número da versão trocado, que é o que o nosso código lê.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AvisoNoGrupoTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val manager: NotificationManager get() = context.getSystemService(NotificationManager::class.java)
    private val saoPaulo = ZoneId.of("America/Sao_Paulo")
    private var sdkDeVerdade = 0

    @Before fun preparar() {
        sdkDeVerdade = Build.VERSION.SDK_INT
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        limpar()
    }

    @After fun desfazer() {
        noAndroid(sdkDeVerdade)
        limpar()
    }

    private fun noAndroid(sdk: Int) = ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", sdk)

    private fun limpar() {
        for (nome in listOf(
            "messaging_safety", "robot_watch", BatteryReminder.PREFS_FILE, PaidReminder.PREFS_FILE, TrialReminder.PREFS_FILE,
            CasaFechadaReminder.PREFS_FILE, SharedPrefsUpdateCheckStore.PREFS_NAME,
        )) context.getSharedPreferences(nome, Context.MODE_PRIVATE).edit().clear().commit()
        BlindWindowNotice(context).clear()
        MessagingSettings(context).apply { operationalEnabled = true; paused = false }
        manager.cancelAll()
        manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
    }

    // ---------- cada aviso do app que pode tocar ----------

    private fun pedido(kind: OrderNoticeKind) = OrderNotice(kind, "p1", 7, "Ana", 4_500L, "Centro")

    private fun visao(plano: ActivationPlan, fim: Instant) = UUID.fromString("22222222-2222-4222-8222-222222222222").let { id ->
        ActivationView(
            initialized = true, deviceCode = "ABCD-EFGH", activated = true, problem = null, plan = plano,
            expiresAt = fim.takeIf { plano == ActivationPlan.PAID }, licenseId = id.takeIf { plano == ActivationPlan.PAID },
            trialExpiresAt = fim.takeIf { plano == ActivationPlan.TRIAL }, trialLicenseId = id.takeIf { plano == ActivationPlan.TRIAL },
        )
    }

    private fun casaFechada() {
        val turnos = (1..7).map { Turno("t-$it", "p1", it, 18 * 60, 18 * 60, 23 * 60) }
        val casa = RestauranteEntity(
            cardapioJson = CardapioCodec.encode(CardapioDaCasa(cardapios = listOf(Cardapio("p1", "Pizzas"))), turnos),
            fechadaPelaCasa = RestauranteEntity.SEMPRE,
        )
        val aviso = CasaFechadaReminder(context, zone = { saoPaulo })
        aviso.notifyIfDue(casa, ZonedDateTime.of(2026, 12, 24, 15, 0, 0, 0, saoPaulo).toInstant())
        aviso.notifyIfDue(casa, ZonedDateTime.of(2026, 12, 25, 18, 10, 0, 0, saoPaulo).toInstant())
    }

    /** Fim do plano: sábado, 18/04/2026, 23:59 de São Paulo; o "agora" é a terça anterior, ao meio-dia. */
    private val fimDoPlano = Instant.parse("2026-04-19T02:59:59Z")

    private val comSom: Map<String, () -> Unit> = linkedMapOf(
        "pedido novo" to { OrderAlerts(context).raise(pedido(OrderNoticeKind.CREATED)) },
        "pedido cancelado" to { OrderAlerts(context).raise(pedido(OrderNoticeKind.CANCELLED)) },
        "lembrete de 5 e 15 min" to { OrderAlerts(context).lembrar(1, 5) },
        "cliente quer falar" to { StoreRequestAlerts(context).raise("c1", "Ana") },
        "erro na conversa" to { StoreRequestAlerts(context).raiseRoboParou(OwnerNotice.RoboParou("c1", false, false, 1L), "Ana") },
        "comprovante de Pix" to { AvisoDeOlhar(context).avisar("c1", "Ana", AttentionReason.PIX_RECEIPT, false) },
        "robô parou" to { RobotAlerts(context).raise(RobotAlertKind.FALHAS) },
        "pausa da hora" to { RobotAlerts(context).raise(RobotAlertKind.PAUSA_HORA, System.currentTimeMillis() + 3_600_000L) },
        "dados danificados" to { RobotAlerts(context).raiseDataDamaged() },
        "bateria" to { BatteryReminder(context).check(false) },
        "clientes sem resposta" to {
            BlindWindowNotice(context).record(System.currentTimeMillis(), "c1", "Ana")
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        },
        "casa fechada" to { casaFechada() },
        "fim do plano" to { PaidReminder(context, zone = { saoPaulo }).notifyIfDue(visao(ActivationPlan.PAID, fimDoPlano), Instant.parse("2026-04-14T15:00:00Z")) },
        "fim do teste" to { TrialReminder(context, zone = { saoPaulo }).notifyIfDue(visao(ActivationPlan.TRIAL, fimDoPlano), fimDoPlano.minus(Duration.ofHours(30))) },
        "versão nova" to {
            UpdateNotification(context).notifyIfNew(
                VerifiedUpdate(99, "9.9.9", "https://updates.example.test/v99.apk", "a".repeat(64), 1_900_000_000_000L),
                installedVersionCode = 1,
                manifestIssuedAt = 5L,
            )
        },
    )

    /** Os que podem nascer calados (dentro da guarda de 30 min): continuam calados, no mesmo grupo. */
    private val calados: Map<String, () -> Unit> = linkedMapOf(
        "cliente quer falar, calado" to { StoreRequestAlerts(context).raise("c1", "Ana", silent = true) },
        "erro na conversa, calado" to { StoreRequestAlerts(context).raiseRoboParou(OwnerNotice.RoboParou("c1", false, true, 1L), "Ana", silencioso = true) },
        "comprovante de Pix, calado" to { AvisoDeOlhar(context).avisar("c1", "Ana", AttentionReason.PIX_RECEIPT, true) },
    )

    private fun postar(nome: String, como: () -> Unit): Notification {
        limpar()
        como()
        val naBandeja = shadowOf(manager).allNotifications
        assertEquals("$nome: um aviso na bandeja", 1, naBandeja.size)
        return naBandeja.single()
    }

    /** A regra que o próprio Android aplica: filho ou resumo de grupo calado não toca (método oculto, o mesmo dos outros testes). */
    private fun caladoPeloGrupo(aviso: Notification) =
        Notification::class.java.getMethod("suppressAlertingDueToGrouping").invoke(aviso) as Boolean

    // ---------- o grupo ----------

    @Test fun `no Android 16 todo aviso com som vai no mesmo grupo, sem resumo, e continua tocando`() {
        noAndroid(36)
        for ((nome, como) in comSom) {
            val aviso = postar(nome, como)
            assertEquals("$nome: grupo", GRUPO_DOS_AVISOS, aviso.group)
            assertEquals("$nome: nenhum resumo", 0, aviso.flags and Notification.FLAG_GROUP_SUMMARY)
            assertTrue("$nome: o grupo não pode calar", !caladoPeloGrupo(aviso))
            assertEquals("$nome: quem toca é o filho, declarado", Notification.GROUP_ALERT_CHILDREN, aviso.groupAlertBehavior)
        }
    }

    @Test fun `no Android 16 o aviso que nasce calado fica no nosso grupo sem ganhar som`() {
        noAndroid(36)
        for ((nome, como) in calados) {
            val aviso = postar(nome, como)
            assertEquals("$nome: grupo", GRUPO_DOS_AVISOS, aviso.group)
            assertTrue("$nome: segue calado", caladoPeloGrupo(aviso))
            assertEquals("$nome: só o resumo tocaria", Notification.GROUP_ALERT_SUMMARY, aviso.groupAlertBehavior)
            assertNull("$nome: sem som", aviso.sound)
            assertNull("$nome: sem vibração", aviso.vibrate)
        }
    }

    @Test fun `antes do Android 16 nada muda no grupo`() {
        for (sdk in listOf(34, 35)) {
            noAndroid(sdk)
            for ((nome, como) in comSom) {
                val aviso = postar(nome, como)
                assertNull("$nome no $sdk", aviso.group)
                assertEquals("$nome no $sdk: sem declarar nada", Notification.GROUP_ALERT_ALL, aviso.groupAlertBehavior)
            }
            // O calado já nascia no grupo "silent" do androidx, e continua nele.
            for ((nome, como) in calados) assertEquals("$nome no $sdk", "silent", postar(nome, como).group)
        }
    }

    // ---------- a categoria ----------

    private val esperamACasa = listOf("pedido novo", "lembrete de 5 e 15 min")

    @Test fun `no Android 15 e 16 com o nao perturbe desligado so o pedido esperando a casa sai como alarme`() {
        for (sdk in listOf(35, 36)) {
            noAndroid(sdk)
            for ((nome, como) in comSom) {
                val categoria = postar(nome, como).category
                if (nome in esperamACasa) assertEquals("$nome no $sdk", Notification.CATEGORY_ALARM, categoria)
                else assertNotEquals("$nome no $sdk nunca é alarme", Notification.CATEGORY_ALARM, categoria)
            }
        }
    }

    @Test fun `antes do Android 15 o pedido esperando continua evento`() {
        noAndroid(34)
        for (nome in esperamACasa) assertEquals(nome, Notification.CATEGORY_EVENT, postar(nome, comSom.getValue(nome)).category)
    }

    @Test fun `com o nao perturbe ligado ou desconhecido o pedido esperando continua evento`() {
        for (sdk in listOf(35, 36)) {
            noAndroid(sdk)
            for (filtro in listOf(
                NotificationManager.INTERRUPTION_FILTER_UNKNOWN,
                NotificationManager.INTERRUPTION_FILTER_PRIORITY,
                NotificationManager.INTERRUPTION_FILTER_NONE,
                NotificationManager.INTERRUPTION_FILTER_ALARMS,
            )) {
                for (nome in esperamACasa) {
                    // O filtro entra depois de [limpar]: é lido na hora de postar.
                    val aviso = postar(nome) { manager.setInterruptionFilter(filtro); comSom.getValue(nome)() }
                    assertEquals("$nome no $sdk com filtro $filtro", Notification.CATEGORY_EVENT, aviso.category)
                }
            }
        }
    }

    @Test @Config(shadows = [NaoPerturbeQueNaoDeixaLer::class])
    fun `erro ao ler o nao perturbe nao derruba o aviso do pedido, que sai como evento`() {
        for (sdk in listOf(35, 36)) {
            noAndroid(sdk)
            for (nome in esperamACasa) assertEquals("$nome no $sdk", Notification.CATEGORY_EVENT, postar(nome, comSom.getValue(nome)).category)
        }
    }

    // ---------- calar ----------

    @Test fun `calar deixa o aviso na bandeja, no nosso grupo, calado e sem insistir`() {
        noAndroid(36)
        for (nome in esperamACasa) {
            val tocando = postar(nome, comSom.getValue(nome))
            assertTrue("$nome: tocava sem parar", tocando.flags and Notification.FLAG_INSISTENT != 0)

            OrderAlerts(context).calar()

            val calado = shadowOf(manager).allNotifications.single()
            assertEquals("$nome: grupo", GRUPO_DOS_AVISOS, calado.group)
            assertTrue("$nome: calado", caladoPeloGrupo(calado))
            assertEquals("$nome: a cópia não herda o toque do filho", Notification.GROUP_ALERT_SUMMARY, calado.groupAlertBehavior)
            assertNull("$nome: sem som", calado.sound)
            assertEquals("$nome: sem insistir", 0, calado.flags and Notification.FLAG_INSISTENT)
        }
    }

    /** O aviso que já estava na bandeja quando o app foi atualizado (sem grupo) entra no nosso ao ser calado. */
    @Test fun `calar um aviso postado sem grupo o traz para o nosso`() {
        noAndroid(35)
        assertNull(postar("pedido novo", comSom.getValue("pedido novo")).group)
        noAndroid(36)

        OrderAlerts(context).calar()

        val calado = shadowOf(manager).allNotifications.single()
        assertEquals(GRUPO_DOS_AVISOS, calado.group)
        assertTrue(caladoPeloGrupo(calado))
    }

    // ---------- pedido tocando: o Android tem um tocador só, e o aviso de um toque cortaria o pedido ----------

    private val tagDoQueToca = "novo:tocando"
    private fun tocarPedido() = assertTrue(OrderAlerts(context).raise(OrderNotice(OrderNoticeKind.CREATED, "tocando", 8, "Bia", 1_000L, "Centro")))
    private fun oQueToca() = requireNotNull(shadowOf(manager).getNotification(tagDoQueToca, OrderAlerts.NOTIFICATION_ID))
    private fun insiste(aviso: Notification) = aviso.flags and Notification.FLAG_INSISTENT != 0

    /** Posta [como] com um pedido já na bandeja, tocando; devolve o aviso novo. [antes] prepara o celular na hora do pedido. */
    private fun depoisDoPedido(nome: String, como: () -> Unit, antes: () -> Unit = {}): Notification {
        limpar()
        antes()
        tocarPedido()
        val tocando = oQueToca()
        como()
        val outros = shadowOf(manager).allNotifications.filter { it !== tocando }
        assertEquals("$nome: aparece na bandeja", 1, outros.size)
        assertSame("$nome: o pedido não é mexido", tocando, oQueToca())
        return outros.single()
    }

    private fun tocaUmaVez(nome: String, aviso: Notification) = assertTrue("$nome: tem de tocar", !caladoPeloGrupo(aviso))

    @Test fun `enquanto um pedido toca os outros avisos saem calados e visiveis, em todo Android`() {
        for (sdk in listOf(34, 35, 36)) {
            noAndroid(sdk)
            for ((nome, como) in comSom + calados) {
                val aviso = depoisDoPedido(nome, como)
                if (nome in esperamACasa) {
                    tocaUmaVez("$nome no $sdk", aviso)
                    assertTrue("$nome no $sdk: insiste", insiste(aviso))
                } else {
                    assertTrue("$nome no $sdk: calado", caladoPeloGrupo(aviso))
                    assertNull("$nome no $sdk: sem som", aviso.sound)
                    assertNull("$nome no $sdk: sem vibração", aviso.vibrate)
                    assertEquals("$nome no $sdk: grupo", if (sdk >= 36) GRUPO_DOS_AVISOS else "silent", aviso.group)
                }
            }
        }
    }

    @Test fun `o lembrete tocando tambem cala os outros`() {
        noAndroid(36)
        limpar()
        assertTrue(OrderAlerts(context).lembrar(1, 5))
        StoreRequestAlerts(context).raise("c1", "Ana")
        assertTrue(caladoPeloGrupo(requireNotNull(shadowOf(manager).getNotification("c1", StoreRequestAlerts.NOTIFICATION_ID))))
    }

    @Test fun `calar tira a insistencia e a marca, e o aviso seguinte toca`() {
        for (sdk in listOf(34, 36)) {
            noAndroid(sdk)
            for ((nome, como) in comSom) {
                limpar()
                tocarPedido()
                assertTrue(oQueToca().extras.getBoolean(MARCA_TOCANDO))
                OrderAlerts(context).calar()
                val calado = oQueToca()
                assertTrue("sem insistir", !insiste(calado))
                assertTrue("sem a marca", !calado.extras.getBoolean(MARCA_TOCANDO))
                como()
                tocaUmaVez("$nome no $sdk", shadowOf(manager).allNotifications.single { it !== calado })
            }
        }
    }

    @Test fun `pedido que chegou com o nao perturbe ligado ou desconhecido nao cala ninguem`() {
        noAndroid(36)
        for (filtro in listOf(
            NotificationManager.INTERRUPTION_FILTER_UNKNOWN,
            NotificationManager.INTERRUPTION_FILTER_PRIORITY,
            NotificationManager.INTERRUPTION_FILTER_NONE,
            NotificationManager.INTERRUPTION_FILTER_ALARMS,
        )) {
            val aviso = depoisDoPedido("filtro $filtro", {
                manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
                comSom.getValue("cliente quer falar")()
            }, antes = { manager.setInterruptionFilter(filtro) })
            assertTrue("insiste, mas sem a marca", insiste(oQueToca()) && !oQueToca().extras.getBoolean(MARCA_TOCANDO))
            tocaUmaVez("filtro $filtro", aviso)
        }
    }

    @Test @Config(shadows = [NaoPerturbeQueNaoDeixaLer::class])
    fun `erro ao ler o nao perturbe nao marca o pedido, e o aviso seguinte toca`() {
        noAndroid(36)
        limpar()
        tocarPedido()
        StoreRequestAlerts(context).raise("c1", "Ana")
        tocaUmaVez("erro no filtro", requireNotNull(shadowOf(manager).getNotification("c1", StoreRequestAlerts.NOTIFICATION_ID)))
    }

    @Test @Config(shadows = [CanalDosPedidosBaixo::class])
    fun `canal dos pedidos sem som nao cala os outros`() {
        noAndroid(36)
        val aviso = depoisDoPedido("canal baixo", comSom.getValue("cliente quer falar"))
        assertTrue(!oQueToca().extras.getBoolean(MARCA_TOCANDO))
        tocaUmaVez("canal baixo", aviso)
    }

    @Test @Config(shadows = [BandejaQueNaoDeixaLer::class])
    fun `falha ao ler a bandeja sai com som`() {
        noAndroid(36)
        manager.cancelAll()
        tocarPedido()
        assertTrue(StoreRequestAlerts(context).raise("c1", "Ana"))
        tocaUmaVez("bandeja", requireNotNull(shadowOf(manager).getNotification("c1", StoreRequestAlerts.NOTIFICATION_ID)))
    }

    @Test fun `o aviso calado pelo pedido guarda os botoes, o toque, a tela bloqueada e o prazo`() {
        for (sdk in listOf(34, 36)) {
            noAndroid(sdk)
            val quer = depoisDoPedido("cliente quer falar", comSom.getValue("cliente quer falar"))
            assertEquals(listOf(StoreRequestAlerts.ACTION_VIEW, StoreRequestAlerts.ACTION_GIVE_BACK), quer.actions.map { it.title.toString() })
            assertTrue("devolver pede desbloqueio", quer.actions.last().isAuthenticationRequired)
            assertNotNull(quer.contentIntent)
            assertEquals(StoreRequestAlerts.CHANNEL_ID, quer.channelId)
            assertEquals(Notification.VISIBILITY_PRIVATE, quer.visibility)
            assertEquals(StoreRequestAlerts.PUBLIC_TITLE, quer.publicVersion.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
            assertEquals("Ana quer falar com a casa", quer.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
            assertNotNull(quer.extras.getCharSequence(Notification.EXTRA_BIG_TEXT))
            assertTrue("o turno acaba e o aviso sai", depoisDoPedido("casa fechada", comSom.getValue("casa fechada")).timeoutAfter > 0L)
        }
    }

    /** O "avisa uma vez só" do Android não deixa o aviso tocar ao ser trocado no lugar: o que saiu calado pelo pedido sai antes. */
    @Test @Config(shadows = [AnotaOsCancelados::class])
    fun `o aviso que saiu calado pelo pedido sai da bandeja antes de tocar`() {
        noAndroid(36)
        limpar()
        tocarPedido()
        StoreRequestAlerts(context).raise("c1", "Ana")
        OrderAlerts(context).calar()
        AnotaOsCancelados.lista.clear()
        StoreRequestAlerts(context).raise("c1", "Ana")
        assertEquals(listOf("c1" to StoreRequestAlerts.NOTIFICATION_ID), AnotaOsCancelados.lista.toList())
        tocaUmaVez("depois", requireNotNull(shadowOf(manager).getNotification("c1", StoreRequestAlerts.NOTIFICATION_ID)))
        // O que já tinha tocado não é tirado à toa.
        AnotaOsCancelados.lista.clear()
        StoreRequestAlerts(context).raise("c1", "Ana")
        assertEquals(emptyList<Pair<String?, Int>>(), AnotaOsCancelados.lista.toList())
    }

    // ---------- o calado pelo pedido não gasta a vez de ninguém ----------

    @Test fun `os lembretes de uma vez so nao gastam a vez enquanto um pedido toca`() {
        val lembretes: List<Pair<String, () -> Boolean>> = listOf(
            Pair("fim do plano", { PaidReminder(context, zone = { saoPaulo }).notifyIfDue(visao(ActivationPlan.PAID, fimDoPlano), Instant.parse("2026-04-14T15:00:00Z")) }),
            Pair("fim do teste", { TrialReminder(context, zone = { saoPaulo }).notifyIfDue(visao(ActivationPlan.TRIAL, fimDoPlano), fimDoPlano.minus(Duration.ofHours(30))) }),
            Pair("versão nova", {
                UpdateNotification(context).notifyIfNew(
                    VerifiedUpdate(99, "9.9.9", "https://updates.example.test/v99.apk", "a".repeat(64), 1_900_000_000_000L),
                    installedVersionCode = 1,
                    manifestIssuedAt = 5L,
                )
            }),
        )
        for ((nome, postarUm) in lembretes) {
            limpar()
            tocarPedido()
            assertEquals("$nome calado não conta como entregue", false, postarUm())
            assertEquals("$nome aparece assim mesmo", 2, shadowOf(manager).allNotifications.size)
            OrderAlerts(context).calar()
            assertEquals("$nome: agora sim", true, postarUm())
            tocaUmaVez(nome, shadowOf(manager).allNotifications.single { it.extras.getBoolean(MARCA_TOCANDO).not() && it.channelId != OrderAlerts.CHANNEL_ID })
            assertEquals("$nome: uma vez só", false, postarUm())
        }
    }

    @Test fun `a casa fechada calada pelo pedido volta a avisar no mesmo dia`() {
        limpar()
        tocarPedido()
        val turnos = (1..7).map { Turno("t-$it", "p1", it, 18 * 60, 18 * 60, 23 * 60) }
        val casa = RestauranteEntity(
            cardapioJson = CardapioCodec.encode(CardapioDaCasa(cardapios = listOf(Cardapio("p1", "Pizzas"))), turnos),
            fechadaPelaCasa = RestauranteEntity.SEMPRE,
        )
        val lembrete = CasaFechadaReminder(context, zone = { saoPaulo })
        fun as_(hora: Int, minuto: Int) = ZonedDateTime.of(2026, 12, 25, hora, minuto, 0, 0, saoPaulo).toInstant()
        lembrete.notifyIfDue(casa, ZonedDateTime.of(2026, 12, 24, 15, 0, 0, 0, saoPaulo).toInstant())
        assertEquals(false, lembrete.notifyIfDue(casa, as_(18, 10)))
        OrderAlerts(context).calar()
        assertEquals(true, lembrete.notifyIfDue(casa, as_(18, 25)))
        assertEquals("uma vez por dia", false, lembrete.notifyIfDue(casa, as_(18, 40)))
    }

    private fun aviso7101() = shadowOf(manager).getNotification(null as String?, RobotAlerts.NOTIFICATION_ID)

    @Test fun `o robo parado calado pelo pedido toca na rodada seguinte ao pedido atendido, e uma vez so`() {
        limpar()
        tocarPedido()
        val robo = RobotAlerts(context)
        assertTrue("sai, calado", robo.raise(RobotAlertKind.FALHAS))
        assertTrue(caladoPeloGrupo(requireNotNull(aviso7101())))
        assertEquals("não gasta a guarda de 30 min", 0L, RobotWatchState(context).lastSoundAt)
        assertEquals("com o pedido ainda tocando, fica como está", false, robo.raise(RobotAlertKind.FALHAS))
        OrderAlerts(context).calar()
        assertTrue(robo.raise(RobotAlertKind.FALHAS))
        val tocou = requireNotNull(aviso7101())
        tocaUmaVez("robô", tocou)
        assertEquals(RobotAlerts.CHANNEL_PARADO, tocou.channelId)
        assertTrue(RobotWatchState(context).lastSoundAt > 0L)
        assertEquals(false, robo.raise(RobotAlertKind.FALHAS))
    }

    /** O que já ia sair quieto (guarda de 30 min) não foi calado pelo pedido: não volta depois. */
    @Test fun `o aviso do robo que ja ia sair quieto nao volta depois do pedido`() {
        limpar()
        val robo = RobotAlerts(context)
        assertTrue(robo.raise(RobotAlertKind.FALHAS))
        robo.clear()
        tocarPedido()
        assertTrue(robo.raise(RobotAlertKind.FALHAS))
        assertEquals(RobotAlerts.CHANNEL_PAUSA, requireNotNull(aviso7101()).channelId)
        OrderAlerts(context).calar()
        assertEquals(false, robo.raise(RobotAlertKind.FALHAS))
    }

    // ---------- ninguém cria aviso fora do lugar único ----------

    /**
     * Um aviso com som criado fora de [avisoDoRango] nasce solto e sai MUDO no Android 16 com outro nosso na bandeja. Só o arquivo do
     * lugar único monta aviso, escolhe grupo e categoria; a exceção é o aviso fixo do robô, mudo por construção.
     */
    /**
     * Fora do lugar único ninguém monta aviso, escolhe grupo ou categoria, nem posta: quem posta por fora sai solto no Android 16 e
     * toca por cima do pedido. Olha o arquivo inteiro (a chamada pode quebrar de linha), sem as linhas de comentário.
     */
    private val proibidos = listOf(
        // NotificationCompat.Builder, Notification.Builder, também quebrado em duas linhas
        """\bNotification(Compat)?\s*\.\s*Builder\b""",
        // apelido ou estrela no import, e typealias: depois o nome é outro
        """import\s+[\w.]*\bNotification(Compat)?(\.Builder)?(\s+as\b|\.\*)""",
        """typealias\s+\w+\s*=\s*[\w.]*\bNotification(Compat)?\b""",
        """\bNotification\s*\(""",
        // com ou sem ponto (dentro de apply não há ponto)
        """\bset(Group\w*|Category)\s*\(""",
        """\bnotify(AsUser|AsPackage)?\s*\(""",
    ).map(::Regex)

    private fun furaATrava(fonte: String): Boolean {
        val codigo = fonte.lines().filterNot { linha -> linha.trimStart().let { it.startsWith("*") || it.startsWith("//") || it.startsWith("/*") } }.joinToString("\n")
        return proibidos.any { it.containsMatchIn(codigo) }
    }

    @Test fun `a trava pega cada jeito de escapar do lugar unico`() {
        for (trecho in listOf(
            "val a = NotificationCompat.Builder(context, canal)",
            "val a = Notification.Builder(context, canal)",
            "import androidx.core.app.NotificationCompat.Builder as B",
            "import androidx.core.app.NotificationCompat as Nc\nval a = Nc.Builder(context, canal)",
            "import android.app.Notification as Aviso",
            "import androidx.core.app.NotificationCompat.*",
            "typealias Nc = androidx.core.app.NotificationCompat",
            "val a = Notification()",
            "builder.apply { setGroup(\"x\") }",
            "builder.setGroupSummary(true)",
            "builder.setGroupAlertBehavior(1)",
            "builder.apply { setCategory(\"alarm\") }",
            "val a = NotificationCompat\n    .Builder(context, canal)",
            "manager.notify(ID, aviso)",
            "NotificationManagerCompat.from(context).notify(tag, ID, aviso)",
        )) assertTrue("passou pela trava: $trecho", furaATrava(trecho))
        for (trecho in listOf(
            "val a = buildNotification()",
            "UpdateNotification(context).notifyIfNew(update, 1, 2L)",
            "PaidReminder(context).notifyIfDue(view, now)",
            "val atual: StatusBarNotification? = currentNotification()",
            " * consolidado num único `notify()`",
            "import android.app.Notification\nimport androidx.core.app.NotificationCompat",
        )) assertTrue("a trava reclamou de: $trecho", !furaATrava(trecho))
    }

    @Test fun `nenhum aviso e criado fora do lugar unico`() {
        val raiz = File("src/main/java")
        assertTrue("o teste roda na pasta do android-app", raiz.isDirectory)
        val fontes = raiz.walkTopDown().filter { it.extension == "kt" || it.extension == "java" }.toList()
        val achados = fontes.filter { furaATrava(it.readText()) }.map { it.name }.sorted()
        assertEquals(listOf("AvisoDoRango.kt", "RoboLigadoService.kt"), achados)

        val servico = fontes.single { it.name == "RoboLigadoService.kt" }.readText()
        assertEquals("o serviço monta um aviso só", 1, Regex("""Notification(Compat)?\s*\.\s*Builder\(""").findAll(servico).count())
        assertTrue("e ele é mudo", ".setSilent(true)" in servico)
        assertTrue("e não posta por fora", !Regex("""\bnotify\s*\(""").containsMatchIn(servico))
    }
}

/** O celular que recusa dizer como está o "não perturbe". */
@Implements(NotificationManager::class)
class NaoPerturbeQueNaoDeixaLer : ShadowNotificationManager() {
    @Implementation
    public override fun getCurrentInterruptionFilter(): Int = throw SecurityException("sem acesso")
}

/** O canal dos pedidos que a dona deixou sem som. */
@Implements(NotificationManager::class)
class CanalDosPedidosBaixo : ShadowNotificationManager() {
    @Implementation
    public override fun getNotificationChannel(channelId: String?): NotificationChannel? =
        if (channelId == OrderAlerts.CHANNEL_ID) NotificationChannel(channelId, "Pedidos da casa", NotificationManager.IMPORTANCE_LOW)
        else super.getNotificationChannel(channelId)
}

/** O celular que recusa mostrar o que está na bandeja. */
@Implements(NotificationManager::class)
class BandejaQueNaoDeixaLer : ShadowNotificationManager() {
    @Implementation
    public override fun getActiveNotifications(): Array<StatusBarNotification> = throw SecurityException("sem acesso")
}

/** Anota o que o app tirou da bandeja. */
@Implements(NotificationManager::class)
class AnotaOsCancelados : ShadowNotificationManager() {
    @Implementation
    public override fun cancel(tag: String?, id: Int) {
        lista.add(tag to id)
        super.cancel(tag, id)
    }

    companion object {
        val lista = mutableListOf<Pair<String?, Int>>()
    }
}
