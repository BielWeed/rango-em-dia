package com.barberflow.app.conversas

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties

private val FormaDialogoBloqueio = RoundedCornerShape(24.dp)

/**
 * Confirmação antes de bloquear uma conversa. É o que sobrou do painel de Conversas, que saiu quando as conversas passaram para a
 * tela Clientes: quem ainda a usa é a folha do pedido ("Bloquear" no detalhe do pedido). A tela Clientes tem a própria confirmação.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BlockConfirmationDialog(
    name: String,
    busy: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    BasicAlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = !busy,
            dismissOnClickOutside = !busy,
        ),
    ) {
        Surface(
            modifier = Modifier
                .padding(horizontal = 24.dp, vertical = 16.dp)
                .widthIn(max = 560.dp)
                .fillMaxWidth(),
            shape = FormaDialogoBloqueio,
            color = cores.surface,
            shadowElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .imePadding()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = blockConfirmationTitle(name),
                    style = MaterialTheme.typography.titleLarge,
                    color = cores.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = BLOCK_CONFIRMATION_MESSAGE,
                    style = MaterialTheme.typography.bodyMedium,
                    color = cores.onSurfaceVariant,
                )
                Button(
                    onClick = onConfirm,
                    enabled = !busy,
                    shape = MaterialTheme.shapes.medium,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = cores.error,
                        contentColor = cores.onError,
                        disabledContainerColor = cores.surfaceVariant,
                        disabledContentColor = cores.onSurfaceVariant,
                    ),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text(
                        text = "Bloquear",
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                    )
                }
                OutlinedButton(
                    onClick = { if (!busy) onDismiss() },
                    enabled = !busy,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, if (!busy) cores.outline else cores.outlineVariant),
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
                        text = "Cancelar",
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}
