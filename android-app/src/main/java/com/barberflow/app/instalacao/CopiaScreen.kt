package com.barberflow.app.instalacao

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.barberflow.app.LocalOperationalExecutionState
import com.barberflow.app.lojapronta.Acao
import com.barberflow.app.lojapronta.Cartao
import com.barberflow.app.lojapronta.Linha
import com.barberflow.app.lojapronta.Pergunta
import com.barberflow.app.lojapronta.Secao
import com.barberflow.app.lojapronta.TelaDaLojaPronta
import com.barberflow.app.lojapronta.TrocaDaCopia
import com.barberflow.app.screens.CopiaActions
import com.barberflow.app.ui.DialogoConfirmarApagar
import com.barberflow.app.ui.TelaCheiaDialog
import com.barberflow.app.ui.theme.BarberColors

/**
 * "Guardar ou mandar a loja": a cópia da própria casa (com clientes e pedidos), a volta para ela, a loja pronta para outra pessoa e
 * apagar os dados deste celular.
 */
@Composable
internal fun CopiaPanel(busy: Boolean, actions: CopiaActions) {
    val executionState = LocalOperationalExecutionState.current
    val currentExecutionState by rememberUpdatedState(executionState)
    val busyNow by rememberUpdatedState(busy)
    val busyEffective = busy || executionState?.busy == true
    fun isBusyNow(): Boolean = busyNow ||
        currentExecutionState?.busy == true ||
        currentExecutionState?.inFlight?.get() == true
    val restoreUri = actions.restoreUri
    var eraseDialog by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(restoreUri) {
        if (restoreUri != null) eraseDialog = false
    }
    var mandando by rememberSaveable { mutableStateOf(false) }
    fun livre(): Boolean = !isBusyNow() && restoreUri == null && !eraseDialog && !mandando
    Cartao(
        {
            Linha("Guardar uma cópia", "Para você, com clientes e pedidos. Escolha um lugar seguro", !busyEffective) { if (livre()) actions.onExport() }
        },
        {
            Linha("Voltar para uma cópia", "Apaga o de hoje e põe o da cópia", !busyEffective) { if (livre()) actions.onPickBackup() }
        },
    )
    Cartao(
        {
            Linha("Mandar a loja para outra pessoa", "Sem clientes e sem pedidos", !busyEffective) {
                if (livre() && !actions.isFilePickerInFlight()) mandando = true
            }
        },
    )

    if (mandando) {
        MandarLojaPronta(
            chavePix = actions.chavePix,
            ocupado = busyEffective,
            aoVoltar = { mandando = false },
            aoMandar = { comPix ->
                if (!isBusyNow()) {
                    mandando = false
                    actions.onMandarLoja(comPix)
                }
            },
        )
    }

    if (restoreUri != null) {
        TrocarPelaCopia(
            troca = actions.troca,
            ocupado = busyEffective,
            aoVoltar = { if (!isBusyNow()) actions.onRestoreDismiss() },
            aoTrocar = { if (!isBusyNow()) actions.onRestoreConfirm(restoreUri) },
        )
    }

    InstalacaoCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Apagar dados deste celular",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = "Apaga clientes, cardápio, bairros, pedidos e configurações da casa deste aparelho. Clientes que pediram exclusão continuam excluídos. Faça uma cópia antes se precisar guardar.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(
                enabled = !busyEffective,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                onClick = {
                    if (!isBusyNow() && restoreUri == null && !actions.isFilePickerInFlight()) {
                        eraseDialog = true
                    }
                },
            ) {
                Text(
                    text = "Apagar dados do aparelho",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }

    if (eraseDialog && restoreUri == null) {
        DialogoConfirmarApagar(
            titulo = "Apagar dados deste aparelho?",
            texto = "Clientes, cardápio, bairros, pedidos e configurações da casa serão apagados deste aparelho. Clientes que pediram exclusão continuam excluídos. Faça uma cópia antes se precisar guardar.",
            botao = "Apagar dados",
            habilitado = !busyEffective,
            onCancelar = { if (!isBusyNow()) eraseDialog = false },
            onConfirmar = {
                if (!eraseDialog || isBusyNow()) return@DialogoConfirmarApagar
                eraseDialog = false
                actions.onEraseConfirmed()
            },
        )
    }

    Spacer(Modifier.height(16.dp))
}

/** Diz o que vai e o que não vai. A chave Pix nasce desligada: é a única coisa que, errada, manda dinheiro para outra pessoa. */
@Composable
private fun MandarLojaPronta(
    chavePix: suspend () -> String?,
    ocupado: Boolean,
    aoVoltar: () -> Unit,
    aoMandar: (comPix: Boolean) -> Unit,
) {
    val lerChave by rememberUpdatedState(chavePix)
    val chave by produceState<String?>(null) { value = lerChave() }
    var comPix by rememberSaveable { mutableStateOf(false) }
    TelaCheiaDialog(onDismissRequest = aoVoltar) {
        TelaDaLojaPronta(
            titulo = "Mandar a loja pronta",
            onVoltar = aoVoltar,
            ocupado = ocupado,
            principal = Acao("Escolher para quem mandar") { aoMandar(comPix && chave != null) },
        ) {
            Secao("Vai no arquivo")
            Cartao(
                { Linha("Cardápio e preços") },
                { Linha("Horário, entrega e pagamento") },
                { Linha("Endereço da casa") },
                { Linha("WhatsApp da cozinha") },
            )
            Secao("Não vai")
            Cartao({ Linha("Clientes, conversas e pedidos") }, { Linha("Código de ativação") })
            chave?.let { daCasa ->
                Secao("Você escolhe")
                Cartao(
                    {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .toggleable(value = comPix, enabled = !ocupado, role = Role.Switch) { comPix = it }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("Mandar a minha chave Pix", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = if (comPix) "Vai junto: $daCasa" else "Não vai. Ligue só se for a chave certa da loja",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = comPix,
                                onCheckedChange = null,
                                enabled = !ocupado,
                                colors = SwitchDefaults.colors(checkedTrackColor = BarberColors.Ok, checkedBorderColor = BarberColors.Ok),
                            )
                        }
                    },
                )
            }
        }
    }
}

/** O botão cheio é o que não apaga nada. Guardar o de hoje vem antes da troca, sempre; só o celular vazio não tem o que guardar. */
@Composable
private fun TrocarPelaCopia(troca: TrocaDaCopia?, ocupado: Boolean, aoVoltar: () -> Unit, aoTrocar: () -> Unit) {
    TelaCheiaDialog(onDismissRequest = aoVoltar) {
        when {
            troca == null -> TelaDaLojaPronta(
                titulo = "Voltar para uma cópia",
                onVoltar = aoVoltar,
                ocupado = ocupado,
                principal = Acao("Não apagar nada", aoVoltar),
            ) { Pergunta("Lendo a cópia", "Nada mudou no celular.") }

            troca.celularVazio -> TelaDaLojaPronta(
                titulo = "Voltar para uma cópia",
                onVoltar = aoVoltar,
                ocupado = ocupado,
                principal = Acao("Usar esta cópia", aoTrocar),
                alternativa = Acao("Agora não", aoVoltar),
            ) {
                Pergunta("Este celular está vazio", "A cópia entra e nada se perde.")
                Cartao({ Linha("Cópia de ${troca.dataDaCopia}", troca.copia) })
            }

            else -> TelaDaLojaPronta(
                titulo = "Voltar para uma cópia",
                onVoltar = aoVoltar,
                ocupado = ocupado,
                principal = Acao("Não apagar nada", aoVoltar),
                alternativa = Acao("Guardar o de hoje e trocar", aoTrocar),
            ) {
                Pergunta(
                    texto = "Isto apaga o que está hoje no Rango em Dia",
                    explicacao = "Tudo fica como na cópia. O robô fica desligado até você ligar de novo. Não mexe no seu WhatsApp nem nas fotos.",
                    cor = MaterialTheme.colorScheme.error,
                )
                Cartao({ Linha("Hoje", troca.hoje) }, { Linha("Cópia de ${troca.dataDaCopia}", troca.copia) })
            }
        }
    }
}
