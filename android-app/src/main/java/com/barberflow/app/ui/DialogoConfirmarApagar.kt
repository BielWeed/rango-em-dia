package com.barberflow.app.ui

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

private val FormaDialogoConfirmacao = RoundedCornerShape(24.dp)

/**
 * Confirmação de ação que apaga ou substitui dados: o diálogo inteiro rola em letra grande, os botões ficam
 * empilhados com 48 dp ou mais, o botão que cancela tem borda nítida para ser fácil de achar e [habilitado]
 * falso desliga ambos os botões e impede fechar por fora ou pelo Voltar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DialogoConfirmarApagar(
    titulo: String,
    texto: String,
    botao: String,
    habilitado: Boolean,
    onCancelar: () -> Unit,
    onConfirmar: () -> Unit,
    cancelar: String = "Cancelar",
) {
    val cores = MaterialTheme.colorScheme
    BasicAlertDialog(
        onDismissRequest = { if (habilitado) onCancelar() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = habilitado,
            dismissOnClickOutside = habilitado,
        ),
    ) {
        Surface(
            modifier = Modifier
                .padding(horizontal = 24.dp, vertical = 16.dp)
                .widthIn(max = 560.dp)
                .fillMaxWidth(),
            shape = FormaDialogoConfirmacao,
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
                    text = titulo,
                    style = MaterialTheme.typography.titleLarge,
                    color = cores.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = texto,
                    style = MaterialTheme.typography.bodyMedium,
                    color = cores.onSurfaceVariant,
                )
                Button(
                    onClick = onConfirmar,
                    enabled = habilitado,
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
                        text = botao,
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                    )
                }
                OutlinedButton(
                    onClick = onCancelar,
                    enabled = habilitado,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, if (habilitado) cores.outline else cores.outlineVariant),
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
                        text = cancelar,
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}
