package com.barberflow.app.restaurante.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val LETRA_MAXIMA_DO_TOPO = 1.5f
private val FormaTitulo = RoundedCornerShape(12.dp)

/** Celular deitado ou janela dividida: o que fica parado na tela encolhe, para sobrar lista. */
@Composable
internal fun telaBaixa(): Boolean = LocalConfiguration.current.screenHeightDp < 480

/**
 * Seta e título parados no alto das telas do cardápio, como na lista de Contatos. Fica FORA da rolagem: dentro dela o topo sumia
 * quando a lista descia (o dono, 29/12/2026). Para não espremer a lista, a letra daqui cresce até 1,5x e o título tem no máximo
 * duas linhas, ou uma em tela baixa. Explicação e o que mais for longo rolam com a lista.
 */
@Composable
internal fun TopoFixo(
    titulo: String,
    onVoltar: () -> Unit,
    modifier: Modifier = Modifier,
    voltarHabilitado: Boolean = true,
    tituloHabilitado: Boolean = true,
    onTocarTitulo: (() -> Unit)? = null,
) {
    val cores = MaterialTheme.colorScheme
    val densidade = LocalDensity.current
    val telaBaixa = telaBaixa()
    // start = 12.dp + 12.dp internos do IconButton (48.dp) alinha o ícone à margem de 24.dp.
    Row(
        modifier = modifier.fillMaxWidth().padding(start = 12.dp, end = 24.dp, top = if (telaBaixa) 0.dp else 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onVoltar, enabled = voltarHabilitado, modifier = Modifier.size(48.dp)) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Voltar",
                tint = if (voltarHabilitado) cores.onSurface else cores.onSurfaceVariant,
            )
        }
        val toque = if (onTocarTitulo == null) {
            Modifier
        } else {
            Modifier.clip(FormaTitulo).clickable(enabled = tituloHabilitado, role = Role.Button, onClick = onTocarTitulo)
        }
        Box(
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).then(toque).padding(horizontal = 4.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            CompositionLocalProvider(
                LocalDensity provides Density(densidade.density, densidade.fontScale.coerceAtMost(LETRA_MAXIMA_DO_TOPO)),
            ) {
                Text(
                    text = titulo,
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold),
                    color = cores.onSurface,
                    maxLines = if (telaBaixa) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() },
                )
            }
        }
    }
}
