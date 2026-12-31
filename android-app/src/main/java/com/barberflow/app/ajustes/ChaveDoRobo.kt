package com.barberflow.app.ajustes

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.ui.SettingsModalSheet
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.instalacao.evaluateRobotSwitch
import com.barberflow.app.lojapronta.Acao
import com.barberflow.app.lojapronta.BotaoDaLoja
import com.barberflow.app.messaging.RobotStatus
import com.barberflow.app.messaging.desligarRobo
import com.barberflow.app.messaging.ligarRobo
import com.barberflow.app.messaging.readRobotStatus
import com.barberflow.app.screens.ScreenHost
import com.barberflow.app.screens.rememberInstalacaoRobotStatusSamples
import com.barberflow.app.ui.FeedbackNotice
import com.barberflow.app.ui.finishDespiteRotation
import com.barberflow.app.ui.updateScreenAfterSave
import kotlinx.coroutines.CancellationException
import java.time.Instant

private const val UMA_HORA_EM_SEGUNDOS = 3_600L

private class EstadoTrocado(val valeAteALeitura: Long, val estado: RobotStatus)

/**
 * "Robô responde os clientes": a única chave geral do robô. Mostra o estado real; sem tudo pronto ela não liga, e a linha leva ao
 * que falta. Desligar sempre pergunta. A gravação é a de messaging/RobotToggle.kt: nunca mexe no aceite nem nas pessoas bloqueadas.
 */
@Composable
internal fun ChaveDoRobo(db: AppDatabase, host: ScreenHost) {
    val contexto = LocalContext.current
    val leituras = rememberInstalacaoRobotStatusSamples(db)
    val leitura by leituras.sample
    // Depois do toque vale o estado relido na hora, até a próxima leitura começar.
    var trocado by remember(db) { mutableStateOf<EstadoTrocado?>(null) }
    LaunchedEffect(leitura, trocado) {
        val atual = trocado ?: return@LaunchedEffect
        if (leitura.status != null && leitura.pollTick > atual.valeAteALeitura) trocado = null
    }
    val chave = evaluateRobotSwitch(trocado?.estado ?: leitura.status)
    var perguntando by rememberSaveable { mutableStateOf(false) }

    fun trocar(ligar: Boolean) {
        val app = contexto.applicationContext ?: contexto
        host.execute {
            val resultado = finishDespiteRotation { if (ligar) ligarRobo(app, db) else desligarRobo(app) }
            val relido = try {
                readRobotStatus(app, db)
            } catch (_: CancellationException) {
                // Tela descartada pelo giro: a recriada lê o estado sozinha, mas o aviso segue.
                null
            } catch (_: Exception) {
                null
            }
            updateScreenAfterSave { trocado = relido?.let { EstadoTrocado(leituras.currentStartedSeq(), it) } }
            if (resultado.aviso) throw FeedbackNotice(resultado.mensagem)
            resultado.mensagem
        }
    }

    val destino = chave.fixDestination
    val aoMudar: (Boolean) -> Unit = { ligar -> if (ligar) trocar(true) else perguntando = true }
    if (chave.switchEnabled && destino == null) {
        LinhaDeChave("Robô responde os clientes", chave.checked, !host.busy, if (chave.checked) "Ligado" else "Desligado", aoMudar)
    } else {
        val toque = if (destino == null) Modifier else Modifier.clickable(enabled = !host.busy, role = Role.Button) { host.navigate(destino) }
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).then(toque).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            NomeEEstado("Robô responde os clientes", chave.subtitle, Modifier.weight(1f))
            // O texto promete o passo a passo: tocar nele leva lá, e só a chave liga o robô. Travada, ela ainda é uma chave para quem usa leitor de tela.
            Box(
                Modifier
                    .semantics { contentDescription = "Robô responde os clientes" }
                    .toggleable(value = chave.checked, enabled = chave.switchEnabled && !host.busy, role = Role.Switch, onValueChange = aoMudar)
                    .heightIn(min = 48.dp),
                contentAlignment = Alignment.Center,
            ) { Chave(chave.checked, chave.switchEnabled) }
        }
    }
    // Ligado para o aplicativo, mas sem poder responder: ainda dá para desligar.
    if (chave.canForcePause) BotaoVermelho("Desligar o robô", !host.busy) { perguntando = true }

    if (perguntando) {
        SettingsModalSheet(title = "Desligar o robô?", busy = host.busy, onDismiss = { perguntando = false }) {
            Explicacao("Nenhum cliente será respondido.")
            BotaoDaLoja(Acao("Deixar ligado") { perguntando = false }, host.busy)
            BotaoDaFolha("Só pausar pedidos por 1 hora", MaterialTheme.colorScheme.onSurface, MaterialTheme.colorScheme.outline, !host.busy) {
                perguntando = false
                // Pelo botão vermelho o robô não está respondendo: prometer que continua seria mentira.
                host.gravarNaHora("Pedidos pausados por 1 hora." + if (chave.checked) " O robô continua respondendo." else "") {
                    val pausou = RoomCasaRepository(db).pausarSemEncurtar(Instant.now().plusSeconds(UMA_HORA_EM_SEGUNDOS))
                    if (pausou) null else "Os pedidos já estavam pausados por mais tempo. Nada mudou."
                }
            }
            BotaoDaFolha("Desligar o robô", MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.error, !host.busy) {
                perguntando = false
                trocar(false)
            }
        }
    }
}

@Composable
private fun BotaoDaFolha(texto: String, cor: Color, borda: Color, habilitado: Boolean, aoTocar: () -> Unit) {
    OutlinedButton(
        onClick = aoTocar,
        enabled = habilitado,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, borda),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = cor),
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
    ) { Text(texto, fontSize = 16.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center) }
}
