package com.barberflow.app.lojapronta

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** O título já nasce grande: acima de 1,5 a letra do celular não o aumenta mais, senão "restaurante" parte no meio em tela estreita. */
@Composable
private fun letraDeTitulo(tamanho: Int): TextUnit = (tamanho * minOf(1f, 1.5f / LocalDensity.current.fontScale)).sp

/** Um botão do rodapé. */
internal class Acao(val texto: String, val aoTocar: () -> Unit)

/**
 * A moldura das telas da loja pronta: seta e título em cima, conteúdo que rola, e o botão preso embaixo com a saída em texto verde.
 * [passo] troca o título por "Passo N de 3" e a barra.
 */
@Composable
internal fun TelaDaLojaPronta(
    titulo: String?,
    onVoltar: (() -> Unit)?,
    ocupado: Boolean,
    aviso: String = "",
    passo: Int? = null,
    principal: Acao? = null,
    alternativa: Acao? = null,
    conteudo: @Composable ColumnScope.() -> Unit,
) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 8.dp, end = 24.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onVoltar != null) {
                    IconButton(onClick = onVoltar, enabled = !ocupado) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar")
                    }
                }
                if (passo != null) {
                    Text("Passo $passo de ${PassoDaConferencia.entries.size}", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (titulo != null) {
                    Text(
                        text = titulo,
                        fontSize = letraDeTitulo(22),
                        lineHeight = letraDeTitulo(28),
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 4.dp).semantics { heading() },
                    )
                }
            }
            if (passo != null) BarraDePassos(passo)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                content = conteudo,
            )
            if (aviso.isNotEmpty()) {
                Text(
                    text = aviso,
                    color = MaterialTheme.colorScheme.error,
                    fontSize = 15.sp,
                    modifier = Modifier
                        .padding(horizontal = 24.dp, vertical = 8.dp)
                        .semantics { liveRegion = LiveRegionMode.Assertive },
                )
            }
            if (principal != null) Rodape(principal, alternativa, ocupado)
        }
    }
}

@Composable
private fun BarraDePassos(passo: Int) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (n in 1..PassoDaConferencia.entries.size) {
            val cor = if (n <= passo) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
            Box(Modifier.weight(1f).height(5.dp).background(cor, RoundedCornerShape(3.dp)))
        }
    }
}

@Composable
private fun Rodape(principal: Acao, alternativa: Acao?, ocupado: Boolean) {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 14.dp, bottom = 12.dp)) {
        BotaoDaLoja(principal, ocupado)
        if (alternativa != null) {
            TextButton(
                onClick = alternativa.aoTocar,
                enabled = !ocupado,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(alternativa.texto, fontSize = 15.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center) }
        }
    }
}

@Composable
internal fun BotaoDaLoja(acao: Acao, ocupado: Boolean) {
    Button(
        onClick = acao.aoTocar,
        enabled = !ocupado,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
    ) { Text(acao.texto, fontSize = 17.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center) }
}

@Composable
internal fun Pergunta(texto: String, explicacao: String, cor: Color = Color.Unspecified) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = texto,
            fontSize = letraDeTitulo(26),
            lineHeight = letraDeTitulo(32),
            fontWeight = FontWeight.Bold,
            color = cor,
            modifier = Modifier.semantics { heading() },
        )
        Text(explicacao, fontSize = 16.sp, lineHeight = 22.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun Secao(texto: String) {
    Text(
        text = texto.uppercase(),
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.semantics { heading() },
    )
}

/** Cartão branco; cada linha é um bloco, com a divisória entre eles. */
@Composable
internal fun Cartao(vararg linhas: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column {
            linhas.forEachIndexed { i, linha ->
                if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                linha()
            }
        }
    }
}

@Composable
internal fun Linha(
    titulo: String,
    texto: String = "",
    habilitada: Boolean = true,
    cor: Color = Color.Unspecified,
    aoTocar: (() -> Unit)? = null,
) {
    val toque = if (aoTocar == null) Modifier else Modifier.clickable(enabled = habilitada, role = Role.Button, onClick = aoTocar)
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).then(toque).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(titulo, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, color = cor)
            if (texto.isNotEmpty()) Text(texto, fontSize = 14.sp, lineHeight = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (aoTocar != null) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
