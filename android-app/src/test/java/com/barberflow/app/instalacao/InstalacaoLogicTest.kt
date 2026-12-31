package com.barberflow.app.instalacao

import com.barberflow.app.data.ConversationSessionEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.diagnostics.DiagnosticOutboxCounts
import com.barberflow.app.messaging.RobotAlertsState
import com.barberflow.app.messaging.RobotStatus
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.InstallItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InstalacaoLogicTest {
    private val activeRobot = RobotStatus(
        licensed = true,
        notificationPermission = true,
        listenerConnected = true,
        operationalConsent = true,
        paused = false,
    )

    private val cleanOutbox = DiagnosticOutboxCounts(
        pending = 0L,
        sent = 0L,
        failed = 0L,
        uncertain = 0L,
        cancelled = 0L,
        unknown = 0L,
    )

    @Test
    fun `robot on in a house that cannot sell yet is not all right`() {
        val falta = com.barberflow.app.adega.ui.FaltaNaCasa("Escolha o que a casa vende", Destination.Tab(com.barberflow.app.ui.shell.MainTab.CARDAPIO))
        val summary = summarizeInstallation(activeRobot, cleanOutbox, false, faltaNaCasa = falta)
        assertEquals(InstallStatus.ATTENTION, summary.status)
        assertEquals("O robô está ligado, mas ainda não consegue vender. Escolha o que a casa vende.", summary.detail)
        assertEquals(falta.onde, summary.actionDestination)
        assertTrue(shouldShowSummaryCard(summary))
    }

    // ---------- avisos do celular ----------

    @Test
    fun `alerts off is attention and says that a new order does not ring`() {
        for (robot in listOf(activeRobot.copy(alertsEnabled = false), activeRobot.copy(alertsEnabled = false, alertsState = RobotAlertsState.StopAlertsOff))) {
            val summary = summarizeInstallation(robot, cleanOutbox, false)
            assertEquals(InstallStatus.ATTENTION, summary.status)
            assertEquals("Atenção", summary.title)
            assertEquals("Pedido novo não toca neste celular: os avisos estão desligados.", summary.detail)
            assertEquals(InstallItem.FUNCIONAMENTO, summary.actionItem)
            assertTrue(shouldShowSummaryCard(summary))
            assertEquals("Atenção", funcionamentoStatusLabel(summary))
        }
    }

    @Test
    fun `with specific channels off the summary only says the order does not ring when it is true`() {
        fun detalhe(vararg canais: String): String {
            val summary = summarizeInstallation(
                activeRobot.copy(alertsEnabled = false, alertsState = RobotAlertsState.ChannelsOff(canais.toList())), cleanOutbox, false,
            )
            assertEquals("${canais.toList()}: não pode dizer que os avisos estão ligados", InstallStatus.ATTENTION, summary.status)
            assertEquals(InstallItem.FUNCIONAMENTO, summary.actionItem)
            return summary.detail
        }
        assertEquals("Pedido novo não toca: o aviso \"Pedidos da casa\" está desligado ou sem som.", detalhe("Pedidos da casa"))
        assertTrue(detalhe("Robô parou", "Pedidos da casa").startsWith("Pedido novo não toca: "))
        assertEquals("Aviso desligado ou sem som no celular: Robô parou", detalhe("Robô parou"))
        assertEquals("Aviso desligado ou sem som no celular: Clientes sem resposta", detalhe("Clientes sem resposta"))
    }

    @Test
    fun `what the house still lacks comes before the alerts, and what stops the robot comes before both`() {
        val falta = com.barberflow.app.adega.ui.FaltaNaCasa("Escolha o que a casa vende", Destination.Tab(com.barberflow.app.ui.shell.MainTab.CARDAPIO))
        val semAvisos = activeRobot.copy(alertsEnabled = false)
        val summary = summarizeInstallation(semAvisos, cleanOutbox, false, faltaNaCasa = falta)
        assertEquals("O robô está ligado, mas ainda não consegue vender. Escolha o que a casa vende.", summary.detail)
        assertEquals(falta.onde, summary.actionDestination)

        val pausado = summarizeInstallation(semAvisos.copy(paused = true), cleanOutbox, false, faltaNaCasa = falta)
        assertEquals(summarizeInstallation(activeRobot.copy(paused = true), cleanOutbox, false), pausado)
    }

    @Test
    fun `null robot returns checking and never tudo certo`() {
        val summary = summarizeInstallation(
            robot = null,
            outbox = cleanOutbox,
            batteryRestricted = false,
        )
        assertEquals(InstallStatus.CHECKING, summary.status)
        assertEquals("Conferindo…", summary.title)
        assertNull(summary.actionItem)
    }

    @Test
    fun `all signals active clean outbox and unrestricted battery return tudo certo`() {
        val summary = summarizeInstallation(
            robot = activeRobot,
            outbox = cleanOutbox,
            batteryRestricted = false,
        )
        assertEquals(InstallStatus.OK, summary.status)
        assertEquals("Tudo certo", summary.title)
        assertEquals("Robô ativo no WhatsApp e avisos ligados.", summary.detail)
        assertEquals(InstallItem.FUNCIONAMENTO, summary.actionItem)
    }

    @Test
    fun `old simulator failures and normal outbox counts do not block tudo certo`() {
        val withSimulatorHistory = DiagnosticOutboxCounts(
            pending = 2L,
            sent = 140L,
            failed = 37L,
            uncertain = 0L,
            cancelled = 19L,
            unknown = 0L,
        )
        val summary = summarizeInstallation(
            robot = activeRobot,
            outbox = withSimulatorHistory,
            batteryRestricted = false,
        )
        assertEquals(InstallStatus.OK, summary.status)
        assertEquals("Tudo certo", summary.title)
    }

    @Test
    fun `missing license triggers attention pointing to ativacao`() {
        val summary = summarizeInstallation(
            robot = activeRobot.copy(licensed = false),
            outbox = cleanOutbox,
            batteryRestricted = false,
        )
        assertEquals(InstallStatus.ATTENTION, summary.status)
        assertEquals("Atenção", summary.title)
        assertEquals(InstallItem.ATIVACAO, summary.actionItem)
        assertTrue(summary.detail.contains("Ative"))
    }

    @Test
    fun `missing notification permission triggers attention pointing to robo guia`() {
        val summary = summarizeInstallation(
            robot = activeRobot.copy(notificationPermission = false),
            outbox = cleanOutbox,
            batteryRestricted = false,
        )
        assertEquals(InstallStatus.ATTENTION, summary.status)
        assertEquals("Atenção", summary.title)
        assertEquals(Destination.RoboGuia, summary.actionDestination)
        assertNull(summary.actionItem)
        assertTrue(summary.detail.contains("notificações"))
        assertTrue(summary.detail.contains("Toque para ver o passo a passo"))
        assertFalse(summary.detail.contains("Conversas", ignoreCase = true))
    }

    @Test
    fun `disconnected listener triggers attention pointing to robo guia`() {
        val summary = summarizeInstallation(
            robot = activeRobot.copy(listenerConnected = false),
            outbox = cleanOutbox,
            batteryRestricted = false,
        )
        assertEquals(InstallStatus.ATTENTION, summary.status)
        assertEquals("Atenção", summary.title)
        assertEquals(Destination.RoboGuia, summary.actionDestination)
        assertNull(summary.actionItem)
        assertEquals(
            "Serviço de notificações desconectado. Toque para ver o passo a passo.",
            summary.detail,
        )
        assertFalse(summary.detail.contains("feche e abra", ignoreCase = true))
        assertFalse(summary.detail.contains("Conversas", ignoreCase = true))
    }

    @Test
    fun `missing operational consent triggers attention pointing to robo guia`() {
        val summary = summarizeInstallation(
            robot = activeRobot.copy(operationalConsent = false),
            outbox = cleanOutbox,
            batteryRestricted = false,
        )
        assertEquals(InstallStatus.ATTENTION, summary.status)
        assertEquals("Atenção", summary.title)
        assertEquals(Destination.RoboGuia, summary.actionDestination)
        assertNull(summary.actionItem)
        assertTrue(summary.detail.contains("Toque para ver o passo a passo"))
        assertFalse(summary.detail.contains("Conversas", ignoreCase = true))
    }

    @Test
    fun `paused robot triggers attention without forcing navigation`() {
        val summary = summarizeInstallation(
            robot = activeRobot.copy(paused = true),
            outbox = cleanOutbox,
            batteryRestricted = false,
        )
        assertEquals(InstallStatus.ATTENTION, summary.status)
        assertEquals("Atenção", summary.title)
        assertNull(summary.actionItem)
        assertTrue(summary.detail.contains("desligado"))
    }

    @Test
    fun `outbox uncertain triggers attention with singular and plural copy`() {
        val one = summarizeInstallation(
            robot = activeRobot,
            outbox = cleanOutbox.copy(uncertain = 1L),
            batteryRestricted = false,
        )
        assertEquals(InstallStatus.ATTENTION, one.status)
        assertEquals(InstallItem.FUNCIONAMENTO, one.actionItem)
        assertTrue(one.detail.contains("1 resposta com resultado incerto"))

        val many = summarizeInstallation(
            robot = activeRobot,
            outbox = cleanOutbox.copy(uncertain = 3L),
            batteryRestricted = false,
        )
        assertEquals(InstallStatus.ATTENTION, many.status)
        assertEquals(InstallItem.FUNCIONAMENTO, many.actionItem)
        assertTrue(many.detail.contains("3 respostas com resultado incerto"))

        // Mesmo se o robô pausou após um envio incerto, o alerta de envio incerto aparece primeiro.
        val pausedWithUncertain = summarizeInstallation(
            robot = activeRobot.copy(paused = true),
            outbox = cleanOutbox.copy(uncertain = 1L),
            batteryRestricted = false,
        )
        assertEquals(InstallStatus.ATTENTION, pausedWithUncertain.status)
        assertEquals(InstallItem.FUNCIONAMENTO, pausedWithUncertain.actionItem)
        assertTrue(pausedWithUncertain.detail.contains("incerto"))
    }

    @Test
    fun `outbox unknown triggers attention with singular and plural copy`() {
        val one = summarizeInstallation(
            robot = activeRobot,
            outbox = cleanOutbox.copy(unknown = 1L),
            batteryRestricted = false,
        )
        assertEquals(InstallStatus.ATTENTION, one.status)
        assertEquals(InstallItem.FUNCIONAMENTO, one.actionItem)
        assertTrue(one.detail.contains("1 registro de resposta não reconhecido"))

        val many = summarizeInstallation(
            robot = activeRobot,
            outbox = cleanOutbox.copy(unknown = 4L),
            batteryRestricted = false,
        )
        assertEquals(InstallStatus.ATTENTION, many.status)
        assertEquals(InstallItem.FUNCIONAMENTO, many.actionItem)
        assertTrue(many.detail.contains("4 registros de resposta não reconhecidos"))
    }

    @Test
    fun `restricted or unknown battery prevents tudo certo and opens Bateria`() {
        val restricted = summarizeInstallation(
            robot = activeRobot,
            outbox = cleanOutbox,
            batteryRestricted = true,
        )
        assertEquals(InstallStatus.ATTENTION, restricted.status)
        assertEquals(Destination.Bateria, restricted.actionDestination)
        assertNull(restricted.actionItem)
        assertEquals(
            "A bateria está com restrição e pode parar o robô em segundo plano.",
            restricted.detail,
        )
        assertTrue(shouldShowSummaryCard(restricted))

        val unknownBattery = summarizeInstallation(
            robot = activeRobot,
            outbox = cleanOutbox,
            batteryRestricted = null,
        )
        assertEquals(InstallStatus.ATTENTION, unknownBattery.status)
        assertEquals(Destination.Bateria, unknownBattery.actionDestination)
        assertNull(unknownBattery.actionItem)
        assertEquals("Não foi possível conferir a bateria. Toque para ver.", unknownBattery.detail)
        assertTrue(shouldShowSummaryCard(unknownBattery))
    }

    @Test
    fun `unloaded or failed diagnostic never claims tudo certo`() {
        val loading = summarizeInstallation(
            robot = activeRobot,
            outbox = null,
            batteryRestricted = null,
            diagnosticFailed = false,
        )
        assertEquals(InstallStatus.CHECKING, loading.status)
        assertEquals("Conferindo…", loading.title)

        val failed = summarizeInstallation(
            robot = activeRobot,
            outbox = null,
            batteryRestricted = null,
            diagnosticFailed = true,
        )
        assertEquals(InstallStatus.ATTENTION, failed.status)
        assertEquals(InstallItem.FUNCIONAMENTO, failed.actionItem)

        val negativeDefensive = summarizeInstallation(
            robot = activeRobot,
            outbox = cleanOutbox.copy(uncertain = -1L),
            batteryRestricted = false,
        )
        assertEquals(InstallStatus.ATTENTION, negativeDefensive.status)
    }

    @Test
    fun `only the single fully active robot combination can produce tudo certo`() {
        var okCount = 0
        for (mask in 0 until 32) {
            val status = RobotStatus(
                licensed = mask and 1 != 0,
                notificationPermission = mask and 2 != 0,
                listenerConnected = mask and 4 != 0,
                operationalConsent = mask and 8 != 0,
                paused = mask and 16 != 0,
            )
            if (summarizeInstallation(status, cleanOutbox, batteryRestricted = false).status == InstallStatus.OK) {
                okCount++
            }
        }
        assertEquals(1, okCount)
    }

    @Test
    fun `checklist maps every requirement state title and destination item`() {
        val checking = buildChecklistItems(robot = null, batteryRestricted = null)
        assertEquals(3, checking.size)
        assertEquals(listOf("licensed", CHECKLIST_ROBOT_ID, CHECKLIST_BATTERY_ID), checking.map { it.id })
        assertTrue(checking.all { it.state == CheckState.CHECKING })
        assertEquals(
            listOf(
                "Ativação do aparelho",
                "Ligar o robô",
                "Bateria do aparelho",
            ),
            checking.map { it.title },
        )
        assertEquals("Conferindo…", checking[1].subtitle)

        val allOk = buildChecklistItems(robot = activeRobot, batteryRestricted = false)
        assertEquals(3, allOk.size)
        assertEquals(listOf("licensed", "robot", "battery"), allOk.map { it.id })
        assertTrue(allOk.all { it.state == CheckState.OK })
        assertEquals(
            listOf(
                "Aparelho ativado",
                "Robô ligado",
                "Bateria sem restrição",
            ),
            allOk.map { it.title },
        )
        assertEquals("Notificações liberadas, serviço conectado e termo aceito", allOk[1].subtitle)
        assertEquals(
            listOf(
                Destination.InstalacaoItem(InstallItem.ATIVACAO),
                Destination.RoboGuia,
                Destination.Bateria,
            ),
            allOk.map { it.target },
        )

        val allPending = buildChecklistItems(
            robot = RobotStatus(
                licensed = false,
                notificationPermission = false,
                listenerConnected = false,
                operationalConsent = false,
                paused = true,
            ),
            batteryRestricted = true,
        )
        assertEquals(3, allPending.size)
        assertTrue(allPending.all { it.state == CheckState.PENDING })
        assertEquals(
            listOf(
                "Ativar o aparelho",
                "Ligar o robô",
                "Liberar a bateria",
            ),
            allPending.map { it.title },
        )
        assertEquals(
            "Falta: aceitar o termo, liberar as notificações e conectar o serviço",
            allPending[1].subtitle,
        )

        val disconnectedWithPermission = buildChecklistItems(
            robot = activeRobot.copy(listenerConnected = false),
            batteryRestricted = null,
            diagnosticFailed = true,
        )
        assertEquals(CheckState.PENDING, disconnectedWithPermission[1].state)
        assertEquals("Ligar o robô", disconnectedWithPermission[1].title)
        assertEquals(
            "Serviço desconectado · toque para ver o passo a passo",
            disconnectedWithPermission[1].subtitle,
        )
        assertFalse(disconnectedWithPermission[1].subtitle.contains("feche e abra", ignoreCase = true))
        assertEquals(CheckState.PENDING, disconnectedWithPermission[2].state)
        assertEquals("Liberar a bateria", disconnectedWithPermission[2].title)
    }

    @Test
    fun `robot checklist row formats missing items for one two three pending requirements and disconnected listener`() {
        fun robotRow(
            consent: Boolean,
            permission: Boolean,
            listener: Boolean,
            paused: Boolean = false,
            licensed: Boolean = true,
        ): ChecklistItem = buildChecklistItems(
            robot = activeRobot.copy(
                operationalConsent = consent,
                notificationPermission = permission,
                listenerConnected = listener,
                paused = paused,
                licensed = licensed,
            ),
            batteryRestricted = false,
        )[1]

        // 3 itens faltando
        val missingThree = robotRow(consent = false, permission = false, listener = false)
        assertEquals(CHECKLIST_ROBOT_ID, missingThree.id)
        assertEquals(CheckState.PENDING, missingThree.state)
        assertEquals("Ligar o robô", missingThree.title)
        assertEquals(Destination.RoboGuia, missingThree.target)
        assertEquals(
            "Falta: aceitar o termo, liberar as notificações e conectar o serviço",
            missingThree.subtitle,
        )

        // 2 itens faltando (todas as 3 combinações)
        val missingPermAndListener = robotRow(consent = true, permission = false, listener = false)
        assertEquals(CheckState.PENDING, missingPermAndListener.state)
        assertEquals("Falta: liberar as notificações e conectar o serviço", missingPermAndListener.subtitle)

        val missingConsentAndListener = robotRow(consent = false, permission = true, listener = false)
        assertEquals(CheckState.PENDING, missingConsentAndListener.state)
        assertEquals("Falta: aceitar o termo e conectar o serviço", missingConsentAndListener.subtitle)

        val missingConsentAndPerm = robotRow(consent = false, permission = false, listener = true)
        assertEquals(CheckState.PENDING, missingConsentAndPerm.state)
        assertEquals("Falta: aceitar o termo e liberar as notificações", missingConsentAndPerm.subtitle)

        // 1 item faltando (termo ou notificações)
        val missingOnlyConsent = robotRow(consent = false, permission = true, listener = true)
        assertEquals(CheckState.PENDING, missingOnlyConsent.state)
        assertEquals("Falta: aceitar o termo", missingOnlyConsent.subtitle)

        val missingOnlyPerm = robotRow(consent = true, permission = false, listener = true)
        assertEquals(CheckState.PENDING, missingOnlyPerm.state)
        assertEquals("Falta: liberar as notificações", missingOnlyPerm.subtitle)

        // Só serviço desconectado com permissão existente e termo aceito
        val onlyDisconnected = robotRow(consent = true, permission = true, listener = false)
        assertEquals(CheckState.PENDING, onlyDisconnected.state)
        assertEquals("Ligar o robô", onlyDisconnected.title)
        assertEquals("Serviço desconectado · toque para ver o passo a passo", onlyDisconnected.subtitle)

        // Todos os 3 requisitos do guia prontos, mas robô pausado -> pronto para ligar (nunca "Robô ligado")
        val readyButPaused = robotRow(consent = true, permission = true, listener = true, paused = true, licensed = true)
        assertEquals(CheckState.OK, readyButPaused.state)
        assertEquals("Robô pronto para ligar", readyButPaused.title)
        assertEquals("Notificações liberadas, serviço conectado e termo aceito", readyButPaused.subtitle)

        // Todos os 3 requisitos prontos, mas sem ativação (mesmo com paused = false) -> pronto para ligar
        val readyButUnlicensed = robotRow(consent = true, permission = true, listener = true, paused = false, licensed = false)
        assertEquals(CheckState.OK, readyButUnlicensed.state)
        assertEquals("Robô pronto para ligar", readyButUnlicensed.title)

        val readyPausedAndUnlicensed = robotRow(consent = true, permission = true, listener = true, paused = true, licensed = false)
        assertEquals(CheckState.OK, readyPausedAndUnlicensed.state)
        assertEquals("Robô pronto para ligar", readyPausedAndUnlicensed.title)

        // Só quando ativo de fato (isActive == true) mostra "Robô ligado"
        val fullyActive = robotRow(consent = true, permission = true, listener = true, paused = false, licensed = true)
        assertEquals(CheckState.OK, fullyActive.state)
        assertEquals("Robô ligado", fullyActive.title)
    }

    @Test
    fun `robot switch enforces turn on prerequisites and always allows pausing`() {
        val checking = evaluateRobotSwitch(null)
        assertFalse(checking.checked)
        assertFalse(checking.switchEnabled)
        assertFalse(checking.canForcePause)
        assertNull(checking.fixDestination)

        val active = evaluateRobotSwitch(activeRobot)
        assertTrue(active.checked)
        assertTrue(active.switchEnabled)
        assertFalse(active.canForcePause)
        assertEquals("Responde quem escrever", active.subtitle)
        assertNull(active.fixDestination)

        val readyToTurnOn = evaluateRobotSwitch(activeRobot.copy(paused = true))
        assertFalse(readyToTurnOn.checked)
        assertTrue(readyToTurnOn.switchEnabled)
        assertFalse(readyToTurnOn.canForcePause)

        val readyToTurnOnDisconnected = evaluateRobotSwitch(activeRobot.copy(paused = true, listenerConnected = false))
        assertFalse(readyToTurnOnDisconnected.checked)
        assertTrue(readyToTurnOnDisconnected.switchEnabled)
        assertEquals(Destination.RoboGuia, readyToTurnOnDisconnected.fixDestination)
        assertTrue(readyToTurnOnDisconnected.subtitle.contains("passo a passo"))

        val noLicense = evaluateRobotSwitch(activeRobot.copy(paused = true, licensed = false))
        assertFalse(noLicense.checked)
        assertFalse(noLicense.switchEnabled)
        assertEquals(Destination.InstalacaoItem(InstallItem.ATIVACAO), noLicense.fixDestination)

        val noPermission = evaluateRobotSwitch(activeRobot.copy(paused = true, notificationPermission = false))
        assertFalse(noPermission.checked)
        assertFalse(noPermission.switchEnabled)
        assertEquals(Destination.RoboGuia, noPermission.fixDestination)
        assertTrue(noPermission.subtitle.contains("passo a passo"))
        assertFalse(noPermission.subtitle.contains("Conversas", ignoreCase = true))

        val noConsent = evaluateRobotSwitch(activeRobot.copy(paused = true, operationalConsent = false))
        assertFalse(noConsent.checked)
        assertFalse(noConsent.switchEnabled)
        assertEquals(Destination.RoboGuia, noConsent.fixDestination)
        assertTrue(noConsent.subtitle.contains("passo a passo"))
        assertFalse(noConsent.subtitle.contains("Conversas", ignoreCase = true))

        // Se paused == false mas algum sinal caiu, nunca aparece ligado e ainda permite pausar.
        val degradedListener = evaluateRobotSwitch(activeRobot.copy(paused = false, listenerConnected = false))
        assertFalse(degradedListener.checked)
        assertFalse(degradedListener.switchEnabled)
        assertTrue(degradedListener.canForcePause)
        assertEquals(Destination.RoboGuia, degradedListener.fixDestination)
        assertTrue(degradedListener.subtitle.contains("passo a passo"))
        assertFalse(degradedListener.subtitle.contains("Conversas", ignoreCase = true))

        val degradedConsent = evaluateRobotSwitch(activeRobot.copy(paused = false, operationalConsent = false))
        assertFalse(degradedConsent.checked)
        assertFalse(degradedConsent.switchEnabled)
        assertTrue(degradedConsent.canForcePause)
        assertEquals(Destination.RoboGuia, degradedConsent.fixDestination)
        assertTrue(degradedConsent.subtitle.contains("passo a passo"))
        assertFalse(degradedConsent.subtitle.contains("Conversas", ignoreCase = true))

        val degradedLicense = evaluateRobotSwitch(activeRobot.copy(paused = false, licensed = false))
        assertFalse(degradedLicense.checked)
        assertTrue(degradedLicense.canForcePause)
        assertEquals(Destination.InstalacaoItem(InstallItem.ATIVACAO), degradedLicense.fixDestination)
    }

    @Test
    fun `conversation counts distinguish active paused human and unlinked`() {
        fun binding(id: String, clientId: String?, paused: Boolean) =
            MessagingBindingEntity(id, "Contato $id", clientId, paused, 0L)

        fun session(id: String, step: String) =
            ConversationSessionEntity(id, "c", step, 0L, "k")

        assertEquals(ConversationCounts(0, 0, 0), summarizeConversations(emptyList(), emptyList()))
        assertEquals("Nenhuma conversa ainda", formatConversationCounts(ConversationCounts(0, 0, 0)))

        val bindings = listOf(
            binding("b1", "c1", paused = false), // ativa
            binding("b2", "c2", paused = false), // ativa (sessão MENU)
            binding("b3", "c3", paused = true),  // pausada
            binding("b4", null, paused = true),  // sem vínculo (pausa sem cliente não conta duplicada)
        )
        val sessions = listOf(session("b2", "MENU"))
        val counts = summarizeConversations(bindings, sessions)
        assertEquals(ConversationCounts(active = 2, paused = 1, unlinked = 1), counts)
        assertEquals("2 ativas · 1 pausada · 1 sem vínculo", formatConversationCounts(counts))

        // Conversa em atendimento humano (HUMAN ou HANDOFF) conta como pausada; REVIEW continua ativa.
        val withHuman = summarizeConversations(
            bindings = listOf(binding("h1", "c1", paused = false), binding("h2", "c2", paused = false)),
            sessions = listOf(session("h1", "HUMAN")),
        )
        assertEquals(ConversationCounts(active = 1, paused = 1, unlinked = 0), withHuman)
        assertEquals("1 ativa · 1 pausada", formatConversationCounts(withHuman))

        val withHandoff = summarizeConversations(
            bindings = listOf(binding("o1", "c1", paused = false), binding("o2", "c2", paused = false)),
            sessions = listOf(session("o1", "HANDOFF"), session("o2", "REVIEW")),
        )
        assertEquals(ConversationCounts(active = 1, paused = 1, unlinked = 0), withHandoff)
        assertEquals("1 ativa · 1 pausada", formatConversationCounts(withHandoff))

        assertEquals("3 ativas", formatConversationCounts(ConversationCounts(3, 0, 0)))
        assertEquals("2 pausadas · 2 sem vínculo", formatConversationCounts(ConversationCounts(0, 2, 2)))
    }

    @Test
    fun `summarizeConversations excludes blocked conversations from active count`() {
        fun binding(id: String, clientId: String?, paused: Boolean, blocked: Boolean = false) =
            MessagingBindingEntity(id, "Contato $id", clientId, paused, 0L, blocked = blocked)

        fun session(id: String, step: String) =
            ConversationSessionEntity(id, "c", step, 0L, "k")

        val onlyBlocked = summarizeConversations(
            bindings = listOf(
                binding("blk1", "c1", paused = true, blocked = true),
                binding("blk2", null, paused = true, blocked = true),
            ),
            sessions = emptyList(),
        )
        assertEquals(ConversationCounts(active = 0, paused = 0, unlinked = 0), onlyBlocked)
        assertEquals("Nenhuma conversa ainda", formatConversationCounts(onlyBlocked))

        val mixed = summarizeConversations(
            bindings = listOf(
                binding("act1", "c1", paused = false),
                binding("pau1", "c2", paused = true),
                binding("unl1", null, paused = false),
                binding("blk1", "c1", paused = true, blocked = true),
                binding("blk2", "c3", paused = false, blocked = true),
            ),
            sessions = listOf(session("blk2", "HUMAN")),
        )
        assertEquals(ConversationCounts(active = 1, paused = 1, unlinked = 1), mixed)
        assertEquals("1 ativa · 1 pausada · 1 sem vínculo", formatConversationCounts(mixed))
    }

    @Test
    fun `an ended plan says so on the checklist and on the switch`() {
        val off = activeRobot.copy(licensed = false)
        val fale = "Fale com a gente para continuar."
        val acerte = "Se a data estiver certa, fale com a gente para continuar."
        val casos = listOf(
            off.copy(trialExpired = true) to ("Teste grátis acabou" to fale),
            off.copy(paidExpired = true) to ("Plano pago acabou" to fale),
            off.copy(paidExpired = true, expiredByUnconfirmedClock = true) to ("Confira a data do celular" to acerte),
        )
        for ((robot, texto) in casos) {
            val item = buildChecklistItems(robot, batteryRestricted = false).first()
            assertEquals(texto.first, item.title)
            assertEquals(texto.second, item.subtitle)
            assertEquals(CheckState.PENDING, item.state)
            val frase = "${texto.first}. ${texto.second}"
            assertEquals(frase, evaluateRobotSwitch(robot.copy(paused = false)).subtitle)
            assertEquals(frase, evaluateRobotSwitch(robot.copy(paused = true)).subtitle)
        }
        val nunca = buildChecklistItems(off, batteryRestricted = false).first()
        assertEquals("Ativar o aparelho", nunca.title)
        assertEquals("Informe o código de ativação", nunca.subtitle)
        assertEquals("Ative o aparelho para o robô voltar a responder", evaluateRobotSwitch(off).subtitle)
        assertEquals("Ative o aparelho para poder ligar", evaluateRobotSwitch(off.copy(paused = true)).subtitle)
    }

    @Test
    fun `a running plan shows on the checklist the same end as the activation screen`() {
        val fim = java.time.Instant.parse("2026-12-27T02:59:59Z")
        val rioBranco = java.time.ZoneId.of("America/Rio_Branco")
        fun linha(robot: RobotStatus, zone: java.time.ZoneId = java.time.ZoneId.of("America/Sao_Paulo")) =
            buildChecklistItems(robot, batteryRestricted = false, zone = zone).first()
        assertEquals("Aparelho ativado", linha(activeRobot.copy(trialEndsAt = fim)).title)
        assertEquals("Teste grátis até sábado, 26/12", linha(activeRobot.copy(trialEndsAt = fim)).subtitle)
        assertEquals("Teste grátis até sábado, 26/12 às 21h59", linha(activeRobot.copy(trialEndsAt = fim), rioBranco).subtitle)
        assertEquals("Plano pago até sábado, 26/12", linha(activeRobot.copy(paidEndsAt = fim)).subtitle)
        assertEquals("Código de ativação aceito", linha(activeRobot).subtitle)
    }

    @Test
    fun `status labels match summary and robot activation state`() {
        assertEquals("Tudo certo", funcionamentoStatusLabel(summarizeInstallation(activeRobot, cleanOutbox, false)))
        assertEquals("Conferindo…", funcionamentoStatusLabel(summarizeInstallation(null, cleanOutbox, false)))
        assertEquals("Atenção", funcionamentoStatusLabel(summarizeInstallation(activeRobot.copy(paused = true), cleanOutbox, false)))

        assertEquals("Conferindo ativação…", activationStatusSubtitle(null))
        assertEquals("Código de ativação aceito", activationStatusSubtitle(activeRobot))
        assertEquals("Ativação pendente neste aparelho", activationStatusSubtitle(activeRobot.copy(licensed = false)))
    }

    @Test
    fun `summary card shows only for non activation attention reasons`() {
        val pendingActivation = summarizeInstallation(
            robot = activeRobot.copy(licensed = false),
            outbox = cleanOutbox,
            batteryRestricted = false,
        )
        assertFalse(shouldShowSummaryCard(pendingActivation))

        val allGood = summarizeInstallation(
            robot = activeRobot,
            outbox = cleanOutbox,
            batteryRestricted = false,
        )
        assertFalse(shouldShowSummaryCard(allGood))

        val checking = summarizeInstallation(
            robot = null,
            outbox = cleanOutbox,
            batteryRestricted = false,
        )
        assertFalse(shouldShowSummaryCard(checking))

        val uncertainReplies = summarizeInstallation(
            robot = activeRobot,
            outbox = cleanOutbox.copy(uncertain = 2L),
            batteryRestricted = false,
        )
        assertTrue(shouldShowSummaryCard(uncertainReplies))

        val unknownBattery = summarizeInstallation(
            robot = activeRobot,
            outbox = cleanOutbox,
            batteryRestricted = null,
        )
        assertTrue(shouldShowSummaryCard(unknownBattery))

        val restrictedBattery = summarizeInstallation(
            robot = activeRobot,
            outbox = cleanOutbox,
            batteryRestricted = true,
        )
        assertTrue(shouldShowSummaryCard(restrictedBattery))

        val pausedRobot = summarizeInstallation(
            robot = activeRobot.copy(paused = true),
            outbox = cleanOutbox,
            batteryRestricted = false,
        )
        assertTrue(shouldShowSummaryCard(pausedRobot))

        val failedDiagnostic = summarizeInstallation(
            robot = activeRobot,
            outbox = null,
            batteryRestricted = null,
            diagnosticFailed = true,
        )
        assertTrue(shouldShowSummaryCard(failedDiagnostic))
    }

    @Test
    fun `missing WhatsApp Business prevents tudo certo marks robot checklist pending and disables switch`() {
        val withoutBusiness = activeRobot.copy(whatsappBusinessInstalled = false)
        val summary = summarizeInstallation(
            robot = withoutBusiness,
            outbox = cleanOutbox,
            batteryRestricted = false,
        )
        assertEquals(InstallStatus.ATTENTION, summary.status)
        assertEquals("Atenção", summary.title)
        assertTrue(summary.detail.contains("Instale o WhatsApp Business para o robô responder"))
        assertEquals(Destination.RoboGuia, summary.actionDestination)
        assertTrue(shouldShowSummaryCard(summary))

        val checklist = buildChecklistItems(robot = withoutBusiness, batteryRestricted = false)
        val robotRow = checklist[1]
        assertEquals(CHECKLIST_ROBOT_ID, robotRow.id)
        assertEquals(CheckState.PENDING, robotRow.state)
        assertEquals("Ligar o robô", robotRow.title)
        assertEquals("Instale o WhatsApp Business para o robô responder", robotRow.subtitle)
        assertEquals(Destination.RoboGuia, robotRow.target)

        val switchUnpaused = evaluateRobotSwitch(withoutBusiness)
        assertFalse(switchUnpaused.checked)
        assertFalse(switchUnpaused.switchEnabled)
        assertTrue(switchUnpaused.canForcePause)
        assertEquals("Instale o WhatsApp Business para o robô responder", switchUnpaused.subtitle)
        assertEquals(Destination.RoboGuia, switchUnpaused.fixDestination)

        val switchPaused = evaluateRobotSwitch(withoutBusiness.copy(paused = true))
        assertFalse(switchPaused.checked)
        assertFalse(switchPaused.switchEnabled)
        assertFalse(switchPaused.canForcePause)
        assertEquals("Instale o WhatsApp Business para o robô responder", switchPaused.subtitle)
        assertEquals(Destination.RoboGuia, switchPaused.fixDestination)
    }

    @Test
    fun `unsupported android triggers attention disables switch and marks robot checklist pending`() {
        val expected = "O robô precisa do Android 9 ou mais novo para responder. O resto do app funciona normalmente."
        val unsupported = activeRobot.copy(androidSupported = false)

        val summary = summarizeInstallation(
            robot = unsupported,
            outbox = cleanOutbox,
            batteryRestricted = false,
        )
        assertEquals(InstallStatus.ATTENTION, summary.status)
        assertEquals("Atenção", summary.title)
        assertEquals(expected, summary.detail)
        assertNull(summary.actionDestination)
        assertTrue(shouldShowSummaryCard(summary))

        val checklist = buildChecklistItems(robot = unsupported, batteryRestricted = false)
        val robotRow = checklist[1]
        assertEquals(CHECKLIST_ROBOT_ID, robotRow.id)
        assertEquals(CheckState.PENDING, robotRow.state)
        assertEquals(expected, robotRow.subtitle)

        val switchUnpaused = evaluateRobotSwitch(unsupported)
        assertFalse(switchUnpaused.checked)
        assertFalse(switchUnpaused.switchEnabled)
        assertTrue(switchUnpaused.canForcePause)
        assertEquals(expected, switchUnpaused.subtitle)
        assertNull(switchUnpaused.fixDestination)

        val switchPaused = evaluateRobotSwitch(unsupported.copy(paused = true))
        assertFalse(switchPaused.checked)
        assertFalse(switchPaused.switchEnabled)
        assertFalse(switchPaused.canForcePause)
        assertEquals(expected, switchPaused.subtitle)
        assertNull(switchPaused.fixDestination)
    }

    @Test
    fun `dismissed confirmation warnings trigger attention pointing to Funcionamento with singular and plural copy`() {
        val one = summarizeInstallation(
            robot = activeRobot,
            outbox = cleanOutbox,
            batteryRestricted = false,
            dismissedConfirmations = 1,
        )
        assertEquals(InstallStatus.ATTENTION, one.status)
        assertEquals("Atenção", one.title)
        assertEquals(InstallItem.FUNCIONAMENTO, one.actionItem)
        assertEquals(
            "Há 1 confirmação de pedido que não foi enviada. Confira a conversa e marque Já conferi em Funcionamento.",
            one.detail,
        )
        assertTrue(shouldShowSummaryCard(one))

        val many = summarizeInstallation(
            robot = activeRobot,
            outbox = cleanOutbox,
            batteryRestricted = false,
            dismissedConfirmations = 3,
        )
        assertEquals(InstallStatus.ATTENTION, many.status)
        assertEquals(InstallItem.FUNCIONAMENTO, many.actionItem)
        assertEquals(
            "Há 3 confirmações de pedido que não foram enviadas. Confira as conversas e marque Já conferi em Funcionamento.",
            many.detail,
        )
    }

    @Test
    fun `store without a name is never active and always allows pausing`() {
        val semLoja = activeRobot.copy(storeRegistered = false)
        val adega = Destination.Ajuste(com.barberflow.app.ui.shell.AjusteItem.NOME)
        assertFalse(semLoja.isActive)

        val resumo = summarizeInstallation(semLoja, cleanOutbox, batteryRestricted = false)
        assertEquals(InstallStatus.ATTENTION, resumo.status)
        assertEquals(adega, resumo.actionDestination)
        assertTrue(shouldShowSummaryCard(resumo))

        val ligado = evaluateRobotSwitch(semLoja)
        assertFalse(ligado.checked)
        assertFalse(ligado.switchEnabled)
        assertTrue("a dona consegue pausar", ligado.canForcePause)
        assertEquals(adega, ligado.fixDestination)
        for (servico in listOf(true, false)) {
            val pausado = evaluateRobotSwitch(semLoja.copy(paused = true, listenerConnected = servico))
            assertFalse(pausado.switchEnabled)
            assertFalse(pausado.canForcePause)
            assertEquals(adega, pausado.fixDestination)
        }

        // Faltando também outro passo, ele vem primeiro, como antes.
        val semAtivacao = semLoja.copy(licensed = false)
        assertEquals(InstallItem.ATIVACAO, summarizeInstallation(semAtivacao, cleanOutbox, false).actionItem)
        assertEquals(Destination.InstalacaoItem(InstallItem.ATIVACAO), evaluateRobotSwitch(semAtivacao).fixDestination)
    }

    @Test
    fun `battery checklist stays pending with remaining count when step 1 is done and steps 2 or 3 remain`() {
        val missingTwo = buildChecklistItems(
            robot = activeRobot,
            batteryRestricted = false,
            batteryExtraStepsPending = 2,
        )[2]
        assertEquals(CHECKLIST_BATTERY_ID, missingTwo.id)
        assertEquals("Liberar a bateria", missingTwo.title)
        assertEquals("Faltam 2 passos", missingTwo.subtitle)
        assertEquals(CheckState.PENDING, missingTwo.state)
        assertEquals(Destination.Bateria, missingTwo.target)

        val missingOne = buildChecklistItems(
            robot = activeRobot,
            batteryRestricted = false,
            batteryExtraStepsPending = 1,
        )[2]
        assertEquals("Liberar a bateria", missingOne.title)
        assertEquals("Falta 1 passo", missingOne.subtitle)
        assertEquals(CheckState.PENDING, missingOne.state)

        val allDone = buildChecklistItems(
            robot = activeRobot,
            batteryRestricted = false,
            batteryExtraStepsPending = 0,
        )[2]
        assertEquals("Bateria sem restrição", allDone.title)
        assertEquals("Livre em segundo plano", allDone.subtitle)
        assertEquals(CheckState.OK, allDone.state)
    }

    @Test
    fun `battery checklist keeps restriction copy when step 1 is not done and summary ignores extra battery steps`() {
        val restricted = buildChecklistItems(
            robot = activeRobot,
            batteryRestricted = true,
            batteryExtraStepsPending = 2,
        )[2]
        assertEquals("Liberar a bateria", restricted.title)
        assertEquals("Otimização ativa · pode pausar", restricted.subtitle)
        assertEquals(CheckState.PENDING, restricted.state)

        // O alerta do topo (summary) continua olhando só a restrição do passo 1.
        val summary = summarizeInstallation(
            robot = activeRobot,
            outbox = cleanOutbox,
            batteryRestricted = false,
        )
        assertEquals(InstallStatus.OK, summary.status)
        assertEquals("Tudo certo", summary.title)
    }

    @Test
    fun `non battery summary alerts still point to Funcionamento`() {
        val cases = listOf(
            summarizeInstallation(activeRobot, cleanOutbox.copy(uncertain = 1L), batteryRestricted = false),
            summarizeInstallation(activeRobot, cleanOutbox.copy(unknown = 1L), batteryRestricted = false),
            summarizeInstallation(activeRobot, cleanOutbox, batteryRestricted = false, dismissedConfirmations = 1),
            summarizeInstallation(activeRobot, null, batteryRestricted = null, diagnosticFailed = true),
            summarizeInstallation(activeRobot.copy(alertsEnabled = false), cleanOutbox, batteryRestricted = false),
            summarizeInstallation(activeRobot, cleanOutbox, batteryRestricted = false),
        )
        cases.forEach { summary ->
            assertEquals(Destination.InstalacaoItem(InstallItem.FUNCIONAMENTO), summary.actionDestination)
        }
    }
}
