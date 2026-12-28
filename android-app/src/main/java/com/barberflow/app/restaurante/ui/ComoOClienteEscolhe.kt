package com.barberflow.app.restaurante.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties

private val FormaDialogoEscolhe = RoundedCornerShape(24.dp)

internal fun nomeDoJeito(umPorVez: Boolean): String = if (umPorVez) "Um por vez" else "Tudo junto"

/** Pedido do dono, 22/12/2026: quem decide como o cliente responde às perguntas de várias escolhas é a casa. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ComoOClienteEscolhe(umPorVez: Boolean, ocupado: Boolean, onEscolher: (umPorVez: Boolean) -> Unit, onFechar: () -> Unit) {
    val cores = MaterialTheme.colorScheme
    BasicAlertDialog(
        onDismissRequest = { if (!ocupado) onFechar() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = !ocupado,
            dismissOnClickOutside = !ocupado,
        ),
    ) {
        Surface(
            modifier = Modifier
                .padding(horizontal = 24.dp, vertical = 16.dp)
                .widthIn(max = 560.dp)
                .fillMaxWidth(),
            shape = FormaDialogoEscolhe,
            color = cores.surface,
            shadowElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Como o cliente escolhe",
                    style = MaterialTheme.typography.titleLarge,
                    color = cores.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Vale onde cabe mais de uma escolha: misturas, sabores e adicionais.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = cores.onSurfaceVariant,
                    )
                    Jeito(nomeDoJeito(true), "Ele manda 1 e o robô mostra o que já entrou. Depois manda 2, até dizer que está pronto.", umPorVez, !ocupado) { onEscolher(true) }
                    Jeito(nomeDoJeito(false), "Ele manda 1 2 4 na mesma mensagem, e o robô já segue. São menos mensagens.", !umPorVez, !ocupado) { onEscolher(false) }
                }
                OutlinedButton(
                    onClick = { if (!ocupado) onFechar() },
                    enabled = !ocupado,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, if (!ocupado) cores.outline else cores.outlineVariant),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = cores.onSurface,
                        disabledContentColor = cores.onSurfaceVariant,
                    ),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text(
                        text = "Voltar",
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun Jeito(nome: String, explica: String, marcado: Boolean, habilitado: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .selectable(selected = marcado, enabled = habilitado, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RadioButton(selected = marcado, onClick = null, enabled = habilitado)
        Column(Modifier.weight(1f)) {
            Text(nome, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(explica, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
