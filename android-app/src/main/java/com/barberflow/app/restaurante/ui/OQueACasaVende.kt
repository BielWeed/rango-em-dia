package com.barberflow.app.restaurante.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.barberflow.app.cardapio.GrupoModelo
import com.barberflow.app.cardapio.MODELOS
import com.barberflow.app.cardapio.Modelo
import com.barberflow.app.ui.ladosLivres
import com.barberflow.app.ui.safeBottomBarPadding

// Salva como lista para o Bundle do Android não rejeitar tipos imutáveis de Set ao girar a tela.
private val ConjuntoDeIdsSaver: Saver<Set<String>, Any> = listSaver(
    save = { it.toList() },
    restore = { it.toSet() },
)

private val FormaCartao = RoundedCornerShape(16.dp)
private val FormaQuadrado = RoundedCornerShape(6.dp)

@Composable
internal fun OQueACasaVende(
    primeiraVez: Boolean,
    ocupado: Boolean,
    onMontar: (Set<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cores = MaterialTheme.colorScheme
    val grupos = remember { MODELOS.groupBy { it.grupo } }
    var marcados by rememberSaveable(stateSaver = ConjuntoDeIdsSaver) { mutableStateOf(emptySet()) }
    var aguardandoEnvio by remember { mutableStateOf(false) }
    var viuOcupado by remember { mutableStateOf(false) }

    // Trava toque duplo: depois de enviar, só religa quando `ocupado` completar um ciclo true -> false
    // ou quando o usuário alterar a seleção.
    LaunchedEffect(ocupado) {
        if (ocupado) {
            if (aguardandoEnvio) viuOcupado = true
        } else if (aguardandoEnvio && viuOcupado) {
            aguardandoEnvio = false
            viuOcupado = false
        }
    }

    fun alternar(id: String) {
        if (ocupado) return
        marcados = if (id in marcados) marcados - id else marcados + id
        aguardandoEnvio = false
        viuOcupado = false
    }

    val umaColuna = LocalDensity.current.fontScale > 1.5f
    val podeMontar = marcados.isNotEmpty() && !ocupado && !aguardandoEnvio

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(cores.background)
            .statusBarsPadding(),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .ladosLivres()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 24.dp),
        ) {
            if (primeiraVez) {
                BarraDePasso()
                Spacer(Modifier.height(16.dp))
            }

            Text(
                text = "O que sua casa vende?",
                style = MaterialTheme.typography.headlineMedium,
                color = cores.onSurface,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Marque tudo. O cardápio já vem montado, e você só troca nomes e coloca os preços.",
                style = MaterialTheme.typography.bodyMedium,
                color = cores.onSurfaceVariant,
            )

            for (grupo in GrupoModelo.entries) {
                val modelosDoGrupo = grupos[grupo].orEmpty()
                if (modelosDoGrupo.isEmpty()) continue
                Spacer(Modifier.height(20.dp))
                Text(
                    text = grupo.rotulo(),
                    style = MaterialTheme.typography.labelMedium,
                    color = cores.onSurfaceVariant,
                    modifier = Modifier.semantics { heading() },
                )
                Spacer(Modifier.height(8.dp))
                GradeDeModelos(
                    modelos = modelosDoGrupo,
                    marcados = marcados,
                    habilitado = !ocupado,
                    umaColuna = umaColuna,
                    onAlternar = { alternar(it) },
                )
            }
        }

        HorizontalDivider(color = cores.outlineVariant)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(cores.surface)
                .ladosLivres()
                .safeBottomBarPadding()
                .padding(horizontal = 24.dp, vertical = 16.dp),
        ) {
            Button(
                onClick = {
                    if (marcados.isNotEmpty() && !ocupado && !aguardandoEnvio) {
                        aguardandoEnvio = true
                        viuOcupado = false
                        onMontar(marcados.toSet())
                    }
                },
                enabled = podeMontar,
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(
                    containerColor = cores.primary,
                    contentColor = cores.onPrimary,
                    disabledContainerColor = cores.surfaceVariant,
                    disabledContentColor = cores.onSurfaceVariant,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp),
            ) {
                Text(
                    text = rotuloDoBotao(marcados.size),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun BarraDePasso() {
    val cores = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape)
                .background(cores.outlineVariant),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(1f / 3f)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(cores.primary),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = "PASSO 1 DE 3",
            style = MaterialTheme.typography.labelSmall,
            color = cores.onSurfaceVariant,
        )
    }
}

@Composable
private fun GradeDeModelos(
    modelos: List<Modelo>,
    marcados: Set<String>,
    habilitado: Boolean,
    umaColuna: Boolean,
    onAlternar: (String) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (umaColuna) {
            for (modelo in modelos) {
                CartaoModelo(
                    modelo = modelo,
                    marcado = modelo.id in marcados,
                    habilitado = habilitado,
                    onAlternar = { onAlternar(modelo.id) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        } else {
            for (linha in modelos.chunked(2)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CartaoModelo(
                        modelo = linha[0],
                        marcado = linha[0].id in marcados,
                        habilitado = habilitado,
                        onAlternar = { onAlternar(linha[0].id) },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                    if (linha.size > 1) {
                        CartaoModelo(
                            modelo = linha[1],
                            marcado = linha[1].id in marcados,
                            habilitado = habilitado,
                            onAlternar = { onAlternar(linha[1].id) },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun CartaoModelo(
    modelo: Modelo,
    marcado: Boolean,
    habilitado: Boolean,
    onAlternar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cores = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.heightIn(min = 48.dp),
        shape = FormaCartao,
        color = if (marcado) cores.primaryContainer else cores.surface,
        border = BorderStroke(
            width = if (marcado) 2.dp else 1.dp,
            color = if (marcado) cores.primary else cores.outlineVariant,
        ),
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(
                    value = marcado,
                    enabled = habilitado,
                    role = Role.Checkbox,
                    onValueChange = { onAlternar() },
                )
                .padding(start = 12.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = modelo.nome,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = if (marcado) cores.onPrimaryContainer else cores.onSurface,
                modifier = Modifier.weight(1f),
            )
            QuadradoMarcacao(marcado = marcado)
        }
    }
}

@Composable
private fun QuadradoMarcacao(marcado: Boolean) {
    val cores = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(20.dp)
            .clip(FormaQuadrado)
            .then(
                if (marcado) {
                    Modifier.background(cores.primary)
                } else {
                    Modifier.border(1.5.dp, cores.outline, FormaQuadrado)
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (marcado) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = cores.onPrimary,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

private fun GrupoModelo.rotulo(): String = when (this) {
    GrupoModelo.REFEICAO -> "REFEIÇÃO"
    GrupoModelo.LANCHE -> "LANCHE"
    GrupoModelo.DOCE_E_GELADO -> "DOCE E GELADO"
    GrupoModelo.MAIS -> "MAIS"
}

private fun rotuloDoBotao(marcados: Int): String = when (marcados) {
    0 -> "Marque pelo menos um"
    1 -> "Montar com 1 marcado"
    else -> "Montar com $marcados marcados"
}
