package com.barberflow.app.restaurante.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.FormaDoQuadro
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.Quadro
import com.barberflow.app.cardapio.comNome
import com.barberflow.app.cardapio.comPreco
import com.barberflow.app.messaging.safeTake
import com.barberflow.app.ui.AoLadoOuEmbaixo

private const val MAX_NOME_SIMPLES = 80
private const val MAX_DESCRICAO_SIMPLES = 240
private const val MAX_ITEM_COMBO = 60

private val FormaCartaoSimples = RoundedCornerShape(16.dp)
private val FormaAvisoDestino = RoundedCornerShape(12.dp)
private val NomesPadraoVazios = setOf("Novo item", "Novo lanche", "Novo produto")

private data class LinhaCombo(val id: Int, val texto: String)

private data class RemovidoCombo(val indice: Int, val id: Int, val texto: String)

private val LinhasComboSaver: Saver<List<LinhaCombo>, Any> = listSaver(
    save = { lista -> lista.flatMap { listOf(it.id.toString(), it.texto) } },
    restore = { flat ->
        flat.chunked(2).mapNotNull { par ->
            val id = par.getOrNull(0)?.toIntOrNull()
            val texto = par.getOrNull(1)
            if (id != null && texto != null) LinhaCombo(id, texto) else null
        }
    },
)

private val RemovidoComboSaver: Saver<RemovidoCombo?, Any> = listSaver(
    save = { r -> if (r == null) emptyList() else listOf(r.indice.toString(), r.id.toString(), r.texto) },
    restore = { lista ->
        if (lista.size < 3) {
            null
        } else {
            val indice = lista[0].toIntOrNull()
            val id = lista[1].toIntOrNull()
            if (indice != null && id != null) RemovidoCombo(indice, id, lista[2]) else null
        }
    },
)

@Composable
internal fun CadastroSimples(
    rascunho: CardapioDaCasa,
    itemId: String,
    quadro: Quadro,
    vaiPara: String?,
    ocupado: Boolean,
    onMudar: (CardapioDaCasa) -> Unit,
    onSalvar: () -> Unit,
    onVoltar: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    val item = remember(rascunho.itens, itemId) { rascunho.itens.firstOrNull { it.id == itemId } }

    var voltouPorAusencia by rememberSaveable(itemId) { mutableStateOf(false) }
    val onVoltarAtual by rememberUpdatedState(onVoltar)
    LaunchedEffect(item == null, itemId) {
        if (item == null && !voltouPorAusencia) {
            voltouPorAusencia = true
            onVoltarAtual()
        }
    }
    if (item == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(cores.background),
        )
        return
    }

    val eBebida = quadro == Quadro.BEBIDA || quadro.forma == FormaDoQuadro.BEBIDA
    val eCombo = quadro == Quadro.COMBO || quadro.forma == FormaDoQuadro.COMBO

    var nome by rememberSaveable(itemId) {
        mutableStateOf(if (item.nome.trim() in NomesPadraoVazios) "" else item.nome)
    }
    var descricao by rememberSaveable(itemId) { mutableStateOf(item.descricao) }
    var linhasCombo by rememberSaveable(itemId, stateSaver = LinhasComboSaver) {
        mutableStateOf(linhasIniciaisDoCombo(item.descricao))
    }
    var proximoIdLinha by rememberSaveable(itemId) {
        mutableIntStateOf((linhasCombo.maxOfOrNull { it.id } ?: 0) + 1)
    }
    var removidoCombo by rememberSaveable(itemId, stateSaver = RemovidoComboSaver) {
        mutableStateOf<RemovidoCombo?>(null)
    }

    var erroNome by rememberSaveable(itemId) { mutableStateOf<String?>(null) }
    var erroPreco by rememberSaveable(itemId) { mutableStateOf<String?>(null) }
    var mudouAlgo by rememberSaveable(itemId) { mutableStateOf(false) }
    var confirmarSaida by rememberSaveable(itemId) { mutableStateOf(false) }
    var enviandoSalvar by remember { mutableStateOf(false) }

    LaunchedEffect(enviandoSalvar, ocupado) {
        if (enviandoSalvar && !ocupado) enviandoSalvar = false
    }

    fun atualizarItem(transformar: (Item) -> Item) {
        if (ocupado) return
        mudouAlgo = true
        onMudar(
            rascunho.copy(
                itens = rascunho.itens.map { atual -> if (atual.id == itemId) transformar(atual) else atual },
            ),
        )
    }

    fun atualizarCombo(novasLinhas: List<LinhaCombo>) {
        linhasCombo = novasLinhas
        val preenchidos = novasLinhas.map { it.texto.trim() }.filter { it.isNotEmpty() }
        val desc = safeTake(juntarEmLista(preenchidos), MAX_DESCRICAO_SIMPLES)
        atualizarItem { it.copy(descricao = desc) }
    }

    fun tentarVoltar() {
        if (ocupado) return
        if (mudouAlgo) {
            confirmarSaida = true
        } else {
            onVoltar()
        }
    }

    fun tentarSalvar() {
        if (ocupado || enviandoSalvar) return
        val nomeLimpo = nome.trim()
        val cents = item.precoCents
        var valido = true
        if (nomeLimpo.isEmpty()) {
            erroNome = "Escreva o nome."
            valido = false
        }
        if (cents == null || cents <= 0L) {
            erroPreco = "Escreva o preço."
            valido = false
        }
        if (!valido) return
        if (item.nome != nomeLimpo) {
            atualizarItem { it.comNome(nomeLimpo) }
        }
        enviandoSalvar = true
        onSalvar()
    }

    val empilhar = LocalDensity.current.fontScale > 1.5f

    TelaDeCadastro(
        titulo = tituloDoQuadro(quadro),
        onVoltar = ::tentarVoltar,
        botao = "Salvar",
        ocupado = ocupado,
        onBotao = ::tentarSalvar,
    ) {
        if (eBebida && !vaiPara.isNullOrBlank()) {
            Surface(
                shape = FormaAvisoDestino,
                color = cores.primaryContainer,
                shadowElevation = 0.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Vai entrar no cardápio ${vaiPara.trim()}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = cores.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        }

        CampoDeTexto(
            rotulo = "Nome",
            valor = nome,
            onMudar = { novo ->
                nome = novo
                erroNome = null
                atualizarItem { it.comNome(novo.trim()) }
            },
            habilitado = !ocupado,
            erro = erroNome,
            maximo = MAX_NOME_SIMPLES,
        )

        CampoDePreco(
            chave = "simples-preco-$itemId",
            rotulo = "Preço",
            valorCents = item.precoCents,
            onCentavosChange = { cents ->
                erroPreco = null
                if (!ocupado) {
                    mudouAlgo = true
                    onMudar(rascunho.comPreco(itemId, null, null, cents))
                }
            },
            habilitado = !ocupado,
            dica = "ex.: 32,00",
            erro = erroPreco,
        )

        if (!eBebida && !eCombo) {
            CampoDeTexto(
                rotulo = "O que vem nele (se quiser)",
                valor = descricao,
                onMudar = { novo ->
                    descricao = novo
                    atualizarItem { it.copy(descricao = novo.trim()) }
                },
                habilitado = !ocupado,
                maximo = MAX_DESCRICAO_SIMPLES,
                linhas = 2,
            )
        }

        if (eBebida) {
            CartaoChaveAlcool(
                ligado = item.alcool,
                habilitado = !ocupado,
                onAlternar = { ligado -> atualizarItem { it.copy(alcool = ligado) } },
            )
        }

        if (eCombo) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "O que vem no combo",
                    style = MaterialTheme.typography.titleMedium,
                    color = cores.onSurface,
                    modifier = Modifier.semantics { heading() },
                )

                linhasCombo.forEachIndexed { indice, linha ->
                    key(linha.id) {
                        val rotuloLinha = "Item ${indice + 1}"
                        val campoLinha: @Composable (Modifier) -> Unit = { mod ->
                            CampoDeTexto(
                                rotulo = rotuloLinha,
                                valor = linha.texto,
                                onMudar = { novo ->
                                    val atualizadas = linhasCombo.mapIndexed { i, atual ->
                                        if (i == indice) atual.copy(texto = novo) else atual
                                    }
                                    atualizarCombo(atualizadas)
                                },
                                habilitado = !ocupado,
                                dica = dicaDaLinhaDoCombo(indice),
                                maximo = MAX_ITEM_COMBO,
                                modifier = mod,
                            )
                        }
                        val tirarLinha: @Composable () -> Unit = {
                            BotaoTirar(
                                nome = linha.texto.trim().ifEmpty { rotuloLinha },
                                habilitado = !ocupado,
                                onClick = {
                                    if (ocupado) return@BotaoTirar
                                    val tirada = linhasCombo.getOrNull(indice) ?: return@BotaoTirar
                                    val restantes = linhasCombo.filterIndexed { i, _ -> i != indice }
                                    if (tirada.texto.isNotBlank()) {
                                        removidoCombo = RemovidoCombo(indice, tirada.id, tirada.texto)
                                    }
                                    atualizarCombo(restantes)
                                },
                            )
                        }
                        if (empilhar) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                campoLinha(Modifier.fillMaxWidth())
                                tirarLinha()
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                campoLinha(Modifier.weight(1f))
                                tirarLinha()
                            }
                        }
                    }
                }

                removidoCombo?.let { tirado ->
                    FaixaDesfazer(
                        nome = tirado.texto,
                        onDesfazer = {
                            if (ocupado) return@FaixaDesfazer
                            val pos = tirado.indice.coerceIn(0, linhasCombo.size)
                            val restauradas = linhasCombo.toMutableList().apply {
                                add(pos, LinhaCombo(tirado.id, tirado.texto))
                            }
                            removidoCombo = null
                            atualizarCombo(restauradas)
                        },
                    )
                }

                OutlinedButton(
                    onClick = {
                        if (ocupado) return@OutlinedButton
                        val id = proximoIdLinha++
                        linhasCombo = linhasCombo + LinhaCombo(id, "")
                    },
                    enabled = !ocupado,
                    shape = FormaCartaoSimples,
                    border = BorderStroke(1.dp, if (!ocupado) cores.outline else cores.outlineVariant),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = cores.onSurface,
                        disabledContentColor = cores.onSurfaceVariant,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text(
                        text = "+ Outra coisa",
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }

    if (confirmarSaida) {
        DialogoBase(onDismissRequest = { confirmarSaida = false }) {
            Text(
                text = "Sair sem salvar?",
                style = MaterialTheme.typography.titleLarge,
                color = cores.onSurface,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = "O que você escreveu ainda não foi salvo.",
                style = MaterialTheme.typography.bodyMedium,
                color = cores.onSurfaceVariant,
            )
            Button(
                onClick = { confirmarSaida = false },
                shape = FormaCartaoSimples,
                colors = ButtonDefaults.buttonColors(
                    containerColor = cores.primary,
                    contentColor = cores.onPrimary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text("Continuar", style = MaterialTheme.typography.titleMedium)
            }
            OutlinedButton(
                onClick = {
                    if (!confirmarSaida) return@OutlinedButton
                    confirmarSaida = false
                    onVoltar()
                },
                shape = FormaCartaoSimples,
                border = BorderStroke(1.dp, cores.outlineVariant),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = cores.error),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text("Sair", style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun CartaoChaveAlcool(
    ligado: Boolean,
    habilitado: Boolean,
    onAlternar: (Boolean) -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    Surface(
        shape = FormaCartaoSimples,
        color = cores.surface,
        border = BorderStroke(1.dp, cores.outlineVariant),
        shadowElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(FormaCartaoSimples)
            .toggleable(
                value = ligado,
                enabled = habilitado,
                role = Role.Switch,
                onValueChange = onAlternar,
            ),
    ) {
        AoLadoOuEmbaixo(
            principal = {
                Column(
                    modifier = Modifier.padding(end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "É bebida alcoólica",
                        style = MaterialTheme.typography.titleMedium,
                        color = if (habilitado) cores.onSurface else cores.onSurfaceVariant,
                    )
                    Text(
                        text = "O robô confirma se o cliente tem 18 anos",
                        style = MaterialTheme.typography.bodyMedium,
                        color = cores.onSurfaceVariant,
                    )
                }
            },
            lateral = {
                Switch(
                    checked = ligado,
                    onCheckedChange = null,
                    enabled = habilitado,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = cores.onPrimary,
                        checkedTrackColor = cores.primary,
                        checkedBorderColor = cores.primary,
                        uncheckedThumbColor = cores.surface,
                        uncheckedTrackColor = cores.surfaceVariant,
                        uncheckedBorderColor = cores.outline,
                        disabledCheckedThumbColor = cores.onPrimary,
                        disabledCheckedTrackColor = cores.primary.copy(alpha = 0.5f),
                        disabledCheckedBorderColor = cores.primary.copy(alpha = 0.5f),
                        disabledUncheckedThumbColor = cores.surface,
                        disabledUncheckedTrackColor = cores.surfaceVariant,
                        disabledUncheckedBorderColor = cores.outlineVariant,
                    ),
                )
            },
            vaoEmbaixo = 10.dp,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(16.dp),
        )
    }
}

private fun tituloDoQuadro(quadro: Quadro): String = when (quadro) {
    Quadro.PRATO -> "Cadastrar prato"
    Quadro.BEBIDA -> "Cadastrar bebida"
    Quadro.LANCHE -> "Cadastrar lanche"
    Quadro.PORCAO -> "Cadastrar porção"
    Quadro.SOBREMESA -> "Cadastrar sobremesa"
    Quadro.COMBO -> "Cadastrar combo"
    Quadro.SALGADOS -> "Cadastrar salgado"
    else -> "Cadastrar produto"
}

private fun dicaDaLinhaDoCombo(indice: Int): String = when (indice) {
    0 -> "ex.: X-salada"
    1 -> "ex.: Batata frita"
    2 -> "ex.: Refrigerante"
    else -> ""
}

private fun linhasIniciaisDoCombo(descricao: String): List<LinhaCombo> {
    val partes = quebrarListaCombo(descricao)
    if (partes.isEmpty()) return listOf(LinhaCombo(1, ""), LinhaCombo(2, ""))
    return partes.mapIndexed { i, texto -> LinhaCombo(i + 1, texto) }
}

private fun quebrarListaCombo(descricao: String): List<String> {
    val limpa = descricao.trim()
    if (limpa.isEmpty()) return emptyList()
    val porVirgula = limpa.split(", ").map { it.trim() }.filter { it.isNotEmpty() }
    val ultima = porVirgula.last()
    val posE = ultima.lastIndexOf(" e ")
    return if (posE > 0) {
        porVirgula.dropLast(1) + listOf(ultima.substring(0, posE).trim(), ultima.substring(posE + 3).trim()).filter { it.isNotEmpty() }
    } else {
        porVirgula
    }
}

private fun juntarEmLista(nomes: List<String>): String =
    if (nomes.size < 2) nomes.joinToString() else nomes.dropLast(1).joinToString(", ") + " e " + nomes.last()
