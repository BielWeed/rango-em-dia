package com.barberflow.app.restaurante.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barberflow.app.cardapio.Quadro
import com.barberflow.app.ui.ladosLivres
import com.barberflow.app.ui.safeBottomBarPadding

private val FormaCartaoQuadro = RoundedCornerShape(16.dp)

@Composable
internal fun EscolherQuadro(
    ocupado: Boolean,
    onEscolher: (Quadro) -> Unit,
    onVoltar: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    BackHandler(enabled = true) {
        if (!ocupado) onVoltar()
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(cores.background)
            .statusBarsPadding()
            .ladosLivres()
            // Fora da rolagem: dentro dela cresceria junto com o conteúdo.
            .safeBottomBarPadding(),
    ) {
        TopoFixo(
            titulo = "O que vai cadastrar?",
            onVoltar = { if (!ocupado) onVoltar() },
            voltarHabilitado = !ocupado,
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            for (quadro in Quadro.entries) {
                CartaoQuadro(
                    emoji = quadro.emoji,
                    titulo = quadro.nome,
                    explica = quadro.explica,
                    habilitado = !ocupado,
                    onClick = { if (!ocupado) onEscolher(quadro) },
                )
            }
        }
    }
}

@Composable
internal fun ComoVendeSalgados(
    onUmPorUm: () -> Unit,
    onCaixa: () -> Unit,
    onVoltar: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    BackHandler(enabled = true) { onVoltar() }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(cores.background)
            .statusBarsPadding()
            .ladosLivres()
            .safeBottomBarPadding(),
    ) {
        TopoFixo(
            titulo = "Salgados",
            onVoltar = onVoltar,
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Como você vende?",
                style = MaterialTheme.typography.headlineSmall,
                color = cores.onSurface,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(4.dp))
            CartaoQuadro(
                emoji = "",
                titulo = "Um por um",
                explica = "Coxinha, quibe, pastel... cada um com seu preço",
                habilitado = true,
                onClick = onUmPorUm,
            )
            CartaoQuadro(
                emoji = "",
                titulo = "Por caixa ou cento",
                explica = "25, 50 ou 100 unidades, com sabores à escolha",
                habilitado = true,
                onClick = onCaixa,
            )
        }
    }
}

@Composable
private fun CartaoQuadro(
    emoji: String,
    titulo: String,
    explica: String,
    habilitado: Boolean,
    onClick: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = habilitado,
        shape = FormaCartaoQuadro,
        color = cores.surface,
        border = BorderStroke(1.dp, cores.outlineVariant),
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (emoji.isNotEmpty()) {
                Text(
                    text = emoji,
                    fontSize = 24.sp,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.clearAndSetSemantics {},
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = titulo,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (habilitado) cores.onSurface else cores.onSurfaceVariant,
                )
                if (explica.isNotBlank()) {
                    Text(
                        text = explica,
                        style = MaterialTheme.typography.bodyMedium,
                        color = cores.onSurfaceVariant,
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = cores.onSurfaceVariant,
            )
        }
    }
}
