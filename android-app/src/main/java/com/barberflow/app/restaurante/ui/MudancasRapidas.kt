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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.GrupoDePreco
import com.barberflow.app.cardapio.LinhaDaFicha
import com.barberflow.app.cardapio.LinhaDaOpcao
import com.barberflow.app.cardapio.PassoDaFicha
import com.barberflow.app.cardapio.ResultadoDaFicha
import com.barberflow.app.cardapio.TipoEtapa
import com.barberflow.app.cardapio.VIRADA_MINUTO
import com.barberflow.app.cardapio.aplicarPrecos
import com.barberflow.app.cardapio.oQueAcabaNoItem
import com.barberflow.app.cardapio.opcaoSemPreco
import com.barberflow.app.cardapio.precosDoItem
import com.barberflow.app.ui.AoLadoOuEmbaixo
import java.time.LocalDate
import java.util.Locale

private val LOCALE_PT_BR_RAPIDO: Locale = Locale.forLanguageTag("pt-BR")
private val FormaCartaoRapido = RoundedCornerShape(16.dp)
private val FormaBotaoAcaoRapido = RoundedCornerShape(12.dp)
private const val ESCALA_EMPILHAR_RAPIDO = 1.3f
private const val AVISO_SEM_PRECO = "Sem preço: o cliente não vê. Escreva 0 se não cobra a mais."

private val MapaAlteracoesPrecoSaver: Saver<Map<String, Long?>, Any> = listSaver<Map<String, Long?>, String>(
    save = { mapa ->
        buildList(mapa.size * 2) {
            for ((chave, valor) in mapa) {
                add(chave)
                add(valor?.toString().orEmpty())
            }
        }
    },
    restore = { lista ->
        val mapa = LinkedHashMap<String, Long?>(lista.size / 2)
        var i = 0
        while (i + 1 < lista.size) {
            val chave = lista[i]
            val bruto = lista[i + 1]
            mapa[chave] = if (bruto.isEmpty()) null else bruto.toLongOrNull()
            i += 2
        }
        mapa
    },
)

private val FaltaPrecoSaver: Saver<ResultadoDaFicha.Falta?, Any> = listSaver<ResultadoDaFicha.Falta?, String>(
    save = { falta ->
        if (falta == null) {
            emptyList()
        } else {
            listOf(falta.chave, falta.tamanhoId.orEmpty(), falta.noNome.toString(), falta.mensagem)
        }
    },
    restore = { lista ->
        if (lista.size < 4) {
            null
        } else {
            ResultadoDaFicha.Falta(
                chave = lista[0],
                tamanhoId = lista[1].ifEmpty { null },
                noNome = lista[2].toBoolean(),
                mensagem = lista[3],
            )
        }
    },
)

private fun chaveAlteracao(grupoIdx: Int, linhaChave: String, tamanhoChave: String): String =
    "$grupoIdx\u0000$linhaChave\u0000$tamanhoChave"

@Composable
internal fun MudarPreco(
    cardapio: CardapioDaCasa,
    itemId: String,
    ocupado: Boolean,
    onSalvar: (List<GrupoDePreco>) -> Unit,
    onVoltar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cores = MaterialTheme.colorScheme
    val item = remember(cardapio.itens, itemId) { cardapio.itens.firstOrNull { it.id == itemId } }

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
            modifier = modifier
                .fillMaxSize()
                .background(cores.background),
        )
        return
    }

    val gruposBase = remember(cardapio, itemId) { precosDoItem(cardapio, itemId) }
    val nomesDeTamanho = remember(cardapio.etapas, cardapio.opcoes, cardapio.lista, itemId) {
        val listaPorId = cardapio.lista.associateBy { it.id }
        val etapasTam = cardapio.etapas
            .filter { it.itemId == itemId && it.tipo == TipoEtapa.TAMANHO }
            .mapTo(HashSet()) { it.id }
        cardapio.opcoes
            .filter { it.etapaId in etapasTam }
            .mapNotNull { op -> listaPorId[op.opcaoDaCasaId]?.nome?.trim()?.let { op.id to it } }
            .toMap()
    }

    var alteracoes by rememberSaveable(itemId, stateSaver = MapaAlteracoesPrecoSaver) {
        mutableStateOf(emptyMap())
    }
    var falta by rememberSaveable(itemId, stateSaver = FaltaPrecoSaver) {
        mutableStateOf(null)
    }
    var confirmarSaida by rememberSaveable(itemId) { mutableStateOf(false) }
    var enviandoSalvar by remember { mutableStateOf(false) }

    LaunchedEffect(enviandoSalvar, ocupado) {
        if (enviandoSalvar && !ocupado) enviandoSalvar = false
    }

    val gruposAtuais = remember(gruposBase, alteracoes) {
        gruposBase.mapIndexed { grupoIdx, grupo ->
            grupo.copy(
                linhas = grupo.linhas.map { linha ->
                    val precosBase = linha.precos.ifEmpty { mapOf("" to null) }
                    val novos = LinkedHashMap<String, Long?>(precosBase.size)
                    for ((tam, original) in precosBase) {
                        val k = chaveAlteracao(grupoIdx, linha.chave, tam)
                        novos[tam] = if (k in alteracoes) alteracoes[k] else original
                    }
                    linha.copy(precos = novos)
                },
            )
        }
    }

    val mudou = remember(gruposAtuais, gruposBase) { gruposAtuais != gruposBase }
    val empilhar = LocalDensity.current.fontScale >= ESCALA_EMPILHAR_RAPIDO

    fun tentarVoltar() {
        if (ocupado) return
        if (mudou) confirmarSaida = true else onVoltar()
    }

    fun tentarSalvar() {
        if (ocupado || enviandoSalvar) return
        when (val resultado = aplicarPrecos(cardapio, itemId, gruposAtuais)) {
            is ResultadoDaFicha.Pronto -> {
                falta = null
                enviandoSalvar = true
                onSalvar(gruposAtuais)
            }
            is ResultadoDaFicha.Falta -> {
                falta = resultado
            }
        }
    }

    val faltaAtual = falta
    val faltaEmCampo = remember(faltaAtual, gruposAtuais) {
        if (faltaAtual == null) {
            false
        } else {
            val tamAlvo = faltaAtual.tamanhoId.orEmpty()
            gruposAtuais.any { g ->
                g.linhas.any { l -> l.chave == faltaAtual.chave && tamAlvo in l.precos }
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        TelaDeCadastro(
            titulo = tituloPrecoDoProduto(item.nome),
            onVoltar = ::tentarVoltar,
            botao = "Salvar",
            ocupado = ocupado,
            onBotao = ::tentarSalvar,
        ) {
            BackHandler(enabled = true) { tentarVoltar() }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                if (faltaAtual != null && !faltaEmCampo) {
                    Text(
                        text = faltaAtual.mensagem,
                        style = MaterialTheme.typography.bodyMedium,
                        color = cores.error,
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { liveRegion = LiveRegionMode.Assertive },
                    )
                }

                gruposAtuais.forEachIndexed { grupoIdx, grupo ->
                    BlocoGrupoDePreco(
                        cardapio = cardapio,
                        itemId = itemId,
                        grupoIdx = grupoIdx,
                        grupo = grupo,
                        nomesDeTamanho = nomesDeTamanho,
                        falta = faltaAtual,
                        habilitado = !ocupado,
                        empilhar = empilhar,
                        onMudarPreco = { linhaChave, tamanhoChave, cents ->
                            if (ocupado) return@BlocoGrupoDePreco
                            falta = null
                            alteracoes = alteracoes + (chaveAlteracao(grupoIdx, linhaChave, tamanhoChave) to cents)
                        },
                    )
                }
            }
        }
    }

    if (confirmarSaida) {
        DialogoSairSemSalvarRapido(
            onContinuar = { confirmarSaida = false },
            onSair = {
                if (!confirmarSaida || ocupado) return@DialogoSairSemSalvarRapido
                confirmarSaida = false
                onVoltar()
            },
        )
    }
}

@Composable
private fun BlocoGrupoDePreco(
    cardapio: CardapioDaCasa,
    itemId: String,
    grupoIdx: Int,
    grupo: GrupoDePreco,
    nomesDeTamanho: Map<String, String>,
    falta: ResultadoDaFicha.Falta?,
    habilitado: Boolean,
    empilhar: Boolean,
    onMudarPreco: (linhaChave: String, tamanhoChave: String, cents: Long?) -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    val passo = grupo.passo
    val naoPago = passo is PassoDaFicha.Opcoes && !passo.pago
    val dicaPadrao = when (passo) {
        is PassoDaFicha.Opcoes -> if (passo.pago) "ex.: 4,00" else "ex.: 0,00"
        else -> "ex.: 22,00"
    }
    val campoUnicoDoItem = passo == null && grupo.linhas.size == 1 && grupo.titulo.isNullOrBlank()

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val titulo = grupo.titulo?.trim().orEmpty()
        if (titulo.isNotEmpty()) {
            Text(
                text = titulo,
                style = MaterialTheme.typography.titleLarge,
                color = cores.onSurface,
                modifier = Modifier.semantics { heading() },
            )
        }

        for (linha in grupo.linhas) {
            val entradas = linha.precos.entries.toList()
            val soPrecoUnico = entradas.size == 1 && entradas[0].key.isEmpty()
            if (soPrecoUnico) {
                val cents = entradas[0].value
                val erro = falta?.takeIf { it.chave == linha.chave && it.tamanhoId.isNullOrEmpty() }?.mensagem
                val aviso = if (naoPago && cents == null && linha.opcaoId?.let { opcaoSemPreco(cardapio, it) } == true) AVISO_SEM_PRECO else null
                val rotulo = if (campoUnicoDoItem) "Preço" else linha.nome.trim().ifEmpty { "Preço" }
                CampoDePreco(
                    chave = "preco-$itemId-$grupoIdx-${linha.chave}",
                    rotulo = rotulo,
                    valorCents = cents,
                    onCentavosChange = { onMudarPreco(linha.chave, "", it) },
                    habilitado = habilitado,
                    modifier = Modifier.fillMaxWidth(),
                    dica = dicaPadrao,
                    erro = erro,
                    aviso = aviso,
                )
            } else {
                CartaoPrecosPorTamanho(
                    cardapio = cardapio,
                    itemId = itemId,
                    grupoIdx = grupoIdx,
                    linha = linha,
                    nomesDeTamanho = nomesDeTamanho,
                    naoPago = naoPago,
                    dica = dicaPadrao,
                    falta = falta,
                    habilitado = habilitado,
                    empilhar = empilhar,
                    onMudarPreco = { tamChave, cents -> onMudarPreco(linha.chave, tamChave, cents) },
                )
            }
        }
    }
}

@Composable
private fun CartaoPrecosPorTamanho(
    cardapio: CardapioDaCasa,
    itemId: String,
    grupoIdx: Int,
    linha: LinhaDaFicha,
    nomesDeTamanho: Map<String, String>,
    naoPago: Boolean,
    dica: String,
    falta: ResultadoDaFicha.Falta?,
    habilitado: Boolean,
    empilhar: Boolean,
    onMudarPreco: (tamanhoChave: String, cents: Long?) -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    val nomeLinha = linha.nome.trim()
    val entradas = linha.precos.entries.map { (tamId, cents) ->
        Triple(tamId, if (tamId.isEmpty()) "Preço" else nomesDeTamanho[tamId] ?: tamId, cents)
    }
    val umPorLinha = empilhar || entradas.size == 1 || entradas.any { it.second.length > 10 }

    Surface(
        shape = FormaCartaoRapido,
        color = cores.surface,
        border = BorderStroke(1.dp, cores.outlineVariant),
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (nomeLinha.isNotEmpty()) {
                Text(
                    text = nomeLinha,
                    style = MaterialTheme.typography.titleMedium,
                    color = cores.onSurface,
                )
            }
            if (umPorLinha) {
                for ((tamId, nomeTam, cents) in entradas) {
                    val erro = falta?.takeIf { it.chave == linha.chave && it.tamanhoId.orEmpty() == tamId }?.mensagem
                    val aviso = if (naoPago && cents == null && linha.opcaoId?.let { opcaoSemPreco(cardapio, it, tamId) } == true) AVISO_SEM_PRECO else null
                    CampoDePreco(
                        chave = "preco-$itemId-$grupoIdx-${linha.chave}-$tamId",
                        rotulo = nomeTam,
                        valorCents = cents,
                        onCentavosChange = { onMudarPreco(tamId, it) },
                        habilitado = habilitado,
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { contentDescription = "$nomeLinha, $nomeTam" },
                        dica = dica,
                        erro = erro,
                        aviso = aviso,
                    )
                }
            } else {
                for (par in entradas.chunked(2)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        for ((tamId, nomeTam, cents) in par) {
                            val erro = falta?.takeIf { it.chave == linha.chave && it.tamanhoId.orEmpty() == tamId }?.mensagem
                            val aviso = if (naoPago && cents == null && linha.opcaoId?.let { opcaoSemPreco(cardapio, it, tamId) } == true) AVISO_SEM_PRECO else null
                            CampoDePreco(
                                chave = "preco-$itemId-$grupoIdx-${linha.chave}-$tamId",
                                rotulo = nomeTam,
                                valorCents = cents,
                                onCentavosChange = { onMudarPreco(tamId, it) },
                                habilitado = habilitado,
                                modifier = Modifier
                                    .weight(1f)
                                    .semantics { contentDescription = "$nomeLinha, $nomeTam" },
                                dica = dica,
                                erro = erro,
                                aviso = aviso,
                            )
                        }
                        if (par.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
internal fun OQueAcabou(
    cardapio: CardapioDaCasa,
    itemId: String,
    dia: LocalDate,
    ocupado: Boolean,
    onOpcao: (opcaoDaCasaId: String, acabou: Boolean) -> Unit,
    onTudo: () -> Unit,
    onPronto: () -> Unit,
    modifier: Modifier = Modifier,
    voltaHoje: Boolean = false,
) {
    val cores = MaterialTheme.colorScheme
    val item = remember(cardapio.itens, itemId) { cardapio.itens.firstOrNull { it.id == itemId } }

    var voltouPorAusencia by rememberSaveable(itemId) { mutableStateOf(false) }
    val onProntoAtual by rememberUpdatedState(onPronto)
    LaunchedEffect(item == null, itemId) {
        if (item == null && !voltouPorAusencia) {
            voltouPorAusencia = true
            onProntoAtual()
        }
    }
    if (item == null) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(cores.background),
        )
        return
    }

    val opcoes = remember(cardapio, itemId, dia) { oQueAcabaNoItem(cardapio, itemId, dia) }
    val listaPorId = remember(cardapio.lista) { cardapio.lista.associateBy { it.id } }
    val itemAcabou = remember(item.acabou, dia) { item.acabou?.takeIf { it.valeEm(dia) } }
    val avisoVirada = remember(voltaHoje) { "${if (voltaHoje) "Hoje" else "Amanhã"} às ${horaDaVirada()} tudo volta a vender sozinho." }

    fun fechar() {
        if (!ocupado) onPronto()
    }

    Box(modifier = modifier.fillMaxSize()) {
        TelaDeCadastro(
            titulo = "O que acabou hoje?",
            onVoltar = ::fechar,
            botao = "Pronto",
            ocupado = ocupado,
            onBotao = ::fechar,
        ) {
            BackHandler(enabled = true) { fechar() }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = avisoVirada,
                    style = MaterialTheme.typography.bodyMedium,
                    color = cores.onSurfaceVariant,
                )

                for (linha in opcoes) {
                    val acabou = listaPorId[linha.opcaoDaCasaId]?.acabou?.takeIf { it.valeEm(dia) }
                    val estaAcabado = !linha.ligado || acabou != null
                    val textoAcabou = when {
                        !estaAcabado -> null
                        acabou != null && acabou.soNoDia == null -> "Acabou até você voltar"
                        else -> "Acabou hoje"
                    }
                    CartaoOpcaoAcabou(
                        linha = linha,
                        estaAcabado = estaAcabado,
                        textoAcabou = textoAcabou,
                        habilitado = !ocupado,
                        onAlternar = {
                            if (!ocupado) onOpcao(linha.opcaoDaCasaId, !estaAcabado)
                        },
                    )
                }

                if (itemAcabou != null) {
                    val statusItem = if (itemAcabou.soNoDia == null) "Acabou até você voltar" else "Acabou hoje"
                    Text(
                        text = "${item.nome.trim()}: $statusItem",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = cores.error,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }

                OutlinedButton(
                    onClick = { if (!ocupado) onTudo() },
                    enabled = !ocupado,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, if (!ocupado) cores.error else cores.outlineVariant),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = cores.error,
                        disabledContentColor = cores.onSurfaceVariant,
                    ),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                        .heightIn(min = 48.dp),
                ) {
                    Text(
                        text = textoAcabouTudo(item.nome),
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun CartaoOpcaoAcabou(
    linha: LinhaDaOpcao,
    estaAcabado: Boolean,
    textoAcabou: String?,
    habilitado: Boolean,
    onAlternar: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    val nome = linha.nome.trim()
    val rotuloBotao = if (estaAcabado) "Voltou" else "Acabou"
    val descricaoBotao = if (estaAcabado) "Voltou $nome" else "Acabou $nome"

    Surface(
        shape = FormaCartaoRapido,
        color = cores.surface,
        border = BorderStroke(1.dp, cores.outlineVariant),
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        AoLadoOuEmbaixo(
            principal = {
                Column(
                    modifier = Modifier.padding(end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = nome,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (estaAcabado) cores.onSurfaceVariant else cores.onSurface,
                    )
                    when {
                        textoAcabou != null -> {
                            Text(
                                text = textoAcabou,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = cores.error,
                            )
                        }
                        linha.alerta != null -> {
                            Text(
                                text = linha.alerta.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = cores.onSurfaceVariant,
                            )
                        }
                        linha.detalhe.isNotEmpty() -> {
                            Text(
                                text = linha.detalhe,
                                style = MaterialTheme.typography.bodySmall,
                                color = cores.onSurfaceVariant,
                            )
                        }
                    }
                }
            },
            lateral = {
                OutlinedButton(
                    onClick = onAlternar,
                    enabled = habilitado,
                    shape = FormaBotaoAcaoRapido,
                    border = BorderStroke(
                        width = 1.dp,
                        color = when {
                            !habilitado -> cores.outlineVariant
                            estaAcabado -> cores.primary
                            else -> cores.outline
                        },
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (estaAcabado && habilitado) cores.primaryContainer else cores.surface,
                        contentColor = if (estaAcabado) cores.onPrimaryContainer else cores.onSurface,
                        disabledContentColor = cores.onSurfaceVariant,
                    ),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .semantics { contentDescription = descricaoBotao },
                ) {
                    Text(
                        text = rotuloBotao,
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.Center,
                    )
                }
            },
            vaoEmbaixo = 10.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        )
    }
}

@Composable
private fun DialogoSairSemSalvarRapido(
    onContinuar: () -> Unit,
    onSair: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    DialogoBase(onDismissRequest = onContinuar) {
        Text(
            text = "Sair sem salvar?",
            style = MaterialTheme.typography.titleLarge,
            color = cores.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = "As mudanças ainda não foram salvas.",
            style = MaterialTheme.typography.bodyMedium,
            color = cores.onSurfaceVariant,
        )
        Button(
            onClick = onContinuar,
            shape = MaterialTheme.shapes.medium,
            colors = ButtonDefaults.buttonColors(
                containerColor = cores.primary,
                contentColor = cores.onPrimary,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
        ) {
            Text("Continuar editando", style = MaterialTheme.typography.titleMedium)
        }
        OutlinedButton(
            onClick = onSair,
            shape = MaterialTheme.shapes.medium,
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

private fun horaDaVirada(): String {
    val horas = VIRADA_MINUTO / 60
    val minutos = VIRADA_MINUTO % 60
    return if (minutos == 0) "${horas}h" else "${horas}h${minutos.toString().padStart(2, '0')}"
}

private enum class GeneroProduto { FEMININO, MASCULINO, FEMININO_PLURAL, MASCULINO_PLURAL }

private fun generoDoProduto(nomeMin: String): GeneroProduto {
    val primeira = nomeMin.substringBefore(' ').substringBefore('-')
    return when {
        primeira == "x" -> GeneroProduto.MASCULINO
        primeira.endsWith("as") && primeira.length > 2 -> GeneroProduto.FEMININO_PLURAL
        primeira.endsWith("ções") -> GeneroProduto.FEMININO_PLURAL
        primeira.endsWith("os") && primeira.length > 2 -> GeneroProduto.MASCULINO_PLURAL
        primeira.endsWith("a") || primeira.endsWith("ção") || primeira in setOf("carne", "couve", "maionese", "omelete") ->
            GeneroProduto.FEMININO
        else -> GeneroProduto.MASCULINO
    }
}

private fun tituloPrecoDoProduto(nome: String): String {
    val min = nome.trim().lowercase(LOCALE_PT_BR_RAPIDO)
    if (min.isEmpty()) return "Preço"
    val preposicao = when (generoDoProduto(min)) {
        GeneroProduto.FEMININO -> "da"
        GeneroProduto.MASCULINO -> "do"
        GeneroProduto.FEMININO_PLURAL -> "das"
        GeneroProduto.MASCULINO_PLURAL -> "dos"
    }
    return "Preço $preposicao $min"
}

private fun textoAcabouTudo(nome: String): String {
    val min = nome.trim().lowercase(LOCALE_PT_BR_RAPIDO)
    if (min.isEmpty()) return "Acabou tudo"
    return when (generoDoProduto(min)) {
        GeneroProduto.FEMININO -> "Acabou a $min toda"
        GeneroProduto.MASCULINO -> "Acabou o $min todo"
        GeneroProduto.FEMININO_PLURAL, GeneroProduto.MASCULINO_PLURAL -> "Acabou $min"
    }
}
