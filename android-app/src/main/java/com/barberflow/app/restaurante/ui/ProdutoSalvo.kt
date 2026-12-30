package com.barberflow.app.restaurante.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.barberflow.app.ui.ladosLivres
import com.barberflow.app.ui.safeBottomBarPadding

private val FormaCartaoSalvo = RoundedCornerShape(16.dp)

@Composable
internal fun ProdutoSalvo(
    nome: String,
    cardapio: String,
    resumo: String,
    onVerCardapio: () -> Unit,
    onMaisUm: () -> Unit,
    onCompletar: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    val fraseCardapio = cardapio.trim().let {
        if (it.isEmpty()) "já está no cardápio" else "já está no cardápio $it"
    }

    BackHandler(enabled = true) { onVerCardapio() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(cores.background)
            .statusBarsPadding()
            .ladosLivres(),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = if (telaBaixa()) 12.dp else 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(cores.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = cores.primary,
                    modifier = Modifier.size(32.dp),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = nome.trim(),
                    style = MaterialTheme.typography.headlineSmall,
                    color = cores.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = fraseCardapio,
                    style = MaterialTheme.typography.titleLarge,
                    color = cores.onSurface,
                )
            }

            if (resumo.isNotBlank()) {
                Surface(
                    shape = FormaCartaoSalvo,
                    color = cores.surface,
                    border = BorderStroke(1.dp, cores.outlineVariant),
                    shadowElevation = 0.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = resumo.trim(),
                        style = MaterialTheme.typography.bodyLarge,
                        color = cores.onSurface,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }

            Surface(
                onClick = onCompletar,
                shape = FormaCartaoSalvo,
                color = cores.surface,
                border = BorderStroke(1.dp, cores.outlineVariant),
                shadowElevation = 0.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "Completar, se quiser",
                            style = MaterialTheme.typography.titleMedium,
                            color = cores.onSurface,
                        )
                        Text(
                            text = "Alergia, dias, adicionais",
                            style = MaterialTheme.typography.bodyMedium,
                            color = cores.onSurfaceVariant,
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = cores.onSurfaceVariant,
                    )
                }
            }

            if (telaBaixa()) {
                Spacer(Modifier.height(4.dp))
                BotaoSecundarioMaisUm(onClick = onMaisUm)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .safeBottomBarPadding()
                .padding(horizontal = 24.dp, vertical = if (telaBaixa()) 8.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = onVerCardapio,
                shape = FormaCartaoSalvo,
                colors = ButtonDefaults.buttonColors(
                    containerColor = cores.primary,
                    contentColor = cores.onPrimary,
                ),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
            ) {
                Text(
                    text = "Ver o cardápio",
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
            }
            if (!telaBaixa()) {
                BotaoSecundarioMaisUm(onClick = onMaisUm)
            }
        }
    }
}

@Composable
private fun BotaoSecundarioMaisUm(onClick: () -> Unit) {
    val cores = MaterialTheme.colorScheme
    OutlinedButton(
        onClick = onClick,
        shape = FormaCartaoSalvo,
        border = BorderStroke(1.dp, cores.outline),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = cores.onSurface),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp),
    ) {
        Text(
            text = "Cadastrar mais um",
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
    }
}
