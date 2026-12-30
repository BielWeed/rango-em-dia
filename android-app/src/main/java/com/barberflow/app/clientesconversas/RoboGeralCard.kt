package com.barberflow.app.clientesconversas

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barberflow.app.LocalOperationalExecutionState
import com.barberflow.app.adega.data.DEFAULT_STORE_ZONE
import com.barberflow.app.cardapio.hora
import com.barberflow.app.conversas.RobotHeaderTone
import com.barberflow.app.conversas.robotHeaderStatus
import com.barberflow.app.messaging.RobotStatus
import com.barberflow.app.ui.shell.AjusteItem
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.InstallItem
import com.barberflow.app.ui.shell.MainTab
import com.barberflow.app.ui.theme.BarberColors
import java.time.Instant
import java.time.ZoneId

/** Como o robô geral aparece no topo de Clientes. Aqui só se lê: a chave dele mora em Ajustes. */
internal sealed interface RoboGeralEstado {
    /** Ligado e respondendo. [atendendoAgora] é o "atendendo N agora" (zero: só "Robô ligado"). */
    data class Ligado(val atendendoAgora: Int) : RoboGeralEstado

    /** Desligado para todos, com tudo pronto: é só ligar em Ajustes. */
    object Desligado : RoboGeralEstado

    /** Em pausa automática pelo limite da hora: volta sozinho em [voltaAs], mas em Ajustes dá para ligar antes. */
    data class EmPausaDaHora(val voltaAs: String) : RoboGeralEstado

    /** Ainda lendo o estado. */
    object Conferindo : RoboGeralEstado

    /**
     * Falta um passo (ou um sinal caiu). [resolver] é para onde o botão Resolver leva (nulo: não há para onde, como no Android
     * sem suporte, e o botão some).
     */
    data class FaltaPasso(val motivo: String, val resolver: Destination?) : RoboGeralEstado
}

/**
 * O estado do robô geral sai do MESMO [RobotStatus] que Hoje e a Instalação leem; a frase do motivo é a de [robotHeaderStatus].
 * Nenhuma frase nova.
 */
internal fun roboGeralEstado(
    robot: RobotStatus?,
    atendendoAgora: Int,
    zone: ZoneId = DEFAULT_STORE_ZONE,
    nowMs: Long = System.currentTimeMillis(),
): RoboGeralEstado {
    if (robot == null) return RoboGeralEstado.Conferindo
    if (robot.isActive) return RoboGeralEstado.Ligado(atendendoAgora)
    robot.activeHourlyLimitResumeAt(nowMs)?.let { resumeAt ->
        return RoboGeralEstado.EmPausaDaHora(hora(Instant.ofEpochMilli(resumeAt), zone))
    }
    val cabecalho = robotHeaderStatus(
        consent = robot.operationalConsent,
        permission = robot.notificationPermission,
        licensed = robot.licensed,
        paused = robot.paused,
        serviceBound = robot.listenerConnected,
        whatsappBusinessInstalled = robot.whatsappBusinessInstalled,
        androidSupported = robot.androidSupported,
        storeRegistered = robot.storeRegistered,
        licenseEndedText = robot.licenseEnded?.sentence,
    )
    // Pausado de propósito e com tudo pronto: é só o robô desligado para todos.
    if (cabecalho.tone == RobotHeaderTone.PAUSED) return RoboGeralEstado.Desligado
    return RoboGeralEstado.FaltaPasso(
        motivo = cabecalho.statusText,
        resolver = if (cabecalho.showSetupButton) destinoDoMotivo(robot) else null,
    )
}

/** O que o robô geral faz AGORA com quem escreve: é o que a ficha da pessoa e a aba "Com você" vazia podem afirmar. */
internal enum class RoboAgora { RESPONDE, DESLIGADO, FALTA_PASSO, CONFERINDO }

internal fun RoboGeralEstado.agora(): RoboAgora = when (this) {
    is RoboGeralEstado.Ligado -> RoboAgora.RESPONDE
    RoboGeralEstado.Desligado,
    is RoboGeralEstado.EmPausaDaHora -> RoboAgora.DESLIGADO
    is RoboGeralEstado.FaltaPasso -> RoboAgora.FALTA_PASSO
    RoboGeralEstado.Conferindo -> RoboAgora.CONFERINDO
}

/**
 * Para onde o Resolver leva: o MESMO lugar que a frase do motivo manda ir. A frase põe as notificações e o termo antes da
 * ativação (ordem de [robotHeaderStatus]); o destino segue essa mesma ordem, senão o botão levaria a um lugar e a frase
 * falaria de outro.
 */
private fun destinoDoMotivo(robot: RobotStatus): Destination = when {
    !robot.operationalConsent || !robot.notificationPermission -> Destination.RoboGuia
    !robot.licensed -> Destination.InstalacaoItem(InstallItem.ATIVACAO)
    // O nome da casa se escreve em Ajustes.
    robot.whatsappBusinessInstalled && !robot.storeRegistered -> Destination.Ajuste(AjusteItem.NOME)
    else -> Destination.RoboGuia
}

private val CARTAO = RoundedCornerShape(20.dp)
private val LINHA = 20.sp

/** Desta escala de letra para cima (2x é a maior do Android) o botão desce para baixo da frase. É o mesmo limiar de `ClienteLinha`. */
private const val ESCALA_BOTAO_EMBAIXO = 1.6f

/**
 * O robô geral no topo de Clientes: diz como ele está e, quando não responde, leva a quem resolve. Não liga nem desliga: a única
 * chave geral é a de Ajustes. Parar o robô para uma pessoa continua na ficha dela.
 */
@Composable
internal fun RoboGeralCard(
    estado: RoboGeralEstado,
    onAbrir: (Destination) -> Unit,
    modifier: Modifier = Modifier,
    busy: Boolean = false,
) {
    val execucao = LocalOperationalExecutionState.current
    val cores = MaterialTheme.colorScheme
    val ajustes = Destination.Tab(MainTab.ADEGA)
    val aviso = when (estado) {
        is RoboGeralEstado.Ligado -> Aviso(ClientesTextos.roboLigadoAtendendo(estado.atendendoAgora), cores.surface, BarberColors.Ok, borda = true)
        RoboGeralEstado.Desligado -> Aviso(ClientesTextos.ROBO_DESLIGADO, cores.primaryContainer, cores.primary, ClientesTextos.BOTAO_ABRIR_AJUSTES to ajustes)
        is RoboGeralEstado.EmPausaDaHora ->
            Aviso(ClientesTextos.roboPausaDaHora(estado.voltaAs), BarberColors.WaitingCard, BarberColors.WaitingDot, ClientesTextos.BOTAO_ABRIR_AJUSTES to ajustes, embaixo = true)
        RoboGeralEstado.Conferindo -> Aviso(ClientesTextos.ROBO_CONFERINDO, cores.surface, BarberColors.DarkCardLabel, borda = true)
        is RoboGeralEstado.FaltaPasso ->
            Aviso(estado.motivo, BarberColors.WaitingCard, BarberColors.WaitingDot, estado.resolver?.let { ClientesTextos.BOTAO_RESOLVER to it })
    }
    val conferindo = estado is RoboGeralEstado.Conferindo
    val embaixo = aviso.embaixo || LocalDensity.current.fontScale >= ESCALA_BOTAO_EMBAIXO
    val botao: (@Composable () -> Unit)? = aviso.botao?.let { (rotulo, destino) ->
        { BotaoDoAviso(rotulo, !busy && execucao?.busy != true) { if (execucao?.inFlight?.get() != true) onAbrir(destino) } }
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = CARTAO,
        color = aviso.fundo,
        border = if (aviso.borda) BorderStroke(1.dp, cores.outlineVariant) else null,
    ) {
        Column(Modifier.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).padding(vertical = 6.dp)) {
                    // O ponto fica na altura da 1ª linha mesmo quando a letra cresce: metade da linha menos o ponto.
                    val linha = with(LocalDensity.current) { LINHA.toDp() }
                    Box(Modifier.padding(top = (linha / 2 - 4.dp).coerceAtLeast(0.dp)).size(8.dp).clip(CircleShape).background(aviso.ponto))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = aviso.texto,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium, lineHeight = LINHA),
                        color = if (conferindo) cores.onSurfaceVariant else cores.onSurface,
                        modifier = Modifier.weight(1f).then(if (conferindo) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier),
                    )
                }
                if (botao != null && !embaixo) {
                    Spacer(Modifier.width(12.dp))
                    botao()
                }
            }
            // Alinhado com a frase (ponto de 8 dp + vão de 8 dp).
            if (botao != null && embaixo) Box(Modifier.padding(start = 16.dp)) { botao() }
        }
    }
}

private class Aviso(
    val texto: String,
    val fundo: Color,
    val ponto: Color,
    val botao: Pair<String, Destination>? = null,
    val borda: Boolean = false,
    val embaixo: Boolean = false,
)

/** Pílula de 40 dp desenhada, com área de toque de 48 dp. */
@Composable
private fun BotaoDoAviso(rotulo: String, habilitado: Boolean, onClick: () -> Unit) {
    val cores = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .clickable(enabled = habilitado, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.heightIn(min = 40.dp),
            shape = RoundedCornerShape(20.dp),
            color = cores.surface,
            border = BorderStroke(1.dp, cores.outline),
        ) {
            Box(Modifier.padding(horizontal = 20.dp, vertical = 9.dp), contentAlignment = Alignment.Center) {
                Text(rotulo, style = MaterialTheme.typography.labelLarge, color = cores.onSurface, textAlign = TextAlign.Center)
            }
        }
    }
}
