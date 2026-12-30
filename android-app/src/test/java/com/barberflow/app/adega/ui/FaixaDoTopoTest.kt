package com.barberflow.app.adega.ui

import com.barberflow.app.activation.clockDoubtText
import com.barberflow.app.messaging.RobotStatus
import com.barberflow.app.ui.shell.AjusteItem
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.InstallItem
import com.barberflow.app.ui.shell.MainTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** A faixa única do topo de Pedidos: vale a primeira linha verdadeira da tabela (P25, 24/12). */
class FaixaDoTopoTest {
    private val zone = ZoneId.of("America/Sao_Paulo")
    private val agora = Instant.parse("2026-04-10T15:00:00Z").toEpochMilli()
    private val fim = Instant.parse("2026-04-19T02:59:59Z") // sábado, 18/04, 23:59:59 em São Paulo
    private val ok = RobotStatus(licensed = true, notificationPermission = true, listenerConnected = true, operationalConsent = true, paused = false)
    private val falta = FaltaNaCasa("Coloque os bairros", Destination.Tab(MainTab.ADEGA))

    private val ativacao = Destination.InstalacaoItem(InstallItem.ATIVACAO)
    private val casa = Destination.Tab(MainTab.ADEGA)
    private val guia = Destination.RoboGuia

    private fun faixa(status: RobotStatus?, faltaNaCasa: FaltaNaCasa? = null, soltoHaMs: Long = 0L) =
        buildFaixaDoTopo(status, agora, faltaNaCasa, soltoHaMs, zone, playDistribution = false)

    private fun laranja(texto: String, botao: String, destino: Destination) = FaixaDoTopo(texto, botao, destino, laranja = true)

    private val desligado = laranja("O robô está desligado e não responde ninguém.", "Ligar", guia)

    @Test fun `antes da primeira leitura nao ha faixa`() = assertNull(faixa(null, falta))

    @Test fun `robo atendendo sem nada faltando nao tem faixa`() = assertNull(faixa(ok))

    @Test fun `1a teste acabou`() {
        val acabou = ok.copy(licensed = false, trialExpired = true, deviceCode = "ABCD-EFGH")
        assertEquals(
            FaixaDoTopo(
                "Seu teste grátis acabou e o robô parou. Seus dados estão salvos.",
                "Enviar meu código",
                ativacao,
                laranja = true,
                sharesDeviceCode = true,
            ),
            faixa(acabou.copy(whatsappBusinessInstalled = false, operationalConsent = false), falta),
        )
    }

    @Test fun `1b plano acabou, com e sem data`() {
        val acabou = ok.copy(licensed = false, paidExpired = true, paidEndsAt = fim)
        assertEquals(
            laranja("Seu plano terminou em 18/04 e o robô parou. Seus dados estão salvos.", "Ativar", ativacao),
            faixa(acabou),
        )
        assertEquals(
            laranja("Seu plano terminou e o robô parou. Seus dados estão salvos.", "Ativar", ativacao),
            faixa(acabou.copy(paidEndsAt = null)),
        )
    }

    @Test fun `1c data em duvida vence o teste e o plano`() {
        val duvida = ok.copy(licensed = false, expiredByUnconfirmedClock = true, deviceCode = "ABCD-EFGH")
        assertEquals(laranja(clockDoubtText(trial = true), "Ver", ativacao), faixa(duvida.copy(trialExpired = true)))
        assertEquals(laranja(clockDoubtText(trial = false), "Ver", ativacao), faixa(duvida.copy(paidExpired = true)))
    }

    @Test fun `1d nunca ativado e verde e vence o que falta no celular`() {
        assertEquals(
            FaixaDoTopo("Ative o aparelho para o robô responder", "Ativar", ativacao, laranja = false),
            faixa(ok.copy(licensed = false, whatsappBusinessInstalled = false, paused = true), falta),
        )
    }

    @Test fun `2 falta o WhatsApp Business vence o termo`() {
        assertEquals(
            laranja("Falta o WhatsApp Business neste celular. O robô não responde ninguém.", "Resolver", guia),
            faixa(ok.copy(whatsappBusinessInstalled = false, operationalConsent = false, paused = true)),
        )
    }

    @Test fun `3 termo nao aceito vence a permissao`() {
        assertEquals(desligado, faixa(ok.copy(operationalConsent = false, notificationPermission = false, paused = true)))
    }

    @Test fun `4 falta a permissao vence o nome da casa`() {
        assertEquals(
            laranja("O robô parou: falta liberar as notificações.", "Liberar", guia),
            faixa(ok.copy(notificationPermission = false, storeRegistered = false, listenerConnected = false)),
        )
    }

    @Test fun `5 falta o nome da casa vence a pausa por falhas`() {
        assertEquals(
            laranja("Falta o nome da casa. O robô não responde ninguém.", "Resolver", Destination.Ajuste(AjusteItem.NOME)),
            faixa(ok.copy(storeRegistered = false, paused = true, pausedForFailures = true), falta),
        )
    }

    @Test fun `6 parou por falhas vence o desligado`() {
        assertEquals(
            laranja("O robô parou por segurança. Confira as conversas e ligue de novo.", "Ligar", guia),
            faixa(ok.copy(paused = true, pausedForFailures = true, ownerTurnedOffAt = agora, listenerConnected = false)),
        )
    }

    @Test fun `7 desligado sem marca e laranja, mesmo com o servico solto e algo faltando na casa`() {
        assertEquals(desligado, faixa(ok.copy(paused = true, listenerConnected = false), falta, soltoHaMs = 60_000L))
    }

    @Test fun `7 verde so nas 12 horas depois que a dona desligou`() {
        fun desligadoHa(tempo: Duration) = faixa(ok.copy(paused = true, ownerTurnedOffAt = agora - tempo.toMillis()))
        val verde = desligado.copy(laranja = false)
        assertEquals(verde, desligadoHa(Duration.ZERO))
        assertEquals(verde, desligadoHa(Duration.ofHours(12).minusMillis(1)))
        assertEquals(desligado, desligadoHa(Duration.ofHours(12)))
        assertEquals("hora no futuro", desligado, desligadoHa(Duration.ofMillis(-1)))
    }

    @Test fun `8 servico solto so depois de 30 segundos seguidos`() {
        val solto = ok.copy(listenerConnected = false)
        assertNull(faixa(solto, soltoHaMs = 0L))
        assertNull(faixa(solto, soltoHaMs = 29_999L))
        assertEquals(
            laranja("O celular desligou o robô. Ele não responde ninguém.", "Ligar", guia),
            faixa(solto, soltoHaMs = 30_000L),
        )
        assertNull("religou: o tempo antigo não vale", faixa(ok, soltoHaMs = 30_000L))
    }

    @Test fun `conta dos 30 s recompor nao reinicia`() {
        val conta = ContaDoServicoSolto()
        assertEquals(30_000L, conta.falta(1_000L))
        assertEquals(20_000L, conta.falta(11_000L))
        assertEquals(0L, conta.soltoHaMs)
    }

    @Test fun `conta dos 30 s sair antes reinicia`() {
        val conta = ContaDoServicoSolto()
        conta.falta(1_000L)
        conta.saiu()
        assertEquals(30_000L, conta.falta(21_000L))
        assertEquals(0L, conta.soltoHaMs)
    }

    @Test fun `conta dos 30 s completa sobrevive a sair e so o servico de volta a desfaz`() {
        val conta = ContaDoServicoSolto()
        conta.falta(1_000L)
        conta.completar()
        conta.saiu()
        assertEquals(30_000L, conta.soltoHaMs)
        assertEquals(0L, conta.falta(90_000L))
        conta.voltou()
        assertEquals(0L, conta.soltoHaMs)
        assertEquals(30_000L, conta.falta(100_000L))
    }

    @Test fun `pausa do limite da hora nao tem faixa, mas o servico solto durante ela espera os 30 segundos`() {
        val pausaDaHora = ok.copy(paused = true, hourlyLimitResumeAt = agora + 60_000L)
        assertNull(faixa(pausaDaHora))
        assertNull(faixa(pausaDaHora.copy(listenerConnected = false), soltoHaMs = 29_999L))
        assertEquals("Ligar", faixa(pausaDaHora.copy(listenerConnected = false), soltoHaMs = 30_000L)?.actionLabel)
    }

    @Test fun `Android sem suporte nao tem faixa de robo parado`() {
        val antigo = ok.copy(androidSupported = false, paused = true, operationalConsent = false)
        assertNull(faixa(antigo, falta))
        assertNull(faixa(antigo.copy(licensed = false, trialExpired = true)))
    }

    @Test fun `9 robo atendendo com falta na casa vence o prazo terminando`() {
        assertEquals(
            FaixaDoTopo(falta.aviso, "Resolver", falta.onde, laranja = false),
            faixa(ok.copy(trialEndsAt = fim, trialEndingSoon = true), falta),
        )
    }

    @Test fun `10 prazo terminando em destaque, e o teste calmo nao sobe`() {
        val terminando = ok.copy(trialEndsAt = fim, trialEndingSoon = true)
        assertEquals(
            FaixaDoTopo("Teste grátis: termina sábado, 18/04", "Ver", ativacao, laranja = true, doPrazo = true),
            faixa(terminando),
        )
        assertNull(faixa(ok.copy(trialEndsAt = fim)))
        assertEquals("o robô parado toma o lugar", desligado, faixa(terminando.copy(paused = true)))
    }
}
