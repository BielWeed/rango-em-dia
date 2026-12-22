package com.barberflow.app.conversas

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

/**
 * Confirmação antes de bloquear uma conversa. É o que sobrou do painel de Conversas, que saiu quando as conversas passaram para a
 * tela Clientes: quem ainda a usa é a folha do pedido ("Bloquear" no detalhe do pedido). A tela Clientes tem a própria confirmação.
 */
@Composable
internal fun BlockConfirmationDialog(
    name: String,
    busy: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(blockConfirmationTitle(name)) },
        text = { Text(BLOCK_CONFIRMATION_MESSAGE) },
        confirmButton = {
            TextButton(
                enabled = !busy,
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text("Bloquear")
            }
        },
        dismissButton = {
            TextButton(
                enabled = !busy,
                onClick = onDismiss,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text("Cancelar")
            }
        },
    )
}
