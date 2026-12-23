package com.barberflow.app.restaurante.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

internal fun nomeDoJeito(umPorVez: Boolean): String = if (umPorVez) "Um por vez" else "Tudo junto"

/** Pedido do dono, 22/12/2026: quem decide como o cliente responde às perguntas de várias escolhas é a casa. */
@Composable
internal fun ComoOClienteEscolhe(umPorVez: Boolean, ocupado: Boolean, onEscolher: (umPorVez: Boolean) -> Unit, onFechar: () -> Unit) {
    AlertDialog(
        onDismissRequest = onFechar,
        title = { Text("Como o cliente escolhe") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Vale onde cabe mais de uma escolha: misturas, sabores e adicionais.", style = MaterialTheme.typography.bodyMedium)
                Jeito(nomeDoJeito(true), "Ele manda 1 e o robô mostra o que já entrou. Depois manda 2, até dizer que está pronto.", umPorVez, !ocupado) { onEscolher(true) }
                Jeito(nomeDoJeito(false), "Ele manda 1 2 4 na mesma mensagem, e o robô já segue. São menos mensagens.", !umPorVez, !ocupado) { onEscolher(false) }
            }
        },
        confirmButton = { TextButton(onClick = onFechar) { Text("Voltar") } },
    )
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
