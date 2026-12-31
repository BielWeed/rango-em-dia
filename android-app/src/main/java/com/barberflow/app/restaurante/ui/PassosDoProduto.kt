package com.barberflow.app.restaurante.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barberflow.app.adega.ui.rolarAteMostrar
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.Etapa
import com.barberflow.app.cardapio.LinhaDaFicha
import com.barberflow.app.cardapio.MAX_OPCOES
import com.barberflow.app.cardapio.OpcaoDaCasa
import com.barberflow.app.cardapio.OpcaoDaEtapa
import com.barberflow.app.cardapio.PassoDaFicha
import com.barberflow.app.cardapio.QuantasNoTamanho
import com.barberflow.app.cardapio.ResultadoDaFicha
import com.barberflow.app.cardapio.TextoDoPasso
import com.barberflow.app.cardapio.TipoEtapa
import com.barberflow.app.cardapio.aplicarLinhas
import com.barberflow.app.cardapio.comNome
import com.barberflow.app.cardapio.comQuantas
import com.barberflow.app.cardapio.comSaborMaisCaro
import com.barberflow.app.cardapio.comVemTudo
import com.barberflow.app.cardapio.linhasDaFicha
import com.barberflow.app.cardapio.opcaoSemPreco
import com.barberflow.app.cardapio.passosDoItem
import com.barberflow.app.cardapio.quantasDoPasso
import com.barberflow.app.cardapio.textoDoPasso
import com.barberflow.app.messaging.safeTake
import com.barberflow.app.ui.ladosLivres
import java.text.Collator
import java.util.Locale
import kotlin.math.roundToInt

private val MARGEM_LATERAL = 24.dp
private val FORMA_CARTAO = RoundedCornerShape(16.dp)
private const val ESCALA_EMPILHAR = 1.3f
private const val MAX_NOME_ITEM = 80
private const val MAX_NOME_OPCAO = 60
private const val CHAVE_POS_NOME_ITEM = "item-nome"
private const val CHAVE_POS_AVISO_GERAL = "aviso-geral"
private const val AVISO_MEDIA_SABORES =
    "Metade de cada: o robô cobra a média. Uma de R$ 50 com uma de R$ 54 sai R$ 52."
private const val AVISO_MAIS_CARO_SABORES =
    "Metade de cada: o robô cobra o sabor mais caro. Uma de R$ 50 com uma de R$ 54 sai R$ 54."
private const val AVISO_SEM_PRECO = "Sem preço: o cliente não vê. Escreva 0 se não cobra a mais."
private val LOCALE_PT_BR: Locale = Locale.forLanguageTag("pt-BR")
private val NOMES_GENERICOS = setOf("outro", "item", "produto")

private data class LinhaRemovida(val indice: Int, val linha: LinhaDaFicha, val sabores: Int?)

private class RefPosicoes {
    var raiz: LayoutCoordinates? = null
    val alvos = HashMap<String, LayoutCoordinates>()

    fun medir(vararg chaves: String): Pair<Int, Int>? {
        val r = raiz?.takeIf { it.isAttached } ?: return null
        for (chave in chaves) {
            val c = alvos[chave]?.takeIf { it.isAttached && it.size.height > 0 } ?: continue
            return r.localPositionOf(c, Offset.Zero).y.toInt() to c.size.height
        }
        return null
    }
}

private val LinhasDaFichaSaver: Saver<List<LinhaDaFicha>, Any> = listSaver<List<LinhaDaFicha>, String>(
    save = { linhas -> buildList { linhas.forEach { addLinhaNoBundle(this, it) } } },
    restore = { lista ->
        buildList {
            var i = 0
            while (i < lista.size) {
                val (linha, proximo) = lerLinhaDoBundle(lista, i) ?: break
                add(linha)
                i = proximo
            }
        }
    },
)

private val MapaIntSaver: Saver<Map<String, Int>, Any> = listSaver<Map<String, Int>, String>(
    save = { mapa -> mapa.entries.flatMap { (k, v) -> listOf(k, v.toString()) } },
    restore = { lista ->
        LinkedHashMap<String, Int>().apply {
            var i = 0
            while (i + 1 < lista.size) {
                lista[i + 1].toIntOrNull()?.let { put(lista[i], it) }
                i += 2
            }
        }
    },
)

private val ConjuntoStringSaver: Saver<Set<String>, Any> = listSaver<Set<String>, String>(
    save = { it.toList() },
    restore = { it.toSet() },
)

private val LinhaRemovidaSaver: Saver<LinhaRemovida?, Any> = listSaver<LinhaRemovida?, String>(
    save = { removida ->
        if (removida == null) emptyList() else buildList {
            add(removida.indice.toString())
            add(removida.sabores?.toString().orEmpty())
            addLinhaNoBundle(this, removida.linha)
        }
    },
    restore = { lista ->
        if (lista.size < 6) null else {
            val indice = lista[0].toIntOrNull() ?: return@listSaver null
            val sabores = lista[1].toIntOrNull()
            val (linha, _) = lerLinhaDoBundle(lista, 2) ?: return@listSaver null
            LinhaRemovida(indice, linha, sabores)
        }
    },
)

private val FaltaSaver: Saver<ResultadoDaFicha.Falta?, Any> = listSaver<ResultadoDaFicha.Falta?, String>(
    save = { f ->
        if (f == null) emptyList() else listOf(
            f.chave,
            if (f.tamanhoId == null) "0" else "1",
            f.tamanhoId.orEmpty(),
            f.noNome.toString(),
            f.mensagem,
        )
    },
    restore = { l ->
        if (l.size < 5) null else ResultadoDaFicha.Falta(
            chave = l[0],
            tamanhoId = if (l[1] == "1") l[2] else null,
            noNome = l[3].toBoolean(),
            mensagem = l[4],
        )
    },
)

private fun addLinhaNoBundle(destino: MutableList<String>, linha: LinhaDaFicha) {
    destino += linha.chave
    destino += if (linha.opcaoId == null) "0" else "1"
    destino += linha.opcaoId.orEmpty()
    destino += linha.nome
    destino += linha.precos.size.toString()
    for ((k, v) in linha.precos) {
        destino += k
        destino += v?.toString().orEmpty()
    }
}

private fun lerLinhaDoBundle(lista: List<String>, inicio: Int): Pair<LinhaDaFicha, Int>? {
    if (inicio + 4 >= lista.size) return null
    val nPrecos = lista[inicio + 4].toIntOrNull() ?: return null
    var i = inicio + 5
    if (i + nPrecos * 2 > lista.size) return null
    val precos = LinkedHashMap<String, Long?>(nPrecos)
    repeat(nPrecos) {
        precos[lista[i]] = lista[i + 1].toLongOrNull()
        i += 2
    }
    return LinhaDaFicha(
        chave = lista[inicio],
        opcaoId = if (lista[inicio + 1] == "1") lista[inicio + 2] else null,
        nome = lista[inicio + 3],
        precos = precos,
    ) to i
}

@Composable
internal fun PassosDoProduto(
    rascunho: CardapioDaCasa,
    itemId: String,
    soUm: PassoDaFicha?,
    mudou: Boolean,
    ocupado: Boolean,
    novoId: () -> String,
    onMudar: (CardapioDaCasa) -> Unit,
    onSalvar: () -> Unit,
    onVoltar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cores = MaterialTheme.colorScheme
    val item = remember(rascunho.itens, itemId) { rascunho.itens.firstOrNull { it.id == itemId } }
    val passos = remember(rascunho, itemId, soUm) {
        if (soUm != null) listOf(soUm) else passosDoItem(rascunho, itemId)
    }

    var voltouPorAusencia by rememberSaveable(itemId, soUm?.let(::chaveDoPasso)) { mutableStateOf(false) }
    val onVoltarAtual by rememberUpdatedState(onVoltar)
    LaunchedEffect(item == null || passos.isEmpty(), itemId) {
        if ((item == null || passos.isEmpty()) && !voltouPorAusencia) {
            voltouPorAusencia = true
            onVoltarAtual()
        }
    }
    if (item == null || passos.isEmpty()) {
        Box(modifier = modifier.fillMaxSize().background(cores.background))
        return
    }

    val chaveFluxo = soUm?.let(::chaveDoPasso)
    var indice by rememberSaveable(itemId, chaveFluxo) { mutableIntStateOf(0) }
    val indiceSeguro = indice.coerceIn(0, passos.lastIndex)
    val passo = passos[indiceSeguro]
    val passoChave = chaveDoPasso(passo)
    val ehUltimo = soUm != null || indiceSeguro >= passos.lastIndex

    val texto = remember(rascunho, passo) { textoDoPasso(rascunho, passo) }
    val etapa = remember(rascunho.etapas, passo.etapaId) { rascunho.etapas.firstOrNull { it.id == passo.etapaId } }
    val tamanhos = remember(rascunho.etapas, rascunho.opcoes, rascunho.lista, itemId) {
        rascunho.etapas.firstOrNull { it.itemId == itemId && it.ativa && it.tipo == TipoEtapa.TAMANHO }
            ?.let { opcoesAtivasOrdenadas(rascunho, it.id) }.orEmpty()
    }
    val quantasSabores = remember(rascunho, passo) {
        (passo as? PassoDaFicha.Tamanhos)?.saboresId?.let { quantasDoPasso(rascunho, it) }.orEmpty()
    }
    val quantasDoAtual = remember(rascunho, passo) {
        if (passo is PassoDaFicha.Quantas) quantasDoPasso(rascunho, passo.etapaId) else emptyList()
    }

    val mostrarNomeItem = soUm == null && indiceSeguro == 0 && passo is PassoDaFicha.Tamanhos
    var nomeItem by rememberSaveable(itemId) { mutableStateOf(item.nome) }
    var erroNomeItem by rememberSaveable(itemId) { mutableStateOf<String?>(null) }

    var linhas by rememberSaveable(itemId, passoChave, stateSaver = LinhasDaFichaSaver) {
        mutableStateOf(if (passo is PassoDaFicha.Quantas) emptyList() else linhasDaFicha(rascunho, passo))
    }
    var saboresPorChave by rememberSaveable(itemId, passoChave, stateSaver = MapaIntSaver) {
        mutableStateOf(saboresIniciais(rascunho, passo, linhas, quantasSabores))
    }
    var saboresTocados by rememberSaveable(itemId, passoChave, stateSaver = ConjuntoStringSaver) {
        mutableStateOf(emptySet<String>())
    }
    var ultimaRemovida by rememberSaveable(itemId, passoChave, stateSaver = LinhaRemovidaSaver) {
        mutableStateOf<LinhaRemovida?>(null)
    }
    var falta by rememberSaveable(itemId, passoChave, stateSaver = FaltaSaver) {
        mutableStateOf<ResultadoDaFicha.Falta?>(null)
    }
    var erroVemTudo by rememberSaveable(itemId, passoChave) { mutableStateOf(false) }

    val opcoesPorTamanho = passo is PassoDaFicha.Opcoes &&
        !(passo.podeVirTudo && etapa?.vemTudo == true) &&
        tamanhos.isNotEmpty() &&
        (rascunho.opcoes.any { it.etapaId == passo.etapaId && it.ativa && it.precoPorTamanho.isNotEmpty() } ||
            linhas.any { l -> tamanhos.any { (t, _) -> t.id in l.precos } })

    // Se a etapa nasceu desligada (podeNaoTer) e linhasDaFicha veio vazia, carrega ao ligar "Tenho".
    LaunchedEffect(passoChave, etapa?.ativa) {
        if (passo is PassoDaFicha.Opcoes && passo.podeNaoTer && etapa?.ativa == true && linhas.isEmpty()) {
            linhas = linhasDaFicha(rascunho, passo)
        }
    }

    val scrollState = rememberScrollState()
    val posicoes = remember(passoChave) { RefPosicoes() }
    var passoRolado by rememberSaveable(itemId, chaveFluxo) { mutableStateOf(passoChave) }
    LaunchedEffect(passoChave) {
        if (passoRolado != passoChave) {
            passoRolado = passoChave
            scrollState.scrollTo(0)
        }
    }

    // Só em memória: girar mantém o erro visível sem puxar a rolagem de volta.
    var erroSeq by remember(passoChave) { mutableIntStateOf(0) }
    LaunchedEffect(passoChave, erroSeq) {
        if (erroSeq > 0) {
            val alvo = chavesDeRolagem(erroNomeItem, falta)
            if (alvo.isNotEmpty()) {
                scrollState.rolarAteMostrar { posicoes.medir(*alvo) ?: (scrollState.value to 0) }
            }
        }
    }

    var enviandoSalvar by remember { mutableStateOf(false) }
    var avancandoDoIndice by remember { mutableIntStateOf(-1) }
    LaunchedEffect(enviandoSalvar, ocupado) { if (enviandoSalvar && !ocupado) enviandoSalvar = false }
    LaunchedEffect(indiceSeguro) { avancandoDoIndice = -1 }

    val densidade = LocalDensity.current
    val empilhar = densidade.fontScale >= ESCALA_EMPILHAR
    val teclado = WindowInsets.ime
    val tecladoAberto by remember(densidade, teclado) { derivedStateOf { teclado.getBottom(densidade) > 0 } }

    var confirmarSaida by rememberSaveable(itemId, chaveFluxo) { mutableStateOf(false) }

    fun voltarUmPasso() {
        if (ocupado) return
        // O que está escrito nesta tela só vai para o rascunho no botão verde: aqui ainda se perderia.
        val escreveu = passo !is PassoDaFicha.Quantas && linhas != linhasDaFicha(rascunho, passo) ||
            saboresPorChave != saboresIniciais(rascunho, passo, linhas, quantasSabores) || (mostrarNomeItem && nomeItem != item.nome)
        if (soUm == null && indiceSeguro > 0) {
            if (escreveu) confirmarSaida = true else indice = indiceSeguro - 1
        } else if (mudou || escreveu) confirmarSaida = true else onVoltar()
    }

    fun mudarNomeLinha(i: Int, valor: String) {
        if (ocupado || i !in linhas.indices) return
        val alvo = linhas[i]
        val limpo = safeTake(valor.replace('\n', ' ').replace('\r', ' '), MAX_NOME_OPCAO)
        linhas = linhas.mapIndexed { idx, atual -> if (idx == i) atual.copy(nome = limpo) else atual }
        if (falta?.chave == alvo.chave && falta?.noNome == true) falta = null
    }

    fun mudarPrecoLinha(i: Int, chaveTamanho: String, cents: Long?) {
        if (ocupado || i !in linhas.indices) return
        val alvo = linhas[i]
        linhas = linhas.mapIndexed { idx, atual ->
            if (idx == i) atual.copy(precos = atual.precos + (chaveTamanho to cents)) else atual
        }
        erroVemTudo = false
        val f = falta
        if (f != null && f.chave == alvo.chave && !f.noNome) {
            val mesmo = if (chaveTamanho.isEmpty()) f.tamanhoId.isNullOrEmpty() else f.tamanhoId == chaveTamanho
            if (mesmo) falta = null
        }
    }

    fun tirarLinha(i: Int) {
        if (ocupado || i !in linhas.indices) return
        val removida = linhas[i]
        val vaziaNova = removida.opcaoId == null && removida.nome.isBlank() && removida.precos.values.all { it == null }
        linhas = linhas.filterIndexed { idx, _ -> idx != i }
        erroVemTudo = false
        ultimaRemovida = if (vaziaNova) null else LinhaRemovida(i, removida, saboresPorChave[removida.chave])
        if (falta?.chave == removida.chave) falta = null
    }

    fun desfazerRemocao() {
        if (ocupado) return
        val removida = ultimaRemovida ?: return
        val pos = removida.indice.coerceIn(0, linhas.size)
        linhas = linhas.toMutableList().apply { add(pos, removida.linha) }
        removida.sabores?.let { saboresPorChave = saboresPorChave + (removida.linha.chave to it) }
        ultimaRemovida = null
    }

    fun adicionarLinha() {
        if (ocupado) return
        val chaveNova = novoId()
        if (passo is PassoDaFicha.Tamanhos && passo.saboresId != null) {
            val padrao = linhas.lastOrNull()?.let { saboresPorChave[it.chave] } ?: 1
            saboresPorChave = saboresPorChave + (chaveNova to padrao)
        }
        val precosIniciais = if (opcoesPorTamanho) tamanhos.associate { (t, _) -> t.id to null } else emptyMap()
        linhas = linhas + LinhaDaFicha(chave = chaveNova, opcaoId = null, nome = "", precos = precosIniciais)
        if (falta?.chave.isNullOrEmpty()) falta = null
    }

    fun concluirOuAvancar(atualizado: CardapioDaCasa) {
        ultimaRemovida = null
        if (atualizado != rascunho) onMudar(atualizado)
        if (soUm != null) {
            enviandoSalvar = true
            onSalvar()
            return
        }
        val proximos = passosDoItem(atualizado, itemId)
        val posAtual = proximos.indexOfFirst { chaveDoPasso(it) == passoChave }
        val proximoIndice = if (posAtual >= 0) posAtual + 1 else indiceSeguro + 1
        if (proximoIndice >= proximos.size) {
            enviandoSalvar = true
            onSalvar()
        } else {
            avancandoDoIndice = indiceSeguro
            indice = proximoIndice
        }
    }

    fun clicarPrincipal() {
        if (ocupado || enviandoSalvar || avancandoDoIndice == indiceSeguro) return
        val base = if (mostrarNomeItem) {
            val nomeLimpo = safeTake(nomeItem.trim().replace(Regex("[\r\n]+"), " "), MAX_NOME_ITEM)
            if (nomeLimpo.isEmpty()) {
                erroNomeItem = "Coloque um nome."
                erroSeq += 1
                return
            }
            erroNomeItem = null
            if (nomeLimpo != item.nome) {
                rascunho.copy(itens = rascunho.itens.map { if (it.id == itemId) it.comNome(nomeLimpo) else it })
            } else {
                rascunho
            }
        } else {
            rascunho
        }

        val pulaLinhas = passo is PassoDaFicha.Quantas ||
            (passo is PassoDaFicha.Opcoes && passo.podeNaoTer && etapa?.ativa == false)
        if (pulaLinhas) {
            falta = null
            concluirOuAvancar(base)
            return
        }

        when (val resultado = aplicarLinhas(base, passo, linhas, novoId, exigePrecoDoPago = true)) {
            is ResultadoDaFicha.Falta -> {
                falta = resultado
                erroSeq += 1
            }
            is ResultadoDaFicha.Pronto -> {
                falta = null
                val atualizado = if (passo is PassoDaFicha.Tamanhos && passo.saboresId != null) {
                    aplicarSaboresPorTamanho(resultado.cardapio, passo, linhas, saboresPorChave, saboresTocados)
                } else {
                    resultado.cardapio
                }
                concluirOuAvancar(atualizado)
            }
        }
    }

    val mostrarLinhasOpcoes = passo !is PassoDaFicha.Opcoes || !passo.podeNaoTer || etapa?.ativa == true
    val erroEmAlgumCampo = erroEstaEmCampoVisivel(falta, passo, linhas, tamanhos, mostrarLinhasOpcoes, etapa?.vemTudo == true, opcoesPorTamanho)
    val textoBotaoPrincipal = when {
        soUm != null -> "Salvar"
        ehUltimo -> rotuloSalvarProduto(if (mostrarNomeItem) nomeItem else item.nome)
        else -> "Continuar"
    }

    BackHandler(enabled = true) { voltarUmPasso() }

    if (confirmarSaida) {
        val soVoltaUmPasso = soUm == null && indiceSeguro > 0
        DialogoSairSemSalvarEditar(
            titulo = if (soVoltaUmPasso) "Voltar sem guardar?" else "Sair sem salvar?",
            descricao = if (soVoltaUmPasso) "O que você escreveu nesta tela vai sumir." else "As mudanças ainda não foram salvas.",
            sair = if (soVoltaUmPasso) "Voltar" else "Sair",
            onContinuar = { confirmarSaida = false },
            onSair = {
                if (!confirmarSaida || ocupado) return@DialogoSairSemSalvarEditar
                confirmarSaida = false
                if (soVoltaUmPasso) indice = indiceSeguro - 1 else onVoltar()
            },
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(cores.background)
            .statusBarsPadding()
            .imePadding(),
    ) {
        if (!(telaBaixa() && tecladoAberto)) {
            TopoDoPasso(
                soUm = soUm != null,
                indice = indiceSeguro,
                total = passos.size,
                habilitado = !ocupado,
                onVoltar = ::voltarUmPasso,
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .ladosLivres()
                .verticalScroll(scrollState),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { posicoes.raiz = it }
                    .padding(start = MARGEM_LATERAL, end = MARGEM_LATERAL, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = texto.pergunta,
                        style = MaterialTheme.typography.headlineSmall.copy(fontSize = 24.sp, fontWeight = FontWeight.Bold),
                        color = cores.onSurface,
                        modifier = Modifier.semantics { heading() },
                    )
                    val ajuda = texto.ajuda?.trim().orEmpty()
                    if (ajuda.isNotEmpty()) {
                        Text(
                            text = ajuda,
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                            color = cores.onSurfaceVariant,
                        )
                    }
                }

                when (passo) {
                    is PassoDaFicha.Tamanhos -> {
                        if (mostrarNomeItem) {
                            CampoDeTexto(
                                rotulo = "Nome no cardápio",
                                valor = nomeItem,
                                onMudar = { valor ->
                                    nomeItem = safeTake(valor.replace('\n', ' ').replace('\r', ' '), MAX_NOME_ITEM)
                                    erroNomeItem = null
                                },
                                habilitado = !ocupado,
                                modifier = Modifier.fillMaxWidth().registrarPosicao(CHAVE_POS_NOME_ITEM, posicoes),
                                erro = erroNomeItem,
                                maximo = MAX_NOME_ITEM,
                            )
                        }
                        CorpoTamanhos(
                            itemId = itemId,
                            passoChave = passoChave,
                            passo = passo,
                            texto = texto,
                            linhas = linhas,
                            saboresPorChave = saboresPorChave,
                            quantasSabores = quantasSabores,
                            falta = falta,
                            empilhar = empilhar,
                            habilitado = !ocupado,
                            posicoes = posicoes,
                            onMudarNome = ::mudarNomeLinha,
                            onMudarPreco = { i, cents -> mudarPrecoLinha(i, "", cents) },
                            onMudarSabores = { chave, qtd ->
                                if (!ocupado) {
                                    saboresPorChave = saboresPorChave + (chave to qtd)
                                    saboresTocados = saboresTocados + chave
                                }
                            },
                            onTirar = ::tirarLinha,
                        )
                    }

                    is PassoDaFicha.Opcoes -> CorpoOpcoes(
                        itemId = itemId,
                        passoChave = passoChave,
                        passo = passo,
                        rascunho = rascunho,
                        etapa = etapa,
                        texto = texto,
                        linhas = linhas,
                        tamanhos = tamanhos,
                        porTamanho = opcoesPorTamanho,
                        falta = falta,
                        erroVemTudo = erroVemTudo,
                        empilhar = empilhar,
                        habilitado = !ocupado,
                        posicoes = posicoes,
                        onVemTudo = { ligar ->
                            if (!ocupado && etapa != null) {
                                if (!ligar) {
                                    erroVemTudo = false
                                    if (etapa.vemTudo) {
                                        falta = null
                                        val atualizado = rascunho.comVemTudo(passo.etapaId, false)
                                        // Em Vem tudo, linhasDaFicha veio com precos vazio: restaura preços gravados ao abrir edição.
                                        val doNucleo = linhasDaFicha(atualizado, passo).associateBy { it.opcaoId }
                                        if (doNucleo.values.any { it.precos.isNotEmpty() }) {
                                            linhas = linhas.map { l ->
                                                if (l.precos.isEmpty()) l.copy(precos = l.opcaoId?.let { doNucleo[it]?.precos }.orEmpty()) else l
                                            }
                                        }
                                        onMudar(atualizado)
                                    }
                                } else if (!etapa.vemTudo) {
                                    if (linhas.any { l -> l.precos.values.any { (it ?: 0L) > 0L } }) {
                                        erroVemTudo = true
                                    } else {
                                        erroVemTudo = false
                                        falta = null
                                        onMudar(rascunho.comVemTudo(passo.etapaId, true))
                                    }
                                }
                            }
                        },
                        onMudarMaxOpcoes = { novoMax -> if (!ocupado) onMudar(rascunho.comQuantas(passo.etapaId, null, novoMax)) },
                        onTerOpcoes = { querTer ->
                            if (!ocupado && etapa != null && querTer != etapa.ativa) {
                                falta = null
                                onMudar(rascunho.comEtapaAtiva(passo.etapaId, querTer))
                            }
                        },
                        onMudarNome = ::mudarNomeLinha,
                        onMudarPreco = ::mudarPrecoLinha,
                        onTirar = ::tirarLinha,
                        onAdicionar = ::adicionarLinha,
                    )

                    is PassoDaFicha.Quantas -> CorpoQuantas(
                        quantas = quantasDoAtual,
                        unidade = texto.coluna.trim()
                            .ifEmpty { if ("carnes" in texto.pergunta.lowercase(LOCALE_PT_BR)) "carne" else "" }
                            .ifEmpty { etapa?.nome?.trim().orEmpty() }
                            .ifEmpty { "opção" },
                        habilitado = !ocupado,
                        onMudar = { tamanhoId, novoMax -> if (!ocupado) onMudar(rascunho.comQuantas(passo.etapaId, tamanhoId, novoMax)) },
                    )

                    is PassoDaFicha.Sabores -> CorpoSabores(
                        itemId = itemId,
                        passoChave = passoChave,
                        passo = passo,
                        texto = texto,
                        linhas = linhas,
                        tamanhos = tamanhos,
                        escolheComoCobrar = passo.comPreco && aceitaDoisOuMaisSabores(etapa, tamanhos),
                        maisCaro = rascunho.itens.any { it.id == itemId && it.saborMaisCaro },
                        falta = falta,
                        empilhar = empilhar,
                        habilitado = !ocupado,
                        posicoes = posicoes,
                        onMaisCaro = { maisCaro -> if (!ocupado) onMudar(rascunho.comSaborMaisCaro(itemId, maisCaro)) },
                        onMudarNome = ::mudarNomeLinha,
                        onMudarPreco = ::mudarPrecoLinha,
                        onTirar = ::tirarLinha,
                    )
                }

                falta?.takeIf { !erroEmAlgumCampo }?.let { faltaGeral ->
                    Text(
                        text = faltaGeral.mensagem,
                        style = MaterialTheme.typography.bodyMedium,
                        color = cores.error,
                        modifier = Modifier
                            .fillMaxWidth()
                            .registrarPosicao(CHAVE_POS_AVISO_GERAL, posicoes)
                            .semantics { liveRegion = LiveRegionMode.Assertive },
                    )
                }

                val botaoMaisEmOpcoes = passo is PassoDaFicha.Opcoes && passo.podeVirTudo
                if (!botaoMaisEmOpcoes && passo !is PassoDaFicha.Quantas && mostrarLinhasOpcoes && texto.mais.isNotBlank()) {
                    BotaoAdicionar(texto = texto.mais, habilitado = !ocupado, onClick = ::adicionarLinha)
                }
            }
        }

        ultimaRemovida?.let { removidaAtual ->
            FaixaDesfazer(
                nome = removidaAtual.linha.nome.trim().ifEmpty { texto.coluna.ifBlank { "item" } },
                onDesfazer = ::desfazerRemocao,
                modifier = Modifier
                    .fillMaxWidth()
                    .ladosLivres()
                    .padding(horizontal = MARGEM_LATERAL, vertical = 8.dp),
            )
        }

        BarraVerde(
            texto = textoBotaoPrincipal,
            habilitado = !ocupado,
            onClick = ::clicarPrincipal,
            modifier = Modifier.fillMaxWidth().ladosLivres(),
        )
    }
}

@Composable
private fun TopoDoPasso(soUm: Boolean, indice: Int, total: Int, habilitado: Boolean, onVoltar: () -> Unit) {
    val cores = MaterialTheme.colorScheme
    if (soUm) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .ladosLivres()
                .padding(start = 12.dp, end = MARGEM_LATERAL, top = if (telaBaixa()) 0.dp else 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onVoltar, enabled = habilitado, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Voltar",
                    tint = if (habilitado) cores.onSurface else cores.onSurfaceVariant,
                )
            }
        }
        return
    }
    Column(modifier = Modifier.fillMaxWidth().ladosLivres()) {
        TopoFixo(titulo = "Passo ${indice + 1} de $total", onVoltar = onVoltar, voltarHabilitado = habilitado)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = MARGEM_LATERAL, end = MARGEM_LATERAL, bottom = if (telaBaixa()) 4.dp else 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (i in 0 until total) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(if (i <= indice) cores.primary else cores.outlineVariant),
                )
            }
        }
    }
}

@Composable
private fun CartaoBranco(modifier: Modifier = Modifier, conteudo: @Composable ColumnScope.() -> Unit) {
    val cores = MaterialTheme.colorScheme
    Surface(
        shape = FORMA_CARTAO,
        color = cores.surface,
        border = BorderStroke(1.dp, cores.outlineVariant),
        shadowElevation = 0.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = conteudo,
        )
    }
}

@Composable
private fun LinhaNomeComTirar(
    chaveLinha: String,
    rotulo: String,
    valor: String,
    erro: String?,
    nomeTirar: String,
    habilitado: Boolean,
    posicoes: RefPosicoes,
    onMudarNome: (String) -> Unit,
    onTirar: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CampoDeTexto(
            rotulo = rotulo,
            valor = valor,
            onMudar = onMudarNome,
            habilitado = habilitado,
            modifier = Modifier.weight(1f).registrarPosicao("nome:$chaveLinha", posicoes),
            erro = erro,
            maximo = MAX_NOME_OPCAO,
            maxLinhas = 2,
        )
        BotaoTirar(nome = nomeTirar, habilitado = habilitado, onClick = onTirar)
    }
}

@Composable
private fun CorpoTamanhos(
    itemId: String,
    passoChave: String,
    passo: PassoDaFicha.Tamanhos,
    texto: TextoDoPasso,
    linhas: List<LinhaDaFicha>,
    saboresPorChave: Map<String, Int>,
    quantasSabores: List<QuantasNoTamanho>,
    falta: ResultadoDaFicha.Falta?,
    empilhar: Boolean,
    habilitado: Boolean,
    posicoes: RefPosicoes,
    onMudarNome: (Int, String) -> Unit,
    onMudarPreco: (Int, Long?) -> Unit,
    onMudarSabores: (String, Int) -> Unit,
    onTirar: (Int) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        linhas.forEachIndexed { indiceLinha, linha ->
            key(linha.chave) {
                val erroNome = falta?.takeIf { it.chave == linha.chave && it.noNome }?.mensagem
                val erroPreco = falta?.takeIf { it.chave == linha.chave && !it.noNome && it.tamanhoId.isNullOrEmpty() }?.mensagem
                val nomeAlvo = linha.nome.trim().ifEmpty { texto.coluna.ifBlank { "tamanho" } }
                if (passo.saboresId != null) {
                    val qtdAtual = (saboresPorChave[linha.chave] ?: 1).coerceAtLeast(1)
                    val teto = quantasSabores.firstOrNull { it.tamanhoId == linha.opcaoId }?.teto
                        ?: quantasSabores.firstOrNull()?.teto
                        ?: 4
                    CartaoBranco(modifier = Modifier.registrarPosicao("linha:${linha.chave}", posicoes)) {
                        LinhaNomeComTirar(
                            chaveLinha = linha.chave,
                            rotulo = texto.coluna,
                            valor = linha.nome,
                            erro = erroNome,
                            nomeTirar = nomeAlvo,
                            habilitado = habilitado,
                            posicoes = posicoes,
                            onMudarNome = { onMudarNome(indiceLinha, it) },
                            onTirar = { onTirar(indiceLinha) },
                        )
                        if (passo.comPreco) {
                            CampoDePreco(
                                chave = "$itemId:$passoChave:${linha.chave}",
                                rotulo = "Preço",
                                valorCents = linha.precos[""],
                                onCentavosChange = { onMudarPreco(indiceLinha, it) },
                                habilitado = habilitado,
                                modifier = Modifier.fillMaxWidth().registrarPosicao("preco:${linha.chave}:", posicoes),
                                dica = "ex.: 22,00",
                                erro = erroPreco,
                            )
                        }
                        Contador(
                            nome = "sabores de $nomeAlvo",
                            valor = qtdAtual,
                            texto = if (qtdAtual == 1) "1 sabor" else "até $qtdAtual sabores",
                            minimo = 1,
                            maximo = maxOf(teto, qtdAtual, 1),
                            habilitado = habilitado,
                            onMudar = { onMudarSabores(linha.chave, it) },
                            modifier = Modifier.fillMaxWidth(),
                            comCartao = false,
                            mostrarNome = false,
                        )
                    }
                } else {
                    LinhaNomeEPreco(
                        chavePreco = "$itemId:$passoChave:${linha.chave}",
                        chaveLinha = linha.chave,
                        rotuloNome = texto.coluna,
                        valorNome = linha.nome,
                        mostrarPreco = passo.comPreco,
                        rotuloPreco = "Preço",
                        dicaPreco = "ex.: 22,00",
                        valorCents = linha.precos[""],
                        erroNome = erroNome,
                        erroPreco = erroPreco,
                        nomeTirar = nomeAlvo,
                        empilhar = empilhar,
                        habilitado = habilitado,
                        posicoes = posicoes,
                        onMudarNome = { onMudarNome(indiceLinha, it) },
                        onMudarPreco = { onMudarPreco(indiceLinha, it) },
                        onTirar = { onTirar(indiceLinha) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CorpoOpcoes(
    itemId: String,
    passoChave: String,
    passo: PassoDaFicha.Opcoes,
    rascunho: CardapioDaCasa,
    etapa: Etapa?,
    texto: TextoDoPasso,
    linhas: List<LinhaDaFicha>,
    tamanhos: List<Pair<OpcaoDaEtapa, OpcaoDaCasa>>,
    porTamanho: Boolean,
    falta: ResultadoDaFicha.Falta?,
    erroVemTudo: Boolean,
    empilhar: Boolean,
    habilitado: Boolean,
    posicoes: RefPosicoes,
    onVemTudo: (Boolean) -> Unit,
    onMudarMaxOpcoes: (Int) -> Unit,
    onTerOpcoes: (Boolean) -> Unit,
    onMudarNome: (Int, String) -> Unit,
    onMudarPreco: (Int, String, Long?) -> Unit,
    onTirar: (Int) -> Unit,
    onAdicionar: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    val vemTudo = passo.podeVirTudo && etapa?.vemTudo == true
    val mostrarLinhas = !passo.podeNaoTer || etapa?.ativa == true
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (passo.podeNaoTer) {
            DoisBotoes(
                primeiro = "Não tenho",
                segundo = "Tenho",
                escolhido = if (mostrarLinhas) 1 else 0,
                habilitado = habilitado,
                onEscolher = { escolha -> onTerOpcoes(escolha == 1) },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (mostrarLinhas) {
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                linhas.forEachIndexed { indiceLinha, linha ->
                    key(linha.chave) {
                        val erroNome = falta?.takeIf { it.chave == linha.chave && it.noNome }?.mensagem
                        val erroPreco = falta?.takeIf { it.chave == linha.chave && !it.noNome && it.tamanhoId.isNullOrEmpty() }?.mensagem
                        val nomeAlvo = linha.nome.trim().ifEmpty { texto.coluna.ifBlank { "opção" } }
                        if (porTamanho) {
                            CartaoOpcaoPorTamanho(
                                itemId = itemId,
                                passoChave = passoChave,
                                passo = passo,
                                rascunho = rascunho,
                                rotuloNome = texto.coluna,
                                nomeAlvo = nomeAlvo,
                                linha = linha,
                                tamanhos = tamanhos,
                                erroNome = erroNome,
                                falta = falta,
                                empilhar = empilhar,
                                habilitado = habilitado,
                                posicoes = posicoes,
                                onMudarNome = { onMudarNome(indiceLinha, it) },
                                onMudarPreco = { tamId, cents -> onMudarPreco(indiceLinha, tamId, cents) },
                                onTirar = { onTirar(indiceLinha) },
                            )
                        } else {
                            val semPreco = !passo.pago && !vemTudo && linha.precos[""] == null &&
                                linha.opcaoId?.let { opcaoSemPreco(rascunho, it) } == true
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                LinhaNomeEPreco(
                                    chavePreco = "$itemId:$passoChave:${linha.chave}",
                                    chaveLinha = linha.chave,
                                    rotuloNome = texto.coluna,
                                    valorNome = linha.nome,
                                    mostrarPreco = !vemTudo,
                                    rotuloPreco = "Valor a mais",
                                    dicaPreco = if (passo.pago) "ex.: 5,00" else "nada",
                                    valorCents = linha.precos[""],
                                    erroNome = erroNome,
                                    erroPreco = erroPreco,
                                    nomeTirar = nomeAlvo,
                                    empilhar = empilhar,
                                    habilitado = habilitado,
                                    posicoes = posicoes,
                                    onMudarNome = { onMudarNome(indiceLinha, it) },
                                    onMudarPreco = { onMudarPreco(indiceLinha, "", it) },
                                    onTirar = { onTirar(indiceLinha) },
                                )
                                if (erroPreco == null && semPreco) {
                                    Text(
                                        text = AVISO_SEM_PRECO,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cores.onSurfaceVariant,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (passo.podeVirTudo) {
            if (mostrarLinhas && texto.mais.isNotBlank()) {
                BotaoAdicionar(texto = texto.mais, habilitado = habilitado, onClick = onAdicionar)
            }
            DoisBotoes(
                primeiro = "Vem tudo",
                segundo = "Cliente escolhe",
                escolhido = if (vemTudo) 0 else 1,
                habilitado = habilitado,
                onEscolher = { escolha -> onVemTudo(escolha == 0) },
                modifier = Modifier.fillMaxWidth(),
            )
            if (erroVemTudo) {
                Text(
                    text = "Tire o valor a mais para usar Vem tudo.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = cores.error,
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { liveRegion = LiveRegionMode.Assertive },
                )
            }
            if (!vemTudo) {
                val maxOpcoes = linhas.count { it.nome.isNotBlank() }.coerceIn(1, MAX_OPCOES)
                val maxAtual = (etapa?.limite?.max ?: 1).coerceIn(1, maxOpcoes)
                val nomeEtapa = etapa?.nome?.trim().orEmpty().ifEmpty { texto.coluna.ifBlank { "opções" } }
                CartaoBranco {
                    Text(
                        text = "Quantos o cliente pode escolher?",
                        style = MaterialTheme.typography.titleMedium,
                        color = cores.onSurface,
                    )
                    Contador(
                        nome = nomeEtapa,
                        valor = maxAtual,
                        texto = if (maxAtual == 1) "1" else "até $maxAtual",
                        minimo = 1,
                        maximo = maxOpcoes,
                        habilitado = habilitado,
                        onMudar = onMudarMaxOpcoes,
                        modifier = Modifier.fillMaxWidth(),
                        comCartao = false,
                        mostrarNome = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun CartaoOpcaoPorTamanho(
    itemId: String,
    passoChave: String,
    passo: PassoDaFicha.Opcoes,
    rascunho: CardapioDaCasa,
    rotuloNome: String,
    nomeAlvo: String,
    linha: LinhaDaFicha,
    tamanhos: List<Pair<OpcaoDaEtapa, OpcaoDaCasa>>,
    erroNome: String?,
    falta: ResultadoDaFicha.Falta?,
    empilhar: Boolean,
    habilitado: Boolean,
    posicoes: RefPosicoes,
    onMudarNome: (String) -> Unit,
    onMudarPreco: (String, Long?) -> Unit,
    onTirar: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    val dicaPreco = if (passo.pago) "ex.: 5,00" else "nada"
    CartaoBranco(modifier = Modifier.registrarPosicao("linha:${linha.chave}", posicoes)) {
        LinhaNomeComTirar(
            chaveLinha = linha.chave,
            rotulo = rotuloNome,
            valor = linha.nome,
            erro = erroNome,
            nomeTirar = nomeAlvo,
            habilitado = habilitado,
            posicoes = posicoes,
            onMudarNome = onMudarNome,
            onTirar = onTirar,
        )
        Text(
            text = "Valor a mais",
            style = estiloRotuloCampo(),
            color = cores.onSurfaceVariant,
        )
        val campoTamanho: @Composable (OpcaoDaEtapa, OpcaoDaCasa, Modifier) -> Unit = { tamOp, tamCasa, mod ->
            val cents = linha.precos[tamOp.id]
            val erroTam = falta?.takeIf {
                it.chave == linha.chave && !it.noNome && it.tamanhoId == tamOp.id
            }?.mensagem
            val avisoTam = if (
                !passo.pago &&
                cents == null &&
                linha.opcaoId?.let { opcaoSemPreco(rascunho, it, tamOp.id) } == true
            ) {
                AVISO_SEM_PRECO
            } else {
                null
            }
            CampoDePreco(
                chave = "$itemId:$passoChave:${linha.chave}:${tamOp.id}",
                rotulo = tamCasa.nome.trim(),
                valorCents = cents,
                onCentavosChange = { onMudarPreco(tamOp.id, it) },
                habilitado = habilitado,
                modifier = mod.registrarPosicao("preco:${linha.chave}:${tamOp.id}", posicoes),
                dica = dicaPreco,
                erro = erroTam,
                aviso = avisoTam,
            )
        }
        if (empilhar || tamanhos.size == 1) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                tamanhos.forEach { (tamOp, tamCasa) -> campoTamanho(tamOp, tamCasa, Modifier.fillMaxWidth()) }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                tamanhos.chunked(2).forEach { par ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        par.forEach { (tamOp, tamCasa) -> campoTamanho(tamOp, tamCasa, Modifier.weight(1f)) }
                        if (par.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun CorpoQuantas(
    quantas: List<QuantasNoTamanho>,
    unidade: String,
    habilitado: Boolean,
    onMudar: (tamanhoId: String?, novoMax: Int) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        quantas.forEach { item ->
            key(item.tamanhoId ?: "__unico__") {
                val maximo = maxOf(item.teto, item.max, 1)
                val valor = item.max.coerceIn(1, maximo)
                val textoContador = "$valor ${noNumero(unidade, valor)}"
                val nomeLimpo = item.nome.trim()
                Contador(
                    nome = nomeLimpo.ifEmpty { unidade },
                    valor = valor,
                    texto = textoContador,
                    minimo = 1,
                    maximo = maximo,
                    habilitado = habilitado,
                    onMudar = { onMudar(item.tamanhoId, it) },
                    modifier = Modifier.fillMaxWidth(),
                    comCartao = true,
                    mostrarNome = nomeLimpo.isNotEmpty(),
                )
            }
        }
    }
}

@Composable
private fun CorpoSabores(
    itemId: String,
    passoChave: String,
    passo: PassoDaFicha.Sabores,
    texto: TextoDoPasso,
    linhas: List<LinhaDaFicha>,
    tamanhos: List<Pair<OpcaoDaEtapa, OpcaoDaCasa>>,
    escolheComoCobrar: Boolean,
    maisCaro: Boolean,
    falta: ResultadoDaFicha.Falta?,
    empilhar: Boolean,
    habilitado: Boolean,
    posicoes: RefPosicoes,
    onMaisCaro: (Boolean) -> Unit,
    onMudarNome: (Int, String) -> Unit,
    onMudarPreco: (Int, String, Long?) -> Unit,
    onTirar: (Int) -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (escolheComoCobrar) {
            Text("Com mais de um sabor, cobrar", style = MaterialTheme.typography.titleMedium, color = cores.onSurface)
            DoisBotoes(
                primeiro = "A média",
                segundo = "O mais caro",
                escolhido = if (maisCaro) 1 else 0,
                habilitado = habilitado,
                onEscolher = { onMaisCaro(it == 1) },
            )
            Surface(
                shape = FORMA_CARTAO,
                color = cores.primaryContainer,
                shadowElevation = 0.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = if (maisCaro) AVISO_MAIS_CARO_SABORES else AVISO_MEDIA_SABORES,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                    color = cores.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        }

        linhas.forEachIndexed { indiceLinha, linha ->
            key(linha.chave) {
                val erroNome = falta?.takeIf { it.chave == linha.chave && it.noNome }?.mensagem
                val nomeAlvo = linha.nome.trim().ifEmpty { texto.coluna.ifBlank { "sabor" } }
                CartaoBranco(modifier = Modifier.registrarPosicao("linha:${linha.chave}", posicoes)) {
                    LinhaNomeComTirar(
                        chaveLinha = linha.chave,
                        rotulo = texto.coluna,
                        valor = linha.nome,
                        erro = erroNome,
                        nomeTirar = nomeAlvo,
                        habilitado = habilitado,
                        posicoes = posicoes,
                        onMudarNome = { onMudarNome(indiceLinha, it) },
                        onTirar = { onTirar(indiceLinha) },
                    )
                    if (passo.comPreco) {
                        val campoTamanho: @Composable (OpcaoDaEtapa, OpcaoDaCasa, Modifier) -> Unit = { tamOp, tamCasa, mod ->
                            val erroTam = falta?.takeIf {
                                it.chave == linha.chave && !it.noNome && it.tamanhoId == tamOp.id
                            }?.mensagem
                            CampoDePreco(
                                chave = "$itemId:$passoChave:${linha.chave}:${tamOp.id}",
                                rotulo = tamCasa.nome.trim(),
                                valorCents = linha.precos[tamOp.id],
                                onCentavosChange = { onMudarPreco(indiceLinha, tamOp.id, it) },
                                habilitado = habilitado,
                                modifier = mod.registrarPosicao("preco:${linha.chave}:${tamOp.id}", posicoes),
                                dica = "ex.: 22,00",
                                erro = erroTam,
                            )
                        }
                        when {
                            tamanhos.isEmpty() -> {
                                val erroUnico = falta?.takeIf {
                                    it.chave == linha.chave && !it.noNome && it.tamanhoId.isNullOrEmpty()
                                }?.mensagem
                                CampoDePreco(
                                    chave = "$itemId:$passoChave:${linha.chave}",
                                    rotulo = "Preço",
                                    valorCents = linha.precos[""],
                                    onCentavosChange = { onMudarPreco(indiceLinha, "", it) },
                                    habilitado = habilitado,
                                    modifier = Modifier.fillMaxWidth().registrarPosicao("preco:${linha.chave}:", posicoes),
                                    dica = "ex.: 22,00",
                                    erro = erroUnico,
                                )
                            }
                            empilhar || tamanhos.size == 1 -> Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                tamanhos.forEach { (tamOp, tamCasa) -> campoTamanho(tamOp, tamCasa, Modifier.fillMaxWidth()) }
                            }
                            else -> Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                tamanhos.chunked(2).forEach { par ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.Top,
                                    ) {
                                        par.forEach { (tamOp, tamCasa) -> campoTamanho(tamOp, tamCasa, Modifier.weight(1f)) }
                                        if (par.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LinhaNomeEPreco(
    chavePreco: String,
    chaveLinha: String,
    rotuloNome: String,
    valorNome: String,
    mostrarPreco: Boolean,
    rotuloPreco: String,
    dicaPreco: String?,
    valorCents: Long?,
    erroNome: String?,
    erroPreco: String?,
    nomeTirar: String,
    empilhar: Boolean,
    habilitado: Boolean,
    posicoes: RefPosicoes,
    onMudarNome: (String) -> Unit,
    onMudarPreco: (Long?) -> Unit,
    onTirar: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    if (!mostrarPreco || empilhar) {
        Column(
            modifier = Modifier.fillMaxWidth().registrarPosicao("linha:$chaveLinha", posicoes),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LinhaNomeComTirar(
                chaveLinha = chaveLinha,
                rotulo = rotuloNome,
                valor = valorNome,
                erro = erroNome,
                nomeTirar = nomeTirar,
                habilitado = habilitado,
                posicoes = posicoes,
                onMudarNome = onMudarNome,
                onTirar = onTirar,
            )
            if (mostrarPreco) {
                CampoDePreco(
                    chave = chavePreco,
                    rotulo = rotuloPreco,
                    valorCents = valorCents,
                    onCentavosChange = onMudarPreco,
                    habilitado = habilitado,
                    modifier = Modifier.fillMaxWidth().registrarPosicao("preco:$chaveLinha:", posicoes),
                    dica = dicaPreco,
                    erro = erroPreco,
                )
            }
        }
    } else {
        val vaoPx = with(LocalDensity.current) { 8.dp.roundToPx() }
        val vaoRotuloPx = with(LocalDensity.current) { 4.dp.roundToPx() }
        Layout(
            contents = listOf(
                {
                    if (rotuloNome.isNotEmpty()) {
                        Text(
                            text = rotuloNome,
                            style = estiloRotuloCampo(),
                            color = if (erroNome != null) cores.error else cores.onSurfaceVariant,
                            modifier = Modifier.clearAndSetSemantics {},
                        )
                    }
                },
                {
                    if (rotuloPreco.isNotEmpty()) {
                        Text(
                            text = rotuloPreco,
                            style = estiloRotuloCampo(),
                            color = if (erroPreco != null) cores.error else cores.onSurfaceVariant,
                            modifier = Modifier.clearAndSetSemantics {},
                        )
                    }
                },
                {
                    CampoDeTexto(
                        rotulo = rotuloNome,
                        valor = valorNome,
                        onMudar = onMudarNome,
                        habilitado = habilitado,
                        modifier = Modifier.registrarPosicao("nome:$chaveLinha", posicoes),
                        erro = erroNome,
                        maximo = MAX_NOME_OPCAO,
                        maxLinhas = 2,
                        mostrarRotulo = false,
                    )
                },
                {
                    CampoDePreco(
                        chave = chavePreco,
                        rotulo = rotuloPreco,
                        valorCents = valorCents,
                        onCentavosChange = onMudarPreco,
                        habilitado = habilitado,
                        modifier = Modifier.registrarPosicao("preco:$chaveLinha:", posicoes),
                        dica = dicaPreco,
                        erro = erroPreco,
                        mostrarRotulo = false,
                    )
                },
                {
                    BotaoTirar(nome = nomeTirar, habilitado = habilitado, onClick = onTirar)
                },
            ),
            modifier = Modifier.fillMaxWidth().registrarPosicao("linha:$chaveLinha", posicoes),
        ) { (rotNomes, rotPrecos, nomes, precos, tirares), limites ->
            val largura = limites.maxWidth
            val solto = Constraints(minWidth = 0, maxWidth = largura, minHeight = 0, maxHeight = Constraints.Infinity)
            val mTirar = tirares.first().measure(solto)
            val wCampos = (largura - mTirar.width - vaoPx * 2).coerceAtLeast(0)
            // Nome 1,35x mais largo que o preço para caber nomes compridos sem cortar.
            val wNome = (wCampos * 1.35f / 2.35f).roundToInt()
            val wPreco = (wCampos - wNome).coerceAtLeast(0)

            val mRotNome = rotNomes.firstOrNull()?.measure(Constraints(minWidth = 0, maxWidth = wNome))
            val mRotPreco = rotPrecos.firstOrNull()?.measure(Constraints(minWidth = 0, maxWidth = wPreco))
            val hRot = maxOf(mRotNome?.height ?: 0, mRotPreco?.height ?: 0)
            val yCampo = if (hRot > 0) hRot + vaoRotuloPx else 0

            val mNome = nomes.first().measure(Constraints(minWidth = wNome, maxWidth = wNome))
            val mPreco = precos.first().measure(Constraints(minWidth = wPreco, maxWidth = wPreco))
            val hCampos = maxOf(mNome.height, mPreco.height, mTirar.height)
            val totalAltura = (yCampo + hCampos).coerceIn(limites.minHeight, limites.maxHeight)

            layout(largura, totalAltura) {
                mRotNome?.placeRelative(0, hRot - mRotNome.height)
                mRotPreco?.placeRelative(wNome + vaoPx, hRot - mRotPreco.height)
                mNome.placeRelative(0, yCampo)
                mPreco.placeRelative(wNome + vaoPx, yCampo)
                mTirar.placeRelative(wNome + vaoPx + wPreco + vaoPx, yCampo + (hCampos - mTirar.height) / 2)
            }
        }
    }
}

private fun Modifier.registrarPosicao(chave: String, posicoes: RefPosicoes): Modifier =
    onGloballyPositioned { coords -> posicoes.alvos[chave] = coords }

// ---- Apoio puro

private val porNomePtBr: Comparator<String> = run {
    val collator = Collator.getInstance(LOCALE_PT_BR).apply { strength = Collator.SECONDARY }
    Comparator { a, b -> synchronized(collator) { collator.compare(a, b) } }
}

private fun chaveDoPasso(passo: PassoDaFicha): String = when (passo) {
    is PassoDaFicha.Tamanhos -> "T:${passo.etapaId}"
    is PassoDaFicha.Sabores -> "S:${passo.etapaId}"
    is PassoDaFicha.Opcoes -> "O:${passo.etapaId}"
    is PassoDaFicha.Quantas -> "Q:${passo.etapaId}"
}

private fun opcoesAtivasOrdenadas(rascunho: CardapioDaCasa, etapaId: String): List<Pair<OpcaoDaEtapa, OpcaoDaCasa>> {
    val listaPorId = rascunho.lista.associateBy { it.id }
    return rascunho.opcoes
        .filter { it.etapaId == etapaId && it.ativa }
        .mapNotNull { op -> listaPorId[op.opcaoDaCasaId]?.let { op to it } }
        .sortedWith(
            compareBy<Pair<OpcaoDaEtapa, OpcaoDaCasa>> { it.first.ordem }
                .thenBy(porNomePtBr) { it.second.nome }
                .thenBy { it.first.id },
        )
        .groupBy { it.first.grupo }.values.flatten()
}

private fun CardapioDaCasa.comEtapaAtiva(etapaId: String, ativa: Boolean): CardapioDaCasa =
    copy(etapas = etapas.map { if (it.id == etapaId) it.copy(ativa = ativa) else it })

private fun saboresIniciais(
    rascunho: CardapioDaCasa,
    passo: PassoDaFicha,
    linhas: List<LinhaDaFicha>,
    quantasSabores: List<QuantasNoTamanho>,
): Map<String, Int> {
    val saboresId = (passo as? PassoDaFicha.Tamanhos)?.saboresId ?: return emptyMap()
    val etapaSabores = rascunho.etapas.firstOrNull { it.id == saboresId }
    val porTamanho = quantasSabores.mapNotNull { q -> q.tamanhoId?.let { it to q.max } }.toMap()
    return LinkedHashMap<String, Int>(linhas.size).apply {
        for (linha in linhas) {
            val qtd = linha.opcaoId?.let { porTamanho[it] ?: etapaSabores?.limitePorTamanho?.get(it)?.max }
                ?: etapaSabores?.limite?.max ?: 1
            put(linha.chave, qtd.coerceAtLeast(1))
        }
    }
}

private fun aplicarSaboresPorTamanho(
    cardapio: CardapioDaCasa,
    passo: PassoDaFicha.Tamanhos,
    linhas: List<LinhaDaFicha>,
    saboresPorChave: Map<String, Int>,
    saboresTocados: Set<String>,
): CardapioDaCasa {
    val saboresId = passo.saboresId ?: return cardapio
    val aplicadas = linhasDaFicha(cardapio, passo)
    val porOpcaoId = aplicadas.mapNotNull { l -> l.opcaoId?.let { it to l } }.toMap()
    val porNome = aplicadas.associateBy { it.nome.trim().lowercase(LOCALE_PT_BR) }
    var atual = cardapio
    for (linha in linhas) {
        // Só grava tamanhos novos ou cujo contador a pessoa tocou: não corta limite antigo pelo teto de hoje.
        if (linha.opcaoId != null && linha.chave !in saboresTocados) continue
        val qtd = saboresPorChave[linha.chave] ?: continue
        val destino = linha.opcaoId?.let(porOpcaoId::get)
            ?: linha.nome.trim().lowercase(LOCALE_PT_BR).takeIf { it.isNotEmpty() }?.let(porNome::get)
        val tamId = destino?.opcaoId ?: continue
        atual = atual.comQuantas(saboresId, tamId, qtd)
    }
    return atual
}

private fun aceitaDoisOuMaisSabores(etapa: Etapa?, tamanhos: List<Pair<OpcaoDaEtapa, OpcaoDaCasa>>): Boolean {
    if (etapa == null) return false
    if (tamanhos.isEmpty()) return etapa.limite.max >= 2
    return tamanhos.any { (tamOp, _) -> (etapa.limitePorTamanho[tamOp.id] ?: etapa.limite).max >= 2 }
}

private fun erroEstaEmCampoVisivel(
    falta: ResultadoDaFicha.Falta?,
    passo: PassoDaFicha,
    linhas: List<LinhaDaFicha>,
    tamanhos: List<Pair<OpcaoDaEtapa, OpcaoDaCasa>>,
    mostrarLinhasOpcoes: Boolean,
    vemTudo: Boolean,
    opcoesPorTamanho: Boolean,
): Boolean {
    if (falta == null || falta.chave.isEmpty()) return false
    if (passo is PassoDaFicha.Quantas) return false
    if (passo is PassoDaFicha.Opcoes && !mostrarLinhasOpcoes) return false
    if (linhas.none { it.chave == falta.chave }) return false
    if (falta.noNome) return true
    return when (passo) {
        is PassoDaFicha.Tamanhos -> passo.comPreco && falta.tamanhoId.isNullOrEmpty()
        is PassoDaFicha.Opcoes -> when {
            passo.podeVirTudo && vemTudo -> false
            opcoesPorTamanho -> tamanhos.any { it.first.id == falta.tamanhoId }
            else -> falta.tamanhoId.isNullOrEmpty()
        }
        is PassoDaFicha.Sabores -> when {
            !passo.comPreco -> false
            tamanhos.isEmpty() -> falta.tamanhoId.isNullOrEmpty()
            else -> tamanhos.any { it.first.id == falta.tamanhoId }
        }
        is PassoDaFicha.Quantas -> false
    }
}

private fun chavesDeRolagem(erroNomeItem: String?, falta: ResultadoDaFicha.Falta?): Array<String> = when {
    erroNomeItem != null -> arrayOf(CHAVE_POS_NOME_ITEM)
    falta == null -> emptyArray()
    falta.chave.isEmpty() -> arrayOf(CHAVE_POS_AVISO_GERAL)
    falta.noNome -> arrayOf("nome:${falta.chave}", "linha:${falta.chave}", CHAVE_POS_AVISO_GERAL)
    else -> arrayOf("preco:${falta.chave}:${falta.tamanhoId.orEmpty()}", "linha:${falta.chave}", CHAVE_POS_AVISO_GERAL)
}

private fun rotuloSalvarProduto(nome: String): String {
    val limpo = nome.trim()
    if (limpo.isEmpty() || limpo.length > 15 || limpo.any(Char::isWhitespace)) return "Salvar"
    if (limpo.lowercase(LOCALE_PT_BR) in NOMES_GENERICOS) return "Salvar"
    val ajustado = if (limpo.length > 1 && limpo[1].isLowerCase()) {
        limpo.replaceFirstChar { it.lowercase(LOCALE_PT_BR) }
    } else {
        limpo
    }
    return "Salvar $ajustado"
}

private fun noNumero(nome: String, quantos: Int): String {
    val primeira = nome.substringBefore(' ').let { palavra ->
        if (palavra.length > 1 && palavra[1].isLowerCase()) palavra.replaceFirstChar { it.lowercase(LOCALE_PT_BR) } else palavra
    }
    val resto = nome.drop(nome.substringBefore(' ').length)
    val regras = if (quantos == 1) {
        listOf("ões" to "ão", "ães" to "ão", "ais" to "al", "ores" to "or", "ens" to "em", "s" to "")
    } else {
        listOf(
            "s" to "s", "ão" to "ões", "al" to "ais", "m" to "ns", "r" to "res",
            "z" to "zes", "a" to "as", "e" to "es", "i" to "is", "o" to "os", "u" to "us",
        )
    }
    val ajustada = regras.firstOrNull { primeira.endsWith(it.first) }
        ?.let { primeira.dropLast(it.first.length) + it.second }
        ?: primeira
    return ajustada + resto
}
