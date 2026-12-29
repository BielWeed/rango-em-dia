package com.barberflow.app.instalacao

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.barberflow.app.LocalOperationalExecutionState
import com.barberflow.app.screens.CopiaActions
import com.barberflow.app.ui.DialogoConfirmarApagar
import com.barberflow.app.ui.theme.BarberColors

/**
 * Tela Cópia de segurança no visual aprovado da Bateria:
 * preserva todas as ações e confirmações de [CopiaActions], com frases simples e sem jargão.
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
    InstalacaoCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Guardar uma cópia",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = "Guarde uma cópia dos pedidos, do cardápio, dos clientes e das configurações da casa fora do celular. Se trocar de aparelho, restaure a cópia e peça um novo código de ativação.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "O arquivo guarda os dados dos seus clientes. Escolha um local seguro.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            GuiaPrimaryStepButton(
                label = "Fazer cópia agora",
                enabled = !busyEffective,
                onClick = {
                    if (!isBusyNow() && restoreUri == null && !eraseDialog) {
                        actions.onExport()
                    }
                },
            )
        }
    }

    InstalacaoCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Restaurar uma cópia",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = BarberColors.WaitingCard,
                border = BorderStroke(1.dp, BarberColors.WaitingBorder),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ErrorOutline,
                        contentDescription = null,
                        tint = BarberColors.WaitingTitle,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "Restaurar substitui os pedidos, o cardápio, os clientes e os dados atuais da casa deste celular. Faça uma cópia antes se precisar guardar o que já existe.",
                        style = MaterialTheme.typography.bodySmall,
                        color = BarberColors.WaitingTitle,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            OutlinedButton(
                enabled = !busyEffective,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
                shape = GuiaButtonShape,
                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
                onClick = {
                    if (!isBusyNow() && restoreUri == null && !eraseDialog) {
                        actions.onPickBackup()
                    }
                },
            ) {
                Text(
                    text = "Restaurar cópia",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }

    if (restoreUri != null) {
        DialogoConfirmarApagar(
            titulo = "Restaurar substitui os dados atuais da casa. Continuar?",
            texto = "Os clientes, o cardápio, os bairros, os pedidos e as configurações da casa deste celular serão substituídos pelo arquivo escolhido: o que não estiver nele será apagado. As conversas em andamento serão limpas, e clientes que pediram exclusão continuam excluídos. O jeito de falar do robô e o pagamento vêm da cópia, e o robô fica desligado: para voltar a responder, passe de novo por “Ligar o robô”. O arquivo deve ser uma cópia do Rango em Dia de até 25 MB.",
            botao = "Restaurar",
            habilitado = !busyEffective,
            onCancelar = { if (!isBusyNow()) actions.onRestoreDismiss() },
            onConfirmar = { if (!isBusyNow()) actions.onRestoreConfirm(restoreUri) },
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
