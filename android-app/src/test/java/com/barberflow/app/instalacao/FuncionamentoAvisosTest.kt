package com.barberflow.app.instalacao

import com.barberflow.app.messaging.RobotAlertsState
import com.barberflow.app.messaging.RobotStatus
import com.barberflow.app.messaging.StoppedWithoutWarningCounts
import com.barberflow.app.messaging.StoreRequestAlerts
import com.barberflow.app.adega.ui.buildAlertsOffLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/** Avisos do robô na tela Funcionamento e na tela de Pedidos (spec A e D). */
class FuncionamentoAvisosTest {
    private val ok = RobotStatus(licensed = true, notificationPermission = true, listenerConnected = true, operationalConsent = true, paused = false)
    private val saoPaulo = ZoneId.of("America/Sao_Paulo")

    // ---------- RobotStatus ----------

    @Test fun `alertsEnabled never counts toward isActive`() {
        assertTrue(ok.alertsEnabled)
        assertTrue(ok.copy(alertsEnabled = false).isActive)
        assertFalse(ok.copy(alertsEnabled = false, paused = true).isActive)
        for (mask in 0 until 64) {
            val status = RobotStatus(
                licensed = mask and 1 != 0, notificationPermission = mask and 2 != 0, listenerConnected = mask and 4 != 0,
                operationalConsent = mask and 8 != 0, paused = mask and 16 != 0, whatsappBusinessInstalled = mask and 32 != 0,
            )
            assertEquals(status.isActive, status.copy(alertsEnabled = false).isActive)
        }
    }

    // ---------- tela de Pedidos (na adega ela faz o papel do banner de Hoje do salão) ----------

    @Test fun `robot active with alerts on has no extra line`() {
        assertNull(buildAlertsOffLine(ok))
    }

    @Test fun `robot active with alerts off adds the approved line and button`() {
        val line = buildAlertsOffLine(ok.copy(alertsEnabled = false))!!
        assertEquals("Avisos desligados: pedido novo não toca, e você não fica sabendo se o robô parar.", line.text)
        assertEquals("Ligar avisos", line.actionLabel)
    }

    @Test fun `robot not answering never offers the alerts button`() {
        for (status in listOf(null, ok.copy(paused = true, alertsEnabled = false), ok.copy(androidSupported = false, alertsEnabled = false), ok.copy(whatsappBusinessInstalled = false, alertsEnabled = false))) {
            assertNull("$status", buildAlertsOffLine(status))
        }
    }

    // ---------- Funcionamento ----------

    @Test fun `alerts line is green when on and attention when off, using the same sentence as Pedidos`() {
        val on = buildFuncionamentoAvisosLines(ok, null).single { it.id == "alerts" }
        assertEquals(FuncionamentoStatusTone.OK, on.tone)
        assertEquals("Avisos ligados: o celular toca no pedido novo e avisa se o robô parar. Precisa estar com som e fora do Não perturbe.", on.text)

        val off = buildFuncionamentoAvisosLines(ok.copy(alertsEnabled = false), null).single { it.id == "alerts" }
        assertEquals(FuncionamentoStatusTone.ATTENTION, off.tone)
        assertEquals("Avisos desligados: pedido novo não toca, e você não fica sabendo se o robô parar.", off.text)
    }

    @Test fun `while the robot state is still loading there is no alerts line and no invented number`() {
        assertTrue(buildFuncionamentoAvisosLines(null, null).isEmpty())
    }

    @Test fun `stopped-without-warning counter shows zero, one and many with the last date`() {
        val zero = buildFuncionamentoAvisosLines(ok, StoppedWithoutWarningCounts()).single { it.id == "stopped_without_warning" }
        assertEquals("O celular ainda não parou o robô sem avisar", zero.text)
        assertEquals(FuncionamentoStatusTone.OK, zero.tone)

        // 14/11/2023 22:13:20 UTC = 19:13 em Brasília.
        val at = 1_700_000_000_000L
        val one = buildFuncionamentoAvisosLines(ok, StoppedWithoutWarningCounts(total = 1, withKeepAlive = 1, lastAt = at), saoPaulo)
            .single { it.id == "stopped_without_warning" }
        assertEquals("O celular parou o robô sem avisar 1 vez (última em 14/11 às 19:13)", one.text)
        assertEquals(FuncionamentoStatusTone.ATTENTION, one.tone)

        val many = buildFuncionamentoAvisosLines(ok, StoppedWithoutWarningCounts(total = 3, withoutKeepAlive = 3, lastAt = at), saoPaulo)
            .single { it.id == "stopped_without_warning" }
        assertEquals("O celular parou o robô sem avisar 3 vezes (última em 14/11 às 19:13)", many.text)
    }

    @Test fun `counter not read yet shows no line`() {
        assertTrue(buildFuncionamentoAvisosLines(ok, null).none { it.id == "stopped_without_warning" })
    }

    @Test fun `existing status lines are untouched by the new ones`() {
        val lines = buildFuncionamentoStatusLines(robot = ok, outbox = null, batteryRestricted = false)
        assertTrue(lines.none { it.id == "alerts" || it.id == "stopped_without_warning" })
    }

    // ---------- canais específicos desligados ----------

    @Test fun `effectiveAlertsState keeps alertsEnabled compatibility and never counts toward isActive`() {
        assertEquals(RobotAlertsState.Enabled, ok.effectiveAlertsState)
        assertEquals(RobotAlertsState.StopAlertsOff, ok.copy(alertsEnabled = false).effectiveAlertsState)

        val ordersOff = ok.copy(
            alertsEnabled = false,
            alertsState = RobotAlertsState.ChannelsOff(listOf("Pedidos da casa")),
        )
        assertEquals(RobotAlertsState.ChannelsOff(listOf("Pedidos da casa")), ordersOff.effectiveAlertsState)
        assertTrue(ordersOff.isActive)
        assertTrue(ok.copy(alertsState = RobotAlertsState.StopAlertsOff).isActive)
    }

    @Test fun `Funcionamento shows specific blocked channel names instead of stop alerts off`() {
        val oneOrder = buildFuncionamentoAvisosLines(
            ok.copy(alertsEnabled = false, alertsState = RobotAlertsState.ChannelsOff(listOf("Pedidos da casa"))),
            null,
        ).single { it.id == "alerts" }
        assertEquals(FuncionamentoStatusTone.ATTENTION, oneOrder.tone)
        assertEquals("Pedido novo não toca: o aviso \"Pedidos da casa\" está desligado ou sem som.", oneOrder.text)

        val oneBlind = buildFuncionamentoAvisosLines(
            ok.copy(alertsEnabled = false, alertsState = RobotAlertsState.ChannelsOff(listOf("Clientes sem resposta"))),
            null,
        ).single { it.id == "alerts" }
        assertEquals(FuncionamentoStatusTone.ATTENTION, oneBlind.tone)
        assertEquals("Aviso desligado ou sem som no celular: Clientes sem resposta", oneBlind.text)

        val two = buildFuncionamentoAvisosLines(
            ok.copy(
                alertsEnabled = false,
                alertsState = RobotAlertsState.ChannelsOff(
                    listOf("Cliente pediu a casa", "Pedidos da casa"),
                ),
            ),
            null,
        ).single { it.id == "alerts" }
        assertEquals(FuncionamentoStatusTone.ATTENTION, two.tone)
        assertEquals("Pedido novo não toca: o aviso \"Pedidos da casa\" está desligado ou sem som. Aviso desligado ou sem som no celular: Cliente pediu a casa", two.text)

        val three = buildFuncionamentoAvisosLines(
            ok.copy(
                alertsEnabled = false,
                alertsState = RobotAlertsState.ChannelsOff(
                    listOf("Cliente pediu a casa", "Clientes sem resposta", "Pedidos da casa"),
                ),
            ),
            null,
        ).single { it.id == "alerts" }
        assertEquals(FuncionamentoStatusTone.ATTENTION, three.tone)
        assertEquals(
            "Pedido novo não toca: o aviso \"Pedidos da casa\" está desligado ou sem som. Avisos desligados ou sem som no celular: Cliente pediu a casa e Clientes sem resposta",
            three.text,
        )

        // Só "Robô parou" desligado: o pedido novo toca, e a frase não pode dizer que não.
        val oneStop = buildFuncionamentoAvisosLines(
            ok.copy(alertsEnabled = false, alertsState = RobotAlertsState.ChannelsOff(listOf("Robô parou"))),
            null,
        ).single { it.id == "alerts" }
        assertEquals(FuncionamentoStatusTone.ATTENTION, oneStop.tone)
        assertEquals("Aviso desligado ou sem som no celular: Robô parou", oneStop.text)

        val stopOff = buildFuncionamentoAvisosLines(
            ok.copy(alertsEnabled = false, alertsState = RobotAlertsState.StopAlertsOff),
            null,
        ).single { it.id == "alerts" }
        assertEquals(FuncionamentoStatusTone.ATTENTION, stopOff.tone)
        assertEquals(ALERTS_OFF_TEXT, stopOff.text)
    }

    @Test fun `Pedidos banner names the order and store request channels, and hides only the unanswered list`() {
        val ordersOnly = buildAlertsOffLine(
            ok.copy(alertsEnabled = false, alertsState = RobotAlertsState.ChannelsOff(listOf("Pedidos da casa"))),
        )!!
        assertEquals("Pedido novo não toca: o aviso \"Pedidos da casa\" está desligado ou sem som.", ordersOnly.text)
        assertEquals(
            "Aviso desligado ou sem som no celular: Robô parou",
            buildAlertsOffLine(ok.copy(alertsEnabled = false, alertsState = RobotAlertsState.ChannelsOff(listOf("Robô parou"))))!!.text,
        )
        assertNull(
            buildAlertsOffLine(
                ok.copy(alertsEnabled = false, alertsState = RobotAlertsState.ChannelsOff(listOf("Clientes sem resposta"))),
            ),
        )
        val blindAndOrder = buildAlertsOffLine(
            ok.copy(
                alertsEnabled = false,
                alertsState = RobotAlertsState.ChannelsOff(listOf("Clientes sem resposta", "Pedidos da casa")),
            ),
        )!!
        assertEquals("Pedido novo não toca: o aviso \"Pedidos da casa\" está desligado ou sem som.", blindAndOrder.text)

        val storeOnly = buildAlertsOffLine(
            ok.copy(
                alertsEnabled = false,
                alertsState = RobotAlertsState.ChannelsOff(
                    listOf(StoreRequestAlerts.CHANNEL_NAME),
                ),
            ),
        )!!
        assertEquals("Aviso desligado ou sem som no celular: Cliente pediu a casa", storeOnly.text)
        assertEquals("Ligar avisos", storeOnly.actionLabel)

        val storeAndOrder = buildAlertsOffLine(
            ok.copy(
                alertsEnabled = false,
                alertsState = RobotAlertsState.ChannelsOff(
                    listOf(StoreRequestAlerts.CHANNEL_NAME, "Pedidos da casa"),
                ),
            ),
        )!!
        assertEquals("Pedido novo não toca: o aviso \"Pedidos da casa\" está desligado ou sem som. Aviso desligado ou sem som no celular: Cliente pediu a casa", storeAndOrder.text)
        assertEquals("Ligar avisos", storeAndOrder.actionLabel)

        val stopOff = buildAlertsOffLine(
            ok.copy(alertsEnabled = false, alertsState = RobotAlertsState.StopAlertsOff),
        )!!
        assertEquals(ALERTS_OFF_TEXT, stopOff.text)
        assertEquals("Ligar avisos", stopOff.actionLabel)

        assertNull(
            buildAlertsOffLine(
                ok.copy(
                    paused = true,
                    alertsEnabled = false,
                    alertsState = RobotAlertsState.ChannelsOff(
                        listOf(StoreRequestAlerts.CHANNEL_NAME),
                    ),
                ),
            ),
        )
    }
}
