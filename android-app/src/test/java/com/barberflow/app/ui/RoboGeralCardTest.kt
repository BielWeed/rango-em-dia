package com.barberflow.app.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import com.barberflow.app.clientesconversas.RoboGeralCard
import com.barberflow.app.clientesconversas.RoboGeralEstado
import com.barberflow.app.clientesconversas.roboGeralEstado
import com.barberflow.app.messaging.RobotStatus
import com.barberflow.app.messaging.UNSUPPORTED_ANDROID_ROBOT_MESSAGE
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.InstallItem
import com.barberflow.app.ui.shell.MainTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** O robô geral no topo de Clientes: só diz como ele está e leva a quem resolve. A chave é a de Ajustes, a única. */
// Gráficos NATIVOS: no modo antigo o Robolectric mede o texto com ~1 px por letra e a frase nunca quebraria.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class RoboGeralCardTest : ClientesHarness() {
    private val abriu = mutableListOf<Destination>()
    private val ajustes = Destination.Tab(MainTab.ADEGA)

    private fun carta(estado: RoboGeralEstado, busy: Boolean = false, escala: Float = 1f) = mostrar(fontScale = escala) {
        RoboGeralCard(estado = estado, busy = busy, onAbrir = { abriu += it }, modifier = Modifier.padding(horizontal = 24.dp))
    }

    /** Nem ligar nem desligar por aqui: com duas chaves, ninguém sabia qual valia. */
    private fun semChave() {
        assertTrue("Clientes não tem chave do robô", allNodes().none { it.config.contains(SemanticsProperties.ToggleableState) })
        naoMostra("Desligar o robô", "Ligar o robô")
    }

    private fun layoutDo(texto: String): TextLayoutResult {
        val resultados = mutableListOf<TextLayoutResult>()
        val acao = nodeWithText(texto).config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action ?: error("sem layout de '$texto'")
        acao.invoke(resultados)
        return resultados.first()
    }

    @Test
    fun `on says how many are being attended and has nothing to touch`() {
        carta(RoboGeralEstado.Ligado(atendendoAgora = 5))
        mostra("Robô ligado · atendendo 5 agora")
        naoMostra("Resolver", "Abrir Ajustes")
        semChave()
        capturar("t5a-01-ligado")
    }

    @Test
    fun `on with nobody being attended says only robo ligado`() {
        carta(RoboGeralEstado.Ligado(atendendoAgora = 0))
        mostra("Robô ligado")
        naoMostra("Robô ligado · atendendo 0 agora")
    }

    @Test
    fun `off leads to the settings tab, where the only switch lives`() {
        carta(RoboGeralEstado.Desligado)
        mostra("Robô desligado para todos")
        semChave()
        capturar("t5a-01b-desligado")
        clicar("Abrir Ajustes")
        assertEquals(listOf<Destination>(ajustes), abriu)
    }

    @Test
    fun `missing step shows the reason and resolver`() {
        carta(RoboGeralEstado.FaltaPasso(motivoReal, Destination.RoboGuia))
        mostra(motivoReal, "Resolver")
        semChave()
        capturar("t5a-01c-falta-passo")
        clicar("Resolver")
        assertEquals(listOf<Destination>(Destination.RoboGuia), abriu)
    }

    @Test
    fun `missing step without a place to fix shows no button`() {
        carta(RoboGeralEstado.FaltaPasso(UNSUPPORTED_ANDROID_ROBOT_MESSAGE, resolver = null))
        mostra(UNSUPPORTED_ANDROID_ROBOT_MESSAGE)
        naoMostra("Resolver", "Abrir Ajustes")
        semChave()
    }

    @Test
    fun `checking shows conferindo and no button`() {
        carta(RoboGeralEstado.Conferindo)
        mostra("Conferindo…")
        naoMostra("Resolver", "Abrir Ajustes")
        semChave()
        capturar("t5a-01d-conferindo")
    }

    @Test
    fun `busy keeps the button from being touched`() {
        carta(RoboGeralEstado.Desligado, busy = true)
        assertFalse(clickableWithText("Abrir Ajustes").isEnabled())
    }

    @Test
    fun `font 2x cuts no line and puts the button below`() {
        val frase = "Robô desligado para todos"
        carta(RoboGeralEstado.Desligado, escala = 2f)
        val layout = layoutDo(frase)
        assertFalse("nenhuma linha é cortada", layout.didOverflowHeight || layout.didOverflowWidth)
        assertEquals(emptyList<String>(), palavrasCortadas(layout, frase))
        val botao = clickableWithText("Abrir Ajustes")
        assertTrue(botao.boundsInRoot.top >= nodeWithText(frase).boundsInRoot.bottom - 1f)
        assertTrue("o botão tem 48dp; veio ${botao.heightDp()} x ${botao.widthDp()}", botao.heightDp() >= 48f && botao.widthDp() >= 48f)
        capturar("t5a-12b-fonte-2x")
    }

    /** As palavras que uma quebra de linha partiu no meio: o fim de uma linha cai entre duas letras, sem espaço nem hífen. */
    private fun palavrasCortadas(layout: TextLayoutResult, texto: String): List<String> {
        val cortadas = mutableListOf<String>()
        for (linha in 0 until layout.lineCount - 1) {
            val fim = layout.getLineEnd(linha)
            if (fim in 1 until texto.length && texto[fim - 1].isLetterOrDigit() && texto[fim].isLetterOrDigit()) {
                val comeco = texto.lastIndexOf(' ', fim - 1) + 1
                val termino = texto.indexOf(' ', fim).let { if (it < 0) texto.length else it }
                cortadas += texto.substring(comeco, termino)
            }
        }
        return cortadas
    }

    private val motivoReal = "Falta liberar as notificações no passo a passo."

    @Test
    fun `missing step at 2x stacks resolver under the reason and cuts no word`() {
        carta(RoboGeralEstado.FaltaPasso(motivoReal, Destination.RoboGuia), escala = 2f)
        val layout = layoutDo(motivoReal)
        assertEquals("nenhuma palavra do motivo é partida no meio", emptyList<String>(), palavrasCortadas(layout, motivoReal))
        assertFalse("nenhuma linha é cortada", layout.didOverflowHeight || layout.didOverflowWidth)
        val motivo = nodeWithText(motivoReal)
        val resolver = clickableWithText("Resolver")
        assertTrue(
            "em 2x o Resolver fica embaixo do motivo: motivo termina em ${motivo.boundsInRoot.bottom}, botão começa em ${resolver.boundsInRoot.top}",
            resolver.boundsInRoot.top >= motivo.boundsInRoot.bottom - 1f,
        )
        assertTrue("o Resolver tem 48dp; veio ${resolver.heightDp()} x ${resolver.widthDp()}", resolver.heightDp() >= 48f && resolver.widthDp() >= 48f)
        capturar("t5a-01c-fonte-2x")
        clicar("Resolver")
        assertEquals(listOf<Destination>(Destination.RoboGuia), abriu)
    }

    @Test
    fun `missing step at 1_3x keeps resolver beside the reason and cuts no word`() {
        carta(RoboGeralEstado.FaltaPasso(motivoReal, Destination.RoboGuia), escala = 1.3f)
        val layout = layoutDo(motivoReal)
        assertEquals(emptyList<String>(), palavrasCortadas(layout, motivoReal))
        val motivo = nodeWithText(motivoReal)
        val resolver = clickableWithText("Resolver")
        assertTrue(
            "em 1,3x o Resolver continua ao lado do motivo: botão começa em ${resolver.boundsInRoot.top}, motivo termina em ${motivo.boundsInRoot.bottom}",
            resolver.boundsInRoot.top < motivo.boundsInRoot.bottom,
        )
        assertTrue("o Resolver tem 48dp; veio ${resolver.heightDp()} x ${resolver.widthDp()}", resolver.heightDp() >= 48f && resolver.widthDp() >= 48f)
        capturar("t5a-01c-fonte-1-3x")
    }

    // ---- O estado sai da MESMA regra da Instalação (RobotStatus), sem inventar motivo.
    private fun robo(
        licensed: Boolean = true,
        permission: Boolean = true,
        listener: Boolean = true,
        consent: Boolean = true,
        paused: Boolean = false,
        whatsapp: Boolean = true,
        android: Boolean = true,
    ) = RobotStatus(
        licensed = licensed,
        notificationPermission = permission,
        listenerConnected = listener,
        operationalConsent = consent,
        paused = paused,
        whatsappBusinessInstalled = whatsapp,
        androidSupported = android,
    )

    @Test
    fun `state maps unread status to conferindo and active to ligado with the count`() {
        assertEquals(RoboGeralEstado.Conferindo, roboGeralEstado(null, 5))
        assertEquals(RoboGeralEstado.Ligado(5), roboGeralEstado(robo(), 5))
    }

    @Test
    fun `state maps paused with everything ready to desligado`() {
        assertEquals(RoboGeralEstado.Desligado, roboGeralEstado(robo(paused = true), 5))
    }

    @Test
    fun `state for a dropped signal while not paused offers resolver`() {
        val estado = roboGeralEstado(robo(permission = false), 0)
        assertEquals(
            RoboGeralEstado.FaltaPasso("Falta liberar as notificações no passo a passo.", Destination.RoboGuia),
            estado,
        )
        val desconectado = roboGeralEstado(robo(listener = false), 0)
        assertEquals(
            RoboGeralEstado.FaltaPasso("Serviço de notificações desconectado.", Destination.RoboGuia),
            desconectado,
        )
    }

    @Test
    fun `state for paused without activation leads to the activation item`() {
        val estado = roboGeralEstado(robo(licensed = false, paused = true), 0)
        assertEquals(
            RoboGeralEstado.FaltaPasso("Falta ativar este aparelho.", Destination.InstalacaoItem(InstallItem.ATIVACAO)),
            estado,
        )
    }

    @Test
    fun `reason and destination agree when activation and notifications are both missing`() {
        // A frase põe as notificações antes da ativação; o destino tem de seguir a MESMA frase.
        val estado = roboGeralEstado(robo(licensed = false, permission = false, paused = true), 0) as RoboGeralEstado.FaltaPasso
        assertEquals("Falta liberar as notificações no passo a passo.", estado.motivo)
        assertEquals(Destination.RoboGuia, estado.resolver)
    }

    @Test
    fun `unsupported android shows the message with no resolver`() {
        val estado = roboGeralEstado(robo(android = false), 0) as RoboGeralEstado.FaltaPasso
        assertEquals(UNSUPPORTED_ANDROID_ROBOT_MESSAGE, estado.motivo)
        assertNull(estado.resolver)
    }

    @Test
    fun `hourly limit pause shows resume time in house timezone, leads to settings and disappears once past`() {
        val manaus = ZoneId.of("America/Manaus")
        val nowMs = ZonedDateTime.of(LocalDate.of(2026, 12, 17), LocalTime.of(19, 30), manaus).toInstant().toEpochMilli()
        val resumeAt = ZonedDateTime.of(LocalDate.of(2026, 12, 17), LocalTime.of(20, 10), manaus).toInstant().toEpochMilli()
        val pausadoDaHora = robo(paused = true).copy(hourlyLimitResumeAt = resumeAt)

        val estado = roboGeralEstado(pausadoDaHora, atendendoAgora = 0, zone = manaus, nowMs = nowMs)
        assertEquals(RoboGeralEstado.EmPausaDaHora("20h10"), estado)

        carta(estado)
        mostra("Em pausa por muitas mensagens. Volta sozinho às 20h10.")
        semChave()
        clicar("Abrir Ajustes")
        assertEquals(listOf<Destination>(ajustes), abriu)

        // Passada a hora da volta, some sozinho.
        val depois = roboGeralEstado(pausadoDaHora, atendendoAgora = 0, zone = manaus, nowMs = resumeAt)
        assertEquals(RoboGeralEstado.Desligado, depois)
    }
}
