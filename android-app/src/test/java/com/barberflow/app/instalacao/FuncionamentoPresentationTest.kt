package com.barberflow.app.instalacao

import com.barberflow.app.diagnostics.DiagnosticOutboxCounts
import com.barberflow.app.messaging.RobotStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class FuncionamentoPresentationTest {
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
    fun `timezoneLabel maps all five Brazilian timezones and falls back to Outro`() {
        assertEquals("Horário de Brasília", timezoneLabel("America/Sao_Paulo"))
        assertEquals("Mato Grosso e Mato Grosso do Sul", timezoneLabel("America/Cuiaba"))
        assertEquals("Amazonas, Rondônia e Roraima", timezoneLabel("America/Manaus"))
        assertEquals("Acre", timezoneLabel("America/Rio_Branco"))
        assertEquals("Fernando de Noronha", timezoneLabel("America/Noronha"))
        assertEquals("Horário de Brasília", timezoneLabel("  America/Sao_Paulo  "))
        assertEquals("Outro: America/Fortaleza", timezoneLabel("America/Fortaleza"))
        assertEquals("Outro: UTC", timezoneLabel("UTC"))
    }

    @Test
    fun `timezoneOptionsFor returns five options for known zones and appends Outro for custom zone`() {
        val known = timezoneOptionsFor("America/Manaus")
        assertEquals(5, known.size)
        assertEquals(BRAZIL_TIMEZONE_OPTIONS, known)

        val custom = timezoneOptionsFor("America/Fortaleza")
        assertEquals(6, custom.size)
        assertEquals(TimezoneOption("America/Fortaleza", "Outro: America/Fortaleza"), custom.last())
    }

    @Test
    fun `all active signals produce four green simple status lines`() {
        val lines = buildFuncionamentoStatusLines(
            robot = activeRobot,
            outbox = cleanOutbox,
            batteryRestricted = false,
        )
        assertEquals(
            listOf(
                FuncionamentoStatusLine("robot", "Robô ligado", FuncionamentoStatusTone.OK),
                FuncionamentoStatusLine("whatsapp", "Recebendo mensagens do WhatsApp", FuncionamentoStatusTone.OK),
                FuncionamentoStatusLine("battery", "Bateria liberada", FuncionamentoStatusTone.OK),
                FuncionamentoStatusLine("pending_replies", "Nenhuma resposta esperando para sair", FuncionamentoStatusTone.OK),
            ),
            lines,
        )
    }

    @Test
    fun `paused robot and restricted battery show attention messages`() {
        val lines = buildFuncionamentoStatusLines(
            robot = activeRobot.copy(paused = true),
            outbox = cleanOutbox.copy(pending = 1L),
            batteryRestricted = true,
        )
        assertEquals(
            listOf(
                FuncionamentoStatusLine("robot", "Robô pausado", FuncionamentoStatusTone.ATTENTION),
                FuncionamentoStatusLine("whatsapp", "Recebendo mensagens do WhatsApp", FuncionamentoStatusTone.OK),
                FuncionamentoStatusLine("battery", "Bateria pode pausar o robô", FuncionamentoStatusTone.ATTENTION),
                FuncionamentoStatusLine("pending_replies", "1 resposta esperando para sair", FuncionamentoStatusTone.ATTENTION),
            ),
            lines,
        )
    }

    @Test
    fun `missing whatsapp prerequisites never claim robot is on or paused and point to Ligar o robo`() {
        val lines = buildFuncionamentoStatusLines(
            robot = activeRobot.copy(listenerConnected = false),
            outbox = cleanOutbox.copy(pending = 4L),
            batteryRestricted = false,
        )
        assertEquals(
            FuncionamentoStatusLine("robot", "Robô desligado — falta configurar o WhatsApp", FuncionamentoStatusTone.ERROR),
            lines[0],
        )
        assertEquals(
            FuncionamentoStatusLine("whatsapp", "Não está recebendo — abra Ligar o robô", FuncionamentoStatusTone.ERROR),
            lines[1],
        )
        assertEquals(
            FuncionamentoStatusLine("pending_replies", "4 respostas esperando para sair", FuncionamentoStatusTone.ATTENTION),
            lines[3],
        )

        val pausedWithoutPrereqs = buildFuncionamentoStatusLines(
            robot = activeRobot.copy(paused = true, notificationPermission = false),
            outbox = cleanOutbox,
            batteryRestricted = false,
        )
        assertEquals(
            FuncionamentoStatusLine("robot", "Robô desligado — falta configurar o WhatsApp", FuncionamentoStatusTone.ERROR),
            pausedWithoutPrereqs[0],
        )
        assertEquals(
            FuncionamentoStatusLine("whatsapp", "Não está recebendo — abra Ligar o robô", FuncionamentoStatusTone.ERROR),
            pausedWithoutPrereqs[1],
        )
    }

    @Test
    fun `unlicensed device shows Aparelho nao ativado and never shows green Recebendo mensagens`() {
        val unlicensedWithPermissions = buildFuncionamentoStatusLines(
            robot = activeRobot.copy(licensed = false, paused = false),
            outbox = cleanOutbox,
            batteryRestricted = false,
        )
        assertEquals(
            FuncionamentoStatusLine("robot", "Aparelho não ativado", FuncionamentoStatusTone.ERROR),
            unlicensedWithPermissions[0],
        )
        assertEquals(
            FuncionamentoStatusLine("whatsapp", "Não está respondendo — ative o aparelho", FuncionamentoStatusTone.ERROR),
            unlicensedWithPermissions[1],
        )

        val unlicensedAndPaused = buildFuncionamentoStatusLines(
            robot = activeRobot.copy(licensed = false, paused = true),
            outbox = cleanOutbox,
            batteryRestricted = false,
        )
        assertEquals(
            FuncionamentoStatusLine("robot", "Aparelho não ativado", FuncionamentoStatusTone.ERROR),
            unlicensedAndPaused[0],
        )
        assertEquals(
            FuncionamentoStatusLine("whatsapp", "Não está respondendo — ative o aparelho", FuncionamentoStatusTone.ERROR),
            unlicensedAndPaused[1],
        )

        val unlicensedWithoutPermissions = buildFuncionamentoStatusLines(
            robot = activeRobot.copy(licensed = false, paused = true, operationalConsent = false),
            outbox = cleanOutbox,
            batteryRestricted = false,
        )
        assertEquals(
            FuncionamentoStatusLine("robot", "Aparelho não ativado", FuncionamentoStatusTone.ERROR),
            unlicensedWithoutPermissions[0],
        )
        assertEquals(
            FuncionamentoStatusLine("whatsapp", "Não está recebendo — abra Ligar o robô", FuncionamentoStatusTone.ERROR),
            unlicensedWithoutPermissions[1],
        )
    }

    @Test
    fun `an ended plan is never shown as a device that was not activated`() {
        fun linhas(robot: RobotStatus) = buildFuncionamentoStatusLines(robot, cleanOutbox, false).take(2).map { it.text }
        val off = activeRobot.copy(licensed = false)
        val apoio = "Não está respondendo. Fale com a gente para continuar."
        assertEquals(listOf("Teste grátis acabou", apoio), linhas(off.copy(trialExpired = true)))
        assertEquals(listOf("Plano pago acabou", apoio), linhas(off.copy(paidExpired = true)))
        assertEquals(
            listOf("Confira a data do celular", "Não está respondendo. Se a data estiver certa, fale com a gente para continuar."),
            linhas(off.copy(trialExpired = true, expiredByUnconfirmedClock = true)),
        )
        assertEquals(listOf("Aparelho não ativado", "Não está respondendo — ative o aparelho"), linhas(off))
    }

    @Test
    fun `loading and failed diagnostic states never claim everything is ok`() {
        val checking = buildFuncionamentoStatusLines(
            robot = null,
            outbox = null,
            batteryRestricted = null,
        )
        assertEquals(4, checking.size)
        assertTrue(checking.all { it.tone == FuncionamentoStatusTone.CHECKING })

        val failed = buildFuncionamentoStatusLines(
            robot = activeRobot,
            outbox = null,
            batteryRestricted = null,
            diagnosticFailed = true,
        )
        assertEquals(FuncionamentoStatusTone.ATTENTION, failed.first { it.id == "battery" }.tone)
        assertEquals(FuncionamentoStatusTone.ERROR, failed.first { it.id == "pending_replies" }.tone)
    }

    @Test
    fun `uncertain replies append an error line with singular and plural text`() {
        val one = buildFuncionamentoStatusLines(
            robot = activeRobot,
            outbox = cleanOutbox.copy(uncertain = 1L),
            batteryRestricted = false,
        )
        assertEquals(
            FuncionamentoStatusLine("uncertain_replies", "1 resposta precisa de conferência em Clientes", FuncionamentoStatusTone.ERROR),
            one.last(),
        )

        val many = buildFuncionamentoStatusLines(
            robot = activeRobot,
            outbox = cleanOutbox.copy(uncertain = 3L),
            batteryRestricted = false,
        )
        assertEquals(
            FuncionamentoStatusLine("uncertain_replies", "3 respostas precisam de conferência em Clientes", FuncionamentoStatusTone.ERROR),
            many.last(),
        )
    }

    @Test
    fun `last reply timestamp is appended only when positive and formatted in the agenda timezone`() {
        val saoPaulo = ZoneId.of("America/Sao_Paulo")
        val epochMs = LocalDateTime.of(2026, 12, 16, 14, 32)
            .atZone(saoPaulo)
            .toInstant()
            .toEpochMilli()

        val withReply = buildFuncionamentoStatusLines(
            robot = activeRobot,
            outbox = cleanOutbox,
            batteryRestricted = false,
            lastReplySentAtEpochMs = epochMs,
            zone = saoPaulo,
        )
        assertEquals(
            FuncionamentoStatusLine("last_reply", "Última resposta enviada às 14:32", FuncionamentoStatusTone.OK),
            withReply.last(),
        )

        val withoutReply = buildFuncionamentoStatusLines(
            robot = activeRobot,
            outbox = cleanOutbox,
            batteryRestricted = false,
            lastReplySentAtEpochMs = 0L,
            zone = saoPaulo,
        )
        assertTrue(withoutReply.none { it.id == "last_reply" })
    }

    @Test
    fun `formatLastBackupLabel formats day month and time or returns null when absent`() {
        val saoPaulo = ZoneId.of("America/Sao_Paulo")
        val epochMs = LocalDateTime.of(2026, 12, 16, 14, 32)
            .atZone(saoPaulo)
            .toInstant()
            .toEpochMilli()

        assertEquals("Última cópia: 16/12 às 14:32", formatLastBackupLabel(epochMs, saoPaulo))
        assertNull(formatLastBackupLabel(null, saoPaulo))
        assertNull(formatLastBackupLabel(0L, saoPaulo))
    }

    @Test
    fun `missing WhatsApp Business shows install error instead of green Recebendo mensagens`() {
        for (paused in listOf(false, true)) {
            val lines = buildFuncionamentoStatusLines(
                robot = activeRobot.copy(paused = paused, whatsappBusinessInstalled = false),
                outbox = cleanOutbox,
                batteryRestricted = false,
            )
            assertEquals(
                FuncionamentoStatusLine("robot", "Robô desligado — falta o WhatsApp Business", FuncionamentoStatusTone.ERROR),
                lines[0],
            )
            assertEquals(
                FuncionamentoStatusLine("whatsapp", "Instale o WhatsApp Business para o robô responder", FuncionamentoStatusTone.ERROR),
                lines[1],
            )
        }
    }

    @Test
    fun `formatTimezoneSaveMessage preserves existing orders timestamp copy without agenda branches`() {
        assertEquals(
            "Fuso horário salvo. O horário dos pedidos já registrados foi preservado.",
            formatTimezoneSaveMessage(),
        )
    }

    @Test
    fun `unsupported android shows android 9 requirement error instead of active or receiving`() {
        for (paused in listOf(false, true)) {
            val lines = buildFuncionamentoStatusLines(
                robot = activeRobot.copy(paused = paused, androidSupported = false),
                outbox = cleanOutbox,
                batteryRestricted = false,
            )
            assertEquals(
                FuncionamentoStatusLine(
                    "robot",
                    "O robô precisa do Android 9 ou mais novo para responder. O resto do app funciona normalmente.",
                    FuncionamentoStatusTone.ERROR,
                ),
                lines[0],
            )
            assertEquals(
                FuncionamentoStatusLine(
                    "whatsapp",
                    "Android 8 não permite resposta automática do robô",
                    FuncionamentoStatusTone.ERROR,
                ),
                lines[1],
            )
        }
    }

    @Test
    fun `dismissed confirmation warnings append an error line with singular and plural text`() {
        val one = buildFuncionamentoStatusLines(
            robot = activeRobot,
            outbox = cleanOutbox,
            batteryRestricted = false,
            dismissedConfirmations = 1,
        )
        assertEquals(
            FuncionamentoStatusLine(
                "dismissed_confirmations",
                "1 confirmação de pedido não foi enviada — confira no WhatsApp",
                FuncionamentoStatusTone.ERROR,
            ),
            one.last(),
        )

        val many = buildFuncionamentoStatusLines(
            robot = activeRobot,
            outbox = cleanOutbox,
            batteryRestricted = false,
            dismissedConfirmations = 2,
        )
        assertEquals(
            FuncionamentoStatusLine(
                "dismissed_confirmations",
                "2 confirmações de pedido não foram enviadas — confira no WhatsApp",
                FuncionamentoStatusTone.ERROR,
            ),
            many.last(),
        )
    }

    @Test
    fun `resolveBrazilTimezoneOptionId maps Brazilian zones keeping Manaus distinct from Cuiaba and rejects foreign zones`() {
        val fixedNow = Instant.parse("2026-12-17T20:00:00Z")

        // As 5 opções da tela preservam seu identificador exato (Manaus não vira Cuiabá).
        assertEquals("America/Sao_Paulo", resolveBrazilTimezoneOptionId(ZoneId.of("America/Sao_Paulo"), fixedNow))
        assertEquals("America/Cuiaba", resolveBrazilTimezoneOptionId(ZoneId.of("America/Cuiaba"), fixedNow))
        assertEquals("America/Manaus", resolveBrazilTimezoneOptionId(ZoneId.of("America/Manaus"), fixedNow))
        assertEquals("America/Rio_Branco", resolveBrazilTimezoneOptionId(ZoneId.of("America/Rio_Branco"), fixedNow))
        assertEquals("America/Noronha", resolveBrazilTimezoneOptionId(ZoneId.of("America/Noronha"), fixedNow))

        // Outros identificadores do Brasil caem na opção correspondente da tela.
        assertEquals("America/Manaus", resolveBrazilTimezoneOptionId(ZoneId.of("America/Porto_Velho"), fixedNow))
        assertEquals("America/Manaus", resolveBrazilTimezoneOptionId(ZoneId.of("America/Boa_Vista"), fixedNow))
        assertEquals("America/Manaus", resolveBrazilTimezoneOptionId(ZoneId.of("Brazil/West"), fixedNow))
        assertEquals("America/Cuiaba", resolveBrazilTimezoneOptionId(ZoneId.of("America/Campo_Grande"), fixedNow))
        assertEquals("America/Sao_Paulo", resolveBrazilTimezoneOptionId(ZoneId.of("America/Fortaleza"), fixedNow))
        assertEquals("America/Sao_Paulo", resolveBrazilTimezoneOptionId(ZoneId.of("America/Recife"), fixedNow))
        assertEquals("America/Sao_Paulo", resolveBrazilTimezoneOptionId(ZoneId.of("America/Bahia"), fixedNow))
        assertEquals("America/Sao_Paulo", resolveBrazilTimezoneOptionId(ZoneId.of("Brazil/East"), fixedNow))
        assertEquals("America/Rio_Branco", resolveBrazilTimezoneOptionId(ZoneId.of("America/Eirunepe"), fixedNow))
        assertEquals("America/Noronha", resolveBrazilTimezoneOptionId(ZoneId.of("Brazil/DeNoronha"), fixedNow))

        // Fusos fora do Brasil não viram Acre nem Brasília.
        assertNull(resolveBrazilTimezoneOptionId(ZoneId.of("America/New_York"), fixedNow))
        assertNull(resolveBrazilTimezoneOptionId(ZoneId.of("UTC"), fixedNow))
        assertNull(resolveBrazilTimezoneOptionId(ZoneId.of("Europe/Lisbon"), fixedNow))
        assertNull(resolveBrazilTimezoneOptionId(ZoneId.of("America/Argentina/Buenos_Aires"), fixedNow))
    }

    @Test
    fun `unknown and negative outbox counts add attention status lines when diagnostic succeeded`() {
        val oneUnknown = buildFuncionamentoStatusLines(
            robot = activeRobot,
            outbox = cleanOutbox.copy(unknown = 1L),
            batteryRestricted = false,
        )
        assertTrue(
            oneUnknown.contains(
                FuncionamentoStatusLine(
                    "unknown_replies",
                    "1 registro de resposta não reconhecido — confira em Ferramentas de suporte",
                    FuncionamentoStatusTone.ATTENTION,
                ),
            ),
        )

        val manyUnknown = buildFuncionamentoStatusLines(
            robot = activeRobot,
            outbox = cleanOutbox.copy(unknown = 3L),
            batteryRestricted = false,
        )
        assertTrue(
            manyUnknown.contains(
                FuncionamentoStatusLine(
                    "unknown_replies",
                    "3 registros de resposta não reconhecidos — confira em Ferramentas de suporte",
                    FuncionamentoStatusTone.ATTENTION,
                ),
            ),
        )

        val negative = buildFuncionamentoStatusLines(
            robot = activeRobot,
            outbox = cleanOutbox.copy(uncertain = -1L),
            batteryRestricted = false,
        )
        assertTrue(
            negative.contains(
                FuncionamentoStatusLine(
                    "inconsistent_diagnostic",
                    "Diagnóstico inconsistente — atualize em Ferramentas de suporte",
                    FuncionamentoStatusTone.ATTENTION,
                ),
            ),
        )

        val failed = buildFuncionamentoStatusLines(
            robot = activeRobot,
            outbox = cleanOutbox.copy(unknown = 2L, uncertain = -1L),
            batteryRestricted = false,
            diagnosticFailed = true,
        )
        assertTrue(failed.none { it.id == "unknown_replies" || it.id == "inconsistent_diagnostic" })
    }
}
