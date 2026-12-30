package com.barberflow.app.restaurante.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barberflow.app.cardapio.Quadro
import com.barberflow.app.ui.ladosLivres
import com.barberflow.app.ui.safeBottomBarPadding

private val FormaCartaoQuadro = RoundedCornerShape(16.dp)
private const val ESCALA_UMA_COLUNA = 1.3f
private val LARGURA_DUAS_COLUNAS = 340.dp

@Composable
internal fun EscolherQuadro(
    ocupado: Boolean,
    onEscolher: (Quadro) -> Unit,
    onVoltar: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    val densidade = LocalDensity.current
    val principais = Quadro.entries.filter { it != Quadro.OUTRO }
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
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            val duasColunas = densidade.fontScale < ESCALA_UMA_COLUNA && maxWidth >= LARGURA_DUAS_COLUNAS
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (duasColunas) {
                    for (par in principais.chunked(2)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            for (quadro in par) {
                                CartaoQuadroGrade(
                                    emoji = quadro.emoji,
                                    titulo = quadro.nome,
                                    explica = quadro.explica,
                                    habilitado = !ocupado,
                                    onClick = { if (!ocupado) onEscolher(quadro) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                )
                            }
                            if (par.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                    CartaoQuadroGrade(
                        emoji = Quadro.OUTRO.emoji,
                        titulo = Quadro.OUTRO.nome,
                        explica = Quadro.OUTRO.explica,
                        habilitado = !ocupado,
                        onClick = { if (!ocupado) onEscolher(Quadro.OUTRO) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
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
private fun CartaoQuadroGrade(
    emoji: String,
    titulo: String,
    explica: String,
    habilitado: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cores = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = habilitado,
        shape = FormaCartaoQuadro,
        color = cores.surface,
        border = BorderStroke(1.dp, cores.outlineVariant),
        shadowElevation = 0.dp,
        modifier = modifier.heightIn(min = 64.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        ) {
            if (emoji.isNotEmpty()) {
                Text(
                    text = emoji,
                    fontSize = 26.sp,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.clearAndSetSemantics {},
                )
            }
            Text(
                text = titulo,
                style = MaterialTheme.typography.titleMedium,
                color = if (habilitado) cores.onSurface else cores.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (explica.isNotBlank()) {
                Text(
                    text = explica,
                    style = MaterialTheme.typography.bodySmall,
                    color = cores.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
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
