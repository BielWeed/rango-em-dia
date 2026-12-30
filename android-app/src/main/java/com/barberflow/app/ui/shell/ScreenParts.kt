package com.barberflow.app.ui.shell

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.barberflow.app.ui.AoLadoOuEmbaixo

/** Margem lateral das telas do desenho. */
private val ScreenMargin = 24.dp

/**
 * Cabeçalho de Pedidos, Cardápio e Clientes: sobretítulo pequeno em caixa alta e título grande. O que era do botão "Instalação"
 * mora em Ajustes. [onOpenInstalacao] não faz mais nada: a tela do Cardápio ainda manda, e sai quando ela parar de mandar.
 */
@Composable
fun TabHeader(overline: String, title: String, modifier: Modifier = Modifier, @Suppress("UNUSED_PARAMETER") onOpenInstalacao: () -> Unit = {}) {
    Column(modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp)) {
        Text(overline.uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
    }
}

/** Cabeçalho da Instalação e dos seus itens: seta de voltar + título (+ ação opcional à direita). */
@Composable
fun SubHeader(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    backEnabled: Boolean = true,
    trailing: @Composable () -> Unit = {},
) {
    // start = 12.dp + 12.dp internos do IconButton (48.dp) alinha o ícone de 24.dp à margem de 24.dp do conteúdo.
    Row(
        modifier.fillMaxWidth().padding(start = 12.dp, end = ScreenMargin, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = { if (backEnabled) onBack() }, enabled = backEnabled) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar")
        }
        AoLadoOuEmbaixo(
            principal = {
                Text(
                    title,
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(end = 8.dp).semantics { heading() },
                )
            },
            lateral = trailing,
            modifier = Modifier.weight(1f),
            vaoEmbaixo = 8.dp,
        )
    }
}

/**
 * Corpo rolável com a margem do desenho. Os painéis antigos não têm rolagem própria nem espaçamento
 * entre os blocos: é esta coluna que dá os dois. O host NÃO rola mais: cada tela rola por conta própria
 * (uma tela com lista preguiçosa não usa esta coluna).
 */
@Composable
fun ScreenColumn(modifier: Modifier = Modifier, scrollState: ScrollState = rememberScrollState(), content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxSize().imePadding().verticalScroll(scrollState).padding(horizontal = ScreenMargin, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}
