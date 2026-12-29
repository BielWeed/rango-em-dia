package com.barberflow.app.restaurante.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.barberflow.app.cardapio.GrupoDeTipo
import com.barberflow.app.cardapio.TipoDeProduto
import com.barberflow.app.ui.ladosLivres
import com.barberflow.app.ui.safeBottomBarPadding

private val FormaCartao = RoundedCornerShape(16.dp)

/** Depois de "Novo item": o tipo decide quais perguntas o produto já traz montadas. */
@Composable
internal fun OQueVaiCadastrar(
    cardapio: String,
    ocupado: Boolean,
    onEscolher: (TipoDeProduto) -> Unit,
    onVoltar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cores = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(cores.background)
            .statusBarsPadding()
            .ladosLivres()
            // Fora da rolagem: ele se mede pela posição na tela, e dentro dela cresceria junto com o conteúdo, sem fim.
            .safeBottomBarPadding()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp),
    ) {
        IconButton(onClick = onVoltar, enabled = !ocupado, modifier = Modifier.padding(start = 12.dp, top = 8.dp)) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Voltar", tint = cores.onSurface)
        }
        Column(Modifier.padding(horizontal = 24.dp)) {
            Text(cardapio.uppercase(), style = MaterialTheme.typography.labelMedium, color = cores.onSurfaceVariant)
            Text(
                text = "O que vai cadastrar?",
                style = MaterialTheme.typography.headlineMedium,
                color = cores.onSurface,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "O produto já vem com as perguntas certas. Você troca os nomes e coloca os preços.",
                style = MaterialTheme.typography.bodyMedium,
                color = cores.onSurfaceVariant,
            )
            for (grupo in GrupoDeTipo.entries) {
                Spacer(Modifier.height(20.dp))
                Text(
                    text = grupo.rotulo,
                    style = MaterialTheme.typography.labelMedium,
                    color = cores.onSurfaceVariant,
                    modifier = Modifier.semantics { heading() },
                )
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (tipo in TipoDeProduto.entries) {
                        if (tipo.grupo == grupo) CartaoTipo(tipo, habilitado = !ocupado, onClick = { onEscolher(tipo) })
                    }
                }
            }
        }
    }
}

@Composable
private fun CartaoTipo(tipo: TipoDeProduto, habilitado: Boolean, onClick: () -> Unit) {
    val cores = MaterialTheme.colorScheme
    Surface(shape = FormaCartao, color = cores.surface, border = BorderStroke(1.dp, cores.outlineVariant)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .clickable(enabled = habilitado, role = Role.Button, onClick = onClick)
                .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(tipo.nome, style = MaterialTheme.typography.titleMedium, color = cores.onSurface)
                Text(tipo.explica, style = MaterialTheme.typography.bodySmall, color = cores.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = cores.onSurfaceVariant)
        }
    }
}
