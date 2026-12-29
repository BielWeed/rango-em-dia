package com.barberflow.app.clientesconversas

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.barberflow.app.clientes.formatPhone
import com.barberflow.app.data.ClientEntity

// =====================================================================================================================
// O CONTEÚDO DE "CORRIGIR CONVERSA" (06b) E DA ESCOLHA DE CLIENTE
//
// Não é uma folha à parte: a [ClienteDetalheSheet] troca o conteúdo dela por estes (o desenho 06b diz "o MESMO painel troca
// de conteúdo"). Aqui só se desenha; quem grava é a folha de detalhe.
// =====================================================================================================================

/** Voltar + título, a linha de cima das duas telas. */
@Composable
private fun CabecalhoComVoltar(titulo: String, ocupado: Boolean, onVoltar: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
        Box(
            modifier = Modifier
                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                .clickable(enabled = !ocupado, role = Role.Button, onClick = onVoltar)
                .semantics { contentDescription = ClientesTextos.VOLTAR },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
        }
        Text(
            text = titulo,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f).padding(start = 4.dp).semantics { heading() },
        )
    }
}

/**
 * Corrigir conversa (06b). [duasConversas]: a explicação "tem 2 conversas" só aparece quando é verdade (a pessoa tem mesmo
 * duas ativas). "Separar" some para conversa bloqueada: separar é para quem o robô responde, e a bloqueada já não responde.
 */
@Composable
internal fun CorrigirConversaConteudo(
    nomeDoCliente: String,
    item: BlocoWhatsApp.Item,
    duasConversas: Boolean,
    ocupado: Boolean,
    erro: String?,
    onVoltar: () -> Unit,
    onOutroCliente: () -> Unit,
    onSeparar: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    CabecalhoComVoltar(ClientesTextos.CORRIGIR_TITULO, ocupado, onVoltar)
    if (duasConversas) {
        Text(
            text = ClientesTextos.corrigirIntro(nomeDoCliente),
            style = MaterialTheme.typography.bodyMedium,
            color = cores.onSurfaceVariant,
            modifier = Modifier.padding(top = 12.dp),
        )
    }
    Text(
        text = ClientesTextos.corrigirEstaConversa(item.nomeNoWhatsApp),
        style = MaterialTheme.typography.labelMedium,
        color = cores.onSurfaceVariant,
        modifier = Modifier.padding(top = 24.dp, bottom = 8.dp).semantics { heading() },
    )
    OpcaoCorrigir(Icons.Outlined.SwapHoriz, ClientesTextos.OUTRO_CLIENTE, ClientesTextos.OUTRO_CLIENTE_SUB, !ocupado, onOutroCliente)
    if (!item.bloqueada) {
        // A linha começa depois do círculo (como no desenho): 44 do círculo + 16 de vão.
        HorizontalDivider(modifier = Modifier.padding(start = 60.dp), color = cores.surfaceVariant)
        OpcaoCorrigir(Icons.Outlined.LinkOff, ClientesTextos.separarDe(nomeDoCliente), ClientesTextos.SEPARAR_SUB, !ocupado, onSeparar)
    }
    ErroDaFolha(erro)
}

@Composable
private fun OpcaoCorrigir(icone: ImageVector, titulo: String, sub: String, habilitado: Boolean, onClick: () -> Unit) {
    val cores = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(enabled = habilitado, role = Role.Button, onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Círculo bege (o do avatar da lista), não o rosado dos botões: é o do desenho 06b.
        Surface(shape = CircleShape, color = cores.surfaceVariant, modifier = Modifier.size(44.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icone, contentDescription = null, tint = cores.onSurfaceVariant, modifier = Modifier.size(22.dp))
            }
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(text = titulo, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium), color = cores.onSurface)
            Text(text = sub, style = MaterialTheme.typography.bodySmall, color = cores.onSurfaceVariant)
        }
        Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = cores.outline, modifier = Modifier.size(18.dp))
    }
}

/**
 * A lista de clientes cadastrados para escolher (a que o painel antigo abria em outra janela, agora na mesma folha). Uma
 * lista que ROLA (nada de cortar a 40ª pessoa: um salão tem centenas) e Confirmar só liga com alguém escolhido.
 */
@Composable
internal fun EscolherClienteConteudo(
    titulo: String,
    candidatos: List<ClientEntity>,
    escolhido: String?,
    ocupado: Boolean,
    /** O que acontece com os pedidos da conversa se confirmar com o [escolhido]. */
    aviso: String?,
    erro: String?,
    onEscolher: (String) -> Unit,
    onVoltar: () -> Unit,
    onConfirmar: () -> Unit,
    dadosCarregados: Boolean = true,
) {
    val cores = MaterialTheme.colorScheme
    val config = LocalConfiguration.current
    val telaBaixa = config.screenHeightDp < 480
    val botoesLadoALado = telaBaixa && config.screenWidthDp >= 480
    val lista = rememberLazyListState()
    val posicao = remember(candidatos, escolhido) { candidatos.indexOfFirst { it.id == escolhido } }
    val confirmarHabilitado = remember(ocupado, dadosCarregados, escolhido, candidatos) {
        !ocupado && dadosCarregados && escolhido != null && candidatos.any { it.id == escolhido }
    }
    val antesDoAviso = remember(candidatos, posicao) { candidatos.take(posicao + 1) }
    val depoisDoAviso = remember(candidatos, posicao) { candidatos.drop(posicao + 1) }
    val letraGrande = LocalDensity.current.fontScale >= 1.5f
    // O aviso rola junto da lista, logo abaixo do escolhido: em tela baixa ou com letra grande ele não empurra o Confirmar para fora.
    LaunchedEffect(aviso, escolhido) {
        if (aviso != null && posicao >= 0) lista.scrollToItem(posicao + (if (telaBaixa) 1 else 0) + (if (telaBaixa || letraGrande) 1 else 0))
    }
    Column(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 24.dp, end = 24.dp, bottom = if (telaBaixa) 12.dp else 24.dp),
    ) {
        CabecalhoComVoltar(titulo, ocupado, onVoltar)
        if (!telaBaixa) {
            Text(
                text = ClientesTextos.ESCOLHER_CLIENTE_TEXTO,
                style = MaterialTheme.typography.bodyMedium,
                color = cores.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp, bottom = 8.dp),
            )
        }
        // weight(1f, fill = false) cede altura para Confirmar/Voltar em tela baixa; heightIn segura o teto em pé.
        LazyColumn(state = lista, modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 320.dp)) {
            if (telaBaixa) {
                // Em tela baixa o texto rola junto da lista para não tomar a altura dos clientes e botões.
                item(key = "__escolher_intro__") {
                    Text(
                        text = ClientesTextos.ESCOLHER_CLIENTE_TEXTO,
                        style = MaterialTheme.typography.bodyMedium,
                        color = cores.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
                    )
                }
            }
            val linha: @Composable (ClientEntity) -> Unit = { cliente ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .selectable(
                            selected = escolhido == cliente.id,
                            enabled = !ocupado && dadosCarregados,
                            role = Role.RadioButton,
                        ) { onEscolher(cliente.id) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = escolhido == cliente.id, onClick = null, enabled = !ocupado && dadosCarregados)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(text = cliente.name, style = MaterialTheme.typography.bodyLarge, color = cores.onSurface)
                        if (cliente.phone.isNotBlank()) {
                            Text(text = formatPhone(cliente.phone), style = MaterialTheme.typography.bodySmall, color = cores.onSurfaceVariant)
                        }
                    }
                }
            }
            items(antesDoAviso, key = { it.id }) { linha(it) }
            if (aviso != null && posicao >= 0) {
                item(key = "__aviso__") {
                    Text(
                        text = aviso,
                        style = MaterialTheme.typography.bodyMedium,
                        color = cores.onSurface,
                        modifier = Modifier.padding(top = 4.dp, bottom = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
            items(depoisDoAviso, key = { it.id }) { linha(it) }
        }
        ErroDaFolha(erro)
        if (botoesLadoALado) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BotaoVoltarCliente(habilitado = !ocupado, onVoltar = onVoltar, modifier = Modifier.weight(1f))
                BotaoConfirmarCliente(
                    habilitado = confirmarHabilitado,
                    onConfirmar = onConfirmar,
                    modifier = Modifier.weight(1f),
                )
            }
        } else {
            Spacer(Modifier.height(12.dp))
            BotaoConfirmarCliente(
                habilitado = confirmarHabilitado,
                onConfirmar = onConfirmar,
                modifier = Modifier.fillMaxWidth(),
            )
            BotaoVoltarCliente(
                habilitado = !ocupado,
                onVoltar = onVoltar,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun BotaoConfirmarCliente(
    habilitado: Boolean,
    onConfirmar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cores = MaterialTheme.colorScheme
    Surface(
        onClick = onConfirmar,
        enabled = habilitado,
        modifier = modifier.heightIn(min = 56.dp),
        shape = RoundedCornerShape(16.dp),
        color = cores.primary,
        contentColor = cores.onPrimary,
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.heightIn(min = 56.dp).padding(horizontal = 16.dp)) {
            Text(text = ClientesTextos.CONFIRMAR, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun BotaoVoltarCliente(
    habilitado: Boolean,
    onVoltar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TextButton(
        onClick = onVoltar,
        enabled = habilitado,
        modifier = modifier.heightIn(min = 48.dp),
    ) {
        Text(ClientesTextos.VOLTAR, style = MaterialTheme.typography.labelLarge)
    }
}

/** O erro de uma ação, no pé da folha (as ações da folha mostram o motivo aqui em vez de sumir). */
@Composable
internal fun ErroDaFolha(erro: String?) {
    if (erro.isNullOrBlank()) return
    Text(
        text = erro,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.padding(top = 12.dp).semantics { liveRegion = LiveRegionMode.Assertive },
    )
}
