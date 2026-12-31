package com.barberflow.app.restaurante.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.Contem
import com.barberflow.app.cardapio.Dias
import com.barberflow.app.cardapio.Etapa
import com.barberflow.app.cardapio.Ingrediente
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.Limite
import com.barberflow.app.cardapio.LinhaDaFicha
import com.barberflow.app.cardapio.MAX_ETAPAS
import com.barberflow.app.cardapio.MAX_OPCOES
import com.barberflow.app.cardapio.OndeFicaOPreco
import com.barberflow.app.cardapio.PassoDaFicha
import com.barberflow.app.cardapio.ResultadoDaFicha
import com.barberflow.app.cardapio.TipoEtapa
import com.barberflow.app.cardapio.aplicarLinhas
import com.barberflow.app.cardapio.comEtapa
import com.barberflow.app.cardapio.comNome
import com.barberflow.app.cardapio.comPreco
import com.barberflow.app.cardapio.conferir
import com.barberflow.app.cardapio.faltaPrecoNoItem
import com.barberflow.app.cardapio.linhasDaFicha
import com.barberflow.app.cardapio.mensagemDoProblema
import com.barberflow.app.cardapio.passosDoItem
import com.barberflow.app.cardapio.precoCurto
import com.barberflow.app.cardapio.quantasDoPasso
import com.barberflow.app.cardapio.semEtapa
import com.barberflow.app.cardapio.textoDoPasso
import com.barberflow.app.cardapio.textoDosDias
import com.barberflow.app.messaging.safeTake
import com.barberflow.app.ui.AoLadoOuEmbaixo
import com.barberflow.app.ui.DialogoConfirmarApagar
import java.util.Locale

private val LOCALE_PT_BR_EDITAR: Locale = Locale.forLanguageTag("pt-BR")
private val FormaCartaoEditar = RoundedCornerShape(16.dp)
private val FormaQuadradoEditar = RoundedCornerShape(6.dp)
private val FormaLinhaAlergia = RoundedCornerShape(12.dp)

private const val MAX_NOME_PRODUTO = 80
private const val MAX_DESCRICAO_PRODUTO = 240
private const val MAX_NOME_OPCAO_EDITAR = 60
private const val ESCALA_EMPILHAR_ADICIONAL = 1.3f
private const val ESCALA_EMPILHAR_INGREDIENTE = 1.5f
private const val TRAVA_TOQUE_COPIAR_MS = 250L

private val DIAS_BOLINHAS: List<Triple<Int, String, String>> = listOf(
    Triple(1, "S", "Segunda"),
    Triple(2, "T", "Terça"),
    Triple(3, "Q", "Quarta"),
    Triple(4, "Q", "Quinta"),
    Triple(5, "S", "Sexta"),
    Triple(6, "S", "Sábado"),
    Triple(7, "D", "Domingo"),
)

private val NOMES_ETAPA_ADICIONAIS = setOf("adicionais", "adicional", "adicionais pagos", "extras")

private data class LinhaRetiravel(
    val chave: String,
    val idOriginal: String?,
    val nome: String,
)

private data class DesfazerAdicional(
    val indice: Int,
    val linha: LinhaDaFicha,
)

private data class DesfazerRetiravel(
    val indice: Int,
    val linha: LinhaRetiravel,
)

private val ContemCompletarSaver: Saver<Set<Contem>, Any> = listSaver<Set<Contem>, String>(
    save = { conjunto -> conjunto.map { it.name } },
    restore = { lista -> lista.mapNotNull { runCatching { Contem.valueOf(it) }.getOrNull() }.toSet() },
)

private fun codificarLinhaFicha(destino: MutableList<String>, linha: LinhaDaFicha) {
    destino.add(linha.chave)
    destino.add(linha.opcaoId.orEmpty())
    destino.add(linha.nome)
    destino.add(linha.precos.size.toString())
    for ((tam, cents) in linha.precos) {
        destino.add(tam)
        destino.add(cents?.toString().orEmpty())
    }
}

private fun decodificarLinhaFicha(lista: List<String>, inicio: Int): Pair<LinhaDaFicha, Int>? {
    if (inicio + 3 >= lista.size) return null
    val chave = lista[inicio]
    val opcaoId = lista[inicio + 1].ifEmpty { null }
    val nome = lista[inicio + 2]
    val qtdPrecos = lista[inicio + 3].toIntOrNull() ?: return null
    var cursor = inicio + 4
    val precos = LinkedHashMap<String, Long?>(qtdPrecos)
    repeat(qtdPrecos) {
        if (cursor + 1 >= lista.size) return null
        val tam = lista[cursor]
        val bruto = lista[cursor + 1]
        precos[tam] = if (bruto.isEmpty()) null else bruto.toLongOrNull()
        cursor += 2
    }
    return LinhaDaFicha(chave = chave, opcaoId = opcaoId, nome = nome, precos = precos) to cursor
}

private val LinhasFichaSaver: Saver<List<LinhaDaFicha>, Any> = listSaver<List<LinhaDaFicha>, String>(
    save = { linhas ->
        buildList {
            for (linha in linhas) codificarLinhaFicha(this, linha)
        }
    },
    restore = { flat ->
        val saida = mutableListOf<LinhaDaFicha>()
        var cursor = 0
        while (cursor < flat.size) {
            val par = decodificarLinhaFicha(flat, cursor) ?: break
            saida.add(par.first)
            cursor = par.second
        }
        saida
    },
)

private val DesfazerAdicionalSaver: Saver<DesfazerAdicional?, Any> = listSaver<DesfazerAdicional?, String>(
    save = { d ->
        if (d == null) {
            emptyList()
        } else {
            buildList {
                add(d.indice.toString())
                codificarLinhaFicha(this, d.linha)
            }
        }
    },
    restore = { flat ->
        if (flat.isEmpty()) {
            null
        } else {
            val indice = flat[0].toIntOrNull() ?: return@listSaver null
            val par = decodificarLinhaFicha(flat, 1) ?: return@listSaver null
            DesfazerAdicional(indice, par.first)
        }
    },
)

private val LinhasRetiravelSaver: Saver<List<LinhaRetiravel>, Any> = listSaver<List<LinhaRetiravel>, String>(
    save = { lista -> lista.flatMap { listOf(it.chave, it.idOriginal.orEmpty(), it.nome) } },
    restore = { flat ->
        flat.chunked(3).mapNotNull { trio ->
            if (trio.size == 3) LinhaRetiravel(trio[0], trio[1].ifEmpty { null }, trio[2]) else null
        }
    },
)

private val DesfazerRetiravelSaver: Saver<DesfazerRetiravel?, Any> = listSaver<DesfazerRetiravel?, String>(
    save = { d ->
        if (d == null) {
            emptyList()
        } else {
            listOf(d.indice.toString(), d.linha.chave, d.linha.idOriginal.orEmpty(), d.linha.nome)
        }
    },
    restore = { flat ->
        if (flat.size < 4) {
            null
        } else {
            val indice = flat[0].toIntOrNull() ?: return@listSaver null
            DesfazerRetiravel(indice, LinhaRetiravel(flat[1], flat[2].ifEmpty { null }, flat[3]))
        }
    },
)

private val FaltaCompletarSaver: Saver<ResultadoDaFicha.Falta?, Any> = listSaver<ResultadoDaFicha.Falta?, String>(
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

@Composable
internal fun EditarProduto(
    rascunho: CardapioDaCasa,
    itemId: String,
    mudou: Boolean,
    ocupado: Boolean,
    onMudar: (CardapioDaCasa) -> Unit,
    onPasso: (PassoDaFicha) -> Unit,
    onCompletar: () -> Unit,
    onPerguntas: () -> Unit,
    onCopiar: () -> Unit,
    onApagar: () -> Unit,
    onSalvar: () -> Unit,
    onVoltar: () -> Unit,
    modifier: Modifier = Modifier,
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
            modifier = modifier
                .fillMaxSize()
                .background(cores.background),
        )
        return
    }

    val passos = remember(rascunho, itemId) { passosDoItem(rascunho, itemId) }
    val linhasPassos = remember(rascunho, itemId, passos) {
        passos.map { passo ->
            val texto = textoDoPasso(rascunho, passo)
            Triple(passo, texto.linhaNoEditar, resumoDoPasso(rascunho, itemId, passo))
        }
    }
    val subtituloCompletar = remember(rascunho, item) { resumoCompletar(rascunho, item) }

    // Base de entrada para recalcular +18 ao digitar sem travar em prefixos como "Rum" em "Rump steak".
    val nomeAoAbrir = rememberSaveable(itemId) { item.nome }
    val alcoolAoAbrir = rememberSaveable(itemId) { item.alcool }

    var erroNome by rememberSaveable(itemId) { mutableStateOf<String?>(null) }
    var erroPreco by rememberSaveable(itemId) { mutableStateOf<String?>(null) }
    var erroGeral by rememberSaveable(itemId) { mutableStateOf<String?>(null) }
    var confirmarApagar by rememberSaveable(itemId) { mutableStateOf(false) }
    var confirmarSaida by rememberSaveable(itemId) { mutableStateOf(false) }
    var enviandoSalvar by remember { mutableStateOf(false) }
    var ultimoToqueCopiar by remember { mutableLongStateOf(-TRAVA_TOQUE_COPIAR_MS) }

    LaunchedEffect(enviandoSalvar, ocupado) {
        if (enviandoSalvar && !ocupado) enviandoSalvar = false
    }

    fun atualizarItem(transformar: (Item) -> Item) {
        if (ocupado) return
        val novo = rascunho.copy(
            itens = rascunho.itens.map { atual -> if (atual.id == itemId) transformar(atual) else atual },
        )
        onMudar(novo)
    }

    fun tentarVoltar() {
        if (ocupado) return
        if (mudou) confirmarSaida = true else onVoltar()
    }

    fun tentarSalvar() {
        if (ocupado || enviandoSalvar) return
        if (item.nome.trim().isEmpty()) {
            erroNome = "Coloque um nome."
            return
        }
        if (faltaPrecoNoItem(rascunho, itemId)) {
            erroPreco = "Falta o preço."
            return
        }
        val primeiro = conferir(rascunho).firstOrNull()
        if (primeiro != null) {
            erroGeral = mensagemDoProblema(primeiro)
            return
        }
        erroNome = null
        erroPreco = null
        erroGeral = null
        enviandoSalvar = true
        onSalvar()
    }

    fun clicarCopiar() {
        if (ocupado) return
        val agora = SystemClock.uptimeMillis()
        if (agora - ultimoToqueCopiar < TRAVA_TOQUE_COPIAR_MS) return
        ultimoToqueCopiar = agora
        onCopiar()
    }

    Box(modifier = modifier.fillMaxSize()) {
        TelaDeCadastro(
            titulo = tituloEditarProduto(item.nome),
            onVoltar = ::tentarVoltar,
            botao = "Salvar",
            ocupado = ocupado,
            onBotao = ::tentarSalvar,
        ) {
            BackHandler(enabled = true) { tentarVoltar() }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CampoDeTexto(
                    rotulo = "Nome",
                    valor = item.nome,
                    onMudar = { valor ->
                        erroNome = null
                        erroGeral = null
                        val limpo = safeTake(valor.replace('\n', ' ').replace('\r', ' '), MAX_NOME_PRODUTO)
                        atualizarItem { it.copy(nome = nomeAoAbrir, alcool = alcoolAoAbrir).comNome(limpo) }
                    },
                    habilitado = !ocupado,
                    modifier = Modifier.fillMaxWidth(),
                    erro = erroNome,
                    maximo = MAX_NOME_PRODUTO,
                )

                if (item.ondeFicaOPreco == OndeFicaOPreco.ITEM) {
                    CampoDePreco(
                        chave = "editar-preco-$itemId",
                        rotulo = "Preço",
                        valorCents = item.precoCents,
                        onCentavosChange = { cents ->
                            if (ocupado) return@CampoDePreco
                            erroPreco = null
                            erroGeral = null
                            onMudar(rascunho.comPreco(itemId, null, null, cents))
                        },
                        habilitado = !ocupado,
                        modifier = Modifier.fillMaxWidth(),
                        dica = "ex.: 22,00",
                        erro = erroPreco,
                    )

                    CampoDeTexto(
                        rotulo = "O que vem nele (se quiser)",
                        valor = item.descricao,
                        onMudar = { valor ->
                            erroGeral = null
                            atualizarItem { it.copy(descricao = safeTake(valor, MAX_DESCRICAO_PRODUTO)) }
                        },
                        habilitado = !ocupado,
                        modifier = Modifier.fillMaxWidth(),
                        maximo = MAX_DESCRICAO_PRODUTO,
                        linhas = 3,
                    )
                }

                val mensagemGeral = erroGeral
                if (mensagemGeral != null) {
                    Text(
                        text = mensagemGeral,
                        style = MaterialTheme.typography.bodyMedium,
                        color = cores.error,
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { liveRegion = LiveRegionMode.Assertive },
                    )
                }

                for ((passo, tituloLinha, resumo) in linhasPassos) {
                    CartaoLinhaEditar(
                        titulo = tituloLinha,
                        subtitulo = resumo.ifEmpty { null },
                        habilitado = !ocupado,
                        onClick = { if (!ocupado) onPasso(passo) },
                    )
                }

                CartaoLinhaEditar(
                    titulo = "Alergia, dias e adicionais pagos",
                    subtitulo = subtituloCompletar,
                    habilitado = !ocupado,
                    onClick = { if (!ocupado) onCompletar() },
                )

                CartaoLinhaEditar(
                    titulo = "Perguntas ao cliente",
                    subtitulo = "Ordem, grupos e outras regras",
                    habilitado = !ocupado,
                    onClick = { if (!ocupado) onPerguntas() },
                )

                CartaoLinhaEditar(
                    titulo = "Criar outro parecido",
                    subtitulo = "Copia este para você mudar",
                    habilitado = !ocupado,
                    onClick = ::clicarCopiar,
                )

                CartaoLinhaEditar(
                    titulo = "Apagar de vez",
                    subtitulo = "Pergunta antes de apagar",
                    habilitado = !ocupado,
                    destrutivo = true,
                    onClick = { if (!ocupado) confirmarApagar = true },
                )
            }
        }
    }

    if (confirmarApagar) {
        val nomeProduto = item.nome.trim().ifEmpty { "produto" }
        DialogoConfirmarApagar(
            titulo = "Apagar $nomeProduto?",
            texto = "Este produto sai do cardápio.",
            botao = "Apagar",
            cancelar = "Não apagar",
            habilitado = !ocupado,
            onCancelar = { confirmarApagar = false },
            onConfirmar = {
                if (!confirmarApagar || ocupado) return@DialogoConfirmarApagar
                confirmarApagar = false
                onApagar()
            },
        )
    }

    if (confirmarSaida) {
        DialogoSairSemSalvarEditar(
            onContinuar = { confirmarSaida = false },
            onSair = {
                if (!confirmarSaida || ocupado) return@DialogoSairSemSalvarEditar
                confirmarSaida = false
                onVoltar()
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CompletarProduto(
    rascunho: CardapioDaCasa,
    itemId: String,
    novoId: () -> String,
    ocupado: Boolean,
    onMudar: (CardapioDaCasa) -> Unit,
    onSalvar: () -> Unit,
    onVoltar: () -> Unit,
    modifier: Modifier = Modifier,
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
            modifier = modifier
                .fillMaxSize()
                .background(cores.background),
        )
        return
    }

    val categoria = remember(rascunho.categorias, item.categoriaId) {
        rascunho.categorias.firstOrNull { it.id == item.categoriaId }
    }
    val etapaAdicionais = remember(rascunho.etapas, itemId) { etapaDeAdicionais(rascunho, itemId) }
    val podeTerAdicionais = remember(rascunho.etapas, itemId, categoria?.variosDeUmaVez, etapaAdicionais?.id) {
        categoria?.variosDeUmaVez != true &&
            (etapaAdicionais != null || rascunho.etapas.count { it.itemId == itemId && it.ativa } < MAX_ETAPAS)
    }
    val nomesDeTamanho = remember(rascunho.etapas, rascunho.opcoes, rascunho.lista, itemId) {
        val listaPorId = rascunho.lista.associateBy { it.id }
        val etapasTam = rascunho.etapas
            .filter { it.itemId == itemId && it.tipo == TipoEtapa.TAMANHO }
            .mapTo(HashSet()) { it.id }
        rascunho.opcoes
            .filter { it.etapaId in etapasTam }
            .mapNotNull { op -> listaPorId[op.opcaoDaCasaId]?.nome?.trim()?.let { op.id to it } }
            .toMap()
    }
    val adicionaisIniciais = remember(rascunho, etapaAdicionais?.id) {
        if (etapaAdicionais == null) {
            emptyList()
        } else {
            linhasDaFicha(
                rascunho,
                PassoDaFicha.Opcoes(
                    etapaId = etapaAdicionais.id,
                    pago = true,
                    podeVirTudo = false,
                    podeNaoTer = false,
                ),
            ).map { linha -> if (linha.precos.isEmpty()) linha.copy(precos = mapOf("" to null)) else linha }
        }
    }

    var alergiaAberta by rememberSaveable(itemId) { mutableStateOf(item.contem.isNotEmpty()) }
    // "Não" já marcado pareceria resposta da dona, e ela ainda não respondeu.
    var disseQueNaoTem by rememberSaveable(itemId) { mutableStateOf(false) }
    var contemEditado by rememberSaveable(itemId, stateSaver = ContemCompletarSaver) {
        mutableStateOf(item.contem)
    }

    var adicionais by rememberSaveable(itemId, stateSaver = LinhasFichaSaver) {
        mutableStateOf(adicionaisIniciais)
    }
    var proximoChaveAdic by rememberSaveable(itemId) { mutableIntStateOf(0) }
    var adicionaisMudou by rememberSaveable(itemId) { mutableStateOf(false) }
    var desfazerAdicional by rememberSaveable(itemId, stateSaver = DesfazerAdicionalSaver) {
        mutableStateOf(null)
    }
    var faltaAdicional by rememberSaveable(itemId, stateSaver = FaltaCompletarSaver) {
        mutableStateOf(null)
    }

    var retiraveis by rememberSaveable(itemId, stateSaver = LinhasRetiravelSaver) {
        mutableStateOf(
            item.retiraveis.mapIndexed { i, ing ->
                LinhaRetiravel(chave = "ret-$i-${ing.id}", idOriginal = ing.id, nome = ing.nome)
            },
        )
    }
    var proximoChaveRet by rememberSaveable(itemId) { mutableIntStateOf(0) }
    var desfazerRetiravel by rememberSaveable(itemId, stateSaver = DesfazerRetiravelSaver) {
        mutableStateOf(null)
    }
    var erroRetiravelChave by rememberSaveable(itemId) { mutableStateOf<String?>(null) }
    var erroRetiravelMsg by rememberSaveable(itemId) { mutableStateOf<String?>(null) }

    var dias by rememberSaveable(itemId, stateSaver = DiasSetSaver) { mutableStateOf(item.dias.iso) }
    var avisoUltimoDia by rememberSaveable(itemId) { mutableStateOf(false) }
    var alcool by rememberSaveable(itemId) { mutableStateOf(item.alcool) }

    var erroAlergia by rememberSaveable(itemId) { mutableStateOf(false) }
    var erroAlergiaSeq by remember { mutableIntStateOf(0) }
    val scrollState = rememberScrollState()
    LaunchedEffect(erroAlergiaSeq) {
        if (erroAlergiaSeq > 0) scrollState.animateScrollTo(0)
    }

    var erroGeral by rememberSaveable(itemId) { mutableStateOf<String?>(null) }
    var confirmarSaida by rememberSaveable(itemId) { mutableStateOf(false) }
    var enviandoSalvar by remember { mutableStateOf(false) }

    LaunchedEffect(enviandoSalvar, ocupado) {
        if (enviandoSalvar && !ocupado) enviandoSalvar = false
    }

    val empilharAdicional = LocalDensity.current.fontScale >= ESCALA_EMPILHAR_ADICIONAL
    val empilharIngrediente = LocalDensity.current.fontScale >= ESCALA_EMPILHAR_INGREDIENTE

    val contemFinal = if (alergiaAberta) contemEditado else emptySet()
    val mudouLocal = remember(
        contemFinal,
        item.contem,
        dias,
        item.dias.iso,
        alcool,
        item.alcool,
        adicionais,
        adicionaisIniciais,
        adicionaisMudou,
        retiraveis,
        item.retiraveis,
    ) {
        val adicionaisEfetivos = adicionais.filterNot { linhaNovaVazia(it) }
        val retiraveisEfetivos = retiraveis.filterNot { it.idOriginal == null && it.nome.isBlank() }
        val retiraveisAntes = item.retiraveis.map { it.id to it.nome.trim() }
        val retiraveisDepois = retiraveisEfetivos.map { it.idOriginal to it.nome.trim() }
        contemFinal != item.contem ||
            dias != item.dias.iso ||
            alcool != item.alcool ||
            (adicionaisMudou && adicionaisEfetivos != adicionaisIniciais) ||
            retiraveisDepois != retiraveisAntes
    }

    fun tentarVoltar() {
        if (ocupado) return
        if (mudouLocal) confirmarSaida = true else onVoltar()
    }

    fun tentarSalvar() {
        if (ocupado || enviandoSalvar) return

        if (alergiaAberta && contemEditado.isEmpty()) {
            erroAlergia = true
            erroAlergiaSeq += 1
            return
        }
        erroAlergia = false

        // 1. Validar retiraveis (linhas em branco somem; nome repetido trava no campo).
        val vistosRet = HashSet<String>()
        val retiraveisFinais = mutableListOf<Ingrediente>()
        for (linha in retiraveis) {
            val limpo = safeTake(linha.nome.trim().replace(Regex("[\r\n]+"), " "), MAX_NOME_OPCAO_EDITAR)
            if (limpo.isEmpty()) continue
            val chaveNorm = limpo.lowercase(LOCALE_PT_BR_EDITAR)
            if (!vistosRet.add(chaveNorm)) {
                erroRetiravelChave = linha.chave
                erroRetiravelMsg = "Já está na lista."
                return
            }
            retiraveisFinais.add(Ingrediente(linha.idOriginal ?: novoId(), limpo))
        }
        erroRetiravelChave = null
        erroRetiravelMsg = null

        var atualizado = rascunho.copy(
            itens = rascunho.itens.map { atual ->
                if (atual.id != itemId) {
                    atual
                } else {
                    atual.copy(
                        contem = contemFinal,
                        dias = Dias(dias),
                        alcool = alcool,
                        retiraveis = retiraveisFinais,
                    )
                }
            },
        )

        // 2. Aplicar adicionais pagos apenas se o usuário mexeu neles.
        if (podeTerAdicionais && adicionaisMudou) {
            val semNome = adicionais.firstOrNull { linha ->
                linha.nome.trim().isEmpty() && (linha.opcaoId != null || linha.precos.values.any { it != null })
            }
            if (semNome != null) {
                faltaAdicional = ResultadoDaFicha.Falta(
                    chave = semNome.chave,
                    tamanhoId = null,
                    noNome = true,
                    mensagem = if (semNome.opcaoId != null) "Coloque o nome ou toque em Tirar." else "Coloque o nome do adicional.",
                )
                return
            }

            val linhasValidas = adicionais.filterNot { linhaNovaVazia(it) }
            if (etapaAdicionais == null) {
                if (linhasValidas.isNotEmpty()) {
                    var criadaId: String? = null
                    val comEtapa = atualizado.comEtapa(
                        itemId = itemId,
                        tipo = TipoEtapa.ESCOLHA,
                        nome = "adicionais",
                        limite = Limite(0, maxOf(linhasValidas.size, 5).coerceAtMost(MAX_OPCOES)),
                    ) { novoId().also { criadaId = it } }
                    val etapaId = criadaId
                    if (etapaId != null) {
                        val passo = PassoDaFicha.Opcoes(
                            etapaId = etapaId,
                            pago = true,
                            podeVirTudo = false,
                            podeNaoTer = false,
                        )
                        when (val res = aplicarLinhas(comEtapa, passo, linhasValidas, novoId)) {
                            is ResultadoDaFicha.Falta -> {
                                faltaAdicional = res
                                return
                            }
                            is ResultadoDaFicha.Pronto -> atualizado = res.cardapio
                        }
                    }
                }
            } else {
                val baseEtapa = if (linhasValidas.isNotEmpty() && !etapaAdicionais.ativa) {
                    atualizado.copy(
                        etapas = atualizado.etapas.map { e ->
                            if (e.id == etapaAdicionais.id) e.copy(ativa = true) else e
                        },
                    )
                } else {
                    atualizado
                }
                val passo = PassoDaFicha.Opcoes(
                    etapaId = etapaAdicionais.id,
                    pago = true,
                    podeVirTudo = false,
                    podeNaoTer = false,
                )
                when (val res = aplicarLinhas(baseEtapa, passo, linhasValidas, novoId)) {
                    is ResultadoDaFicha.Falta -> {
                        faltaAdicional = res
                        return
                    }
                    is ResultadoDaFicha.Pronto -> {
                        val apos = res.cardapio
                        atualizado = if (linhasValidas.isEmpty() && apos.opcoes.none { it.etapaId == etapaAdicionais.id }) {
                            apos.semEtapa(etapaAdicionais.id)
                        } else {
                            apos
                        }
                    }
                }
            }
        }

        val primeiro = conferir(atualizado).firstOrNull()
        if (primeiro != null) {
            erroGeral = mensagemDoProblema(primeiro)
            return
        }

        faltaAdicional = null
        erroGeral = null
        if (atualizado != rascunho) onMudar(atualizado)
        enviandoSalvar = true
        onSalvar()
    }

    val faltaAdicAtual = faltaAdicional
    val faltaAdicEmCampo = remember(faltaAdicAtual, adicionais) {
        if (faltaAdicAtual == null) {
            false
        } else {
            adicionais.any { l ->
                l.chave == faltaAdicAtual.chave &&
                    (faltaAdicAtual.noNome || faltaAdicAtual.tamanhoId.orEmpty() in l.precos)
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        TelaDeCadastro(
            titulo = tituloCompletarProduto(item.nome),
            onVoltar = ::tentarVoltar,
            botao = "Salvar",
            ocupado = ocupado,
            onBotao = ::tentarSalvar,
            scrollState = scrollState,
        ) {
            BackHandler(enabled = true) { tentarVoltar() }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                val mensagemGeral = erroGeral
                if (mensagemGeral != null) {
                    Text(
                        text = mensagemGeral,
                        style = MaterialTheme.typography.bodyMedium,
                        color = cores.error,
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { liveRegion = LiveRegionMode.Assertive },
                    )
                }

                // 1. Alergia (Contem)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Tem algo que dá alergia?",
                        style = MaterialTheme.typography.titleLarge,
                        color = cores.onSurface,
                        modifier = Modifier.semantics { heading() },
                    )
                    DoisBotoes(
                        primeiro = "Não",
                        segundo = "Sim",
                        escolhido = if (alergiaAberta) 1 else if (disseQueNaoTem) 0 else null,
                        habilitado = !ocupado,
                        onEscolher = { idx ->
                            if (ocupado) return@DoisBotoes
                            if (idx == 0) {
                                alergiaAberta = false
                                disseQueNaoTem = true
                                contemEditado = emptySet()
                                erroAlergia = false
                            } else {
                                alergiaAberta = true
                            }
                        },
                    )
                    if (erroAlergia) {
                        Text(
                            text = "Marque o que tem.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = cores.error,
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics { liveRegion = LiveRegionMode.Assertive },
                        )
                    }
                    if (alergiaAberta) {
                        Surface(
                            shape = FormaCartaoEditar,
                            color = cores.surface,
                            border = BorderStroke(1.dp, cores.outlineVariant),
                            shadowElevation = 0.dp,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                            ) {
                                for (alvo in Contem.entries) {
                                    val marcado = alvo in contemEditado
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .clip(FormaLinhaAlergia)
                                            .toggleable(
                                                value = marcado,
                                                enabled = !ocupado,
                                                role = Role.Checkbox,
                                                onValueChange = {
                                                    contemEditado = if (marcado) contemEditado - alvo else contemEditado + alvo
                                                    erroAlergia = false
                                                },
                                            )
                                            .padding(horizontal = 8.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        QuadradoAlergia(marcado = marcado)
                                        Text(
                                            text = rotuloAlergia(alvo),
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = if (!ocupado) cores.onSurface else cores.onSurfaceVariant,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 2. Adicionais pagos (linhas nome + preço)
                if (podeTerAdicionais) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "Adicionais pagos",
                            style = MaterialTheme.typography.titleLarge,
                            color = cores.onSurface,
                            modifier = Modifier.semantics { heading() },
                        )

                        if (faltaAdicAtual != null && !faltaAdicEmCampo) {
                            Text(
                                text = faltaAdicAtual.mensagem,
                                style = MaterialTheme.typography.bodyMedium,
                                color = cores.error,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics { liveRegion = LiveRegionMode.Assertive },
                            )
                        }

                        adicionais.forEachIndexed { indice, linha ->
                            CartaoAdicionalPago(
                                itemId = itemId,
                                linha = linha,
                                nomesDeTamanho = nomesDeTamanho,
                                falta = faltaAdicAtual,
                                habilitado = !ocupado,
                                empilhar = empilharAdicional,
                                onMudarNome = { novoNome ->
                                    if (ocupado) return@CartaoAdicionalPago
                                    val limpo = safeTake(novoNome.replace('\n', ' ').replace('\r', ' '), MAX_NOME_OPCAO_EDITAR)
                                    faltaAdicional = null
                                    erroGeral = null
                                    adicionaisMudou = true
                                    adicionais = adicionais.map { if (it.chave == linha.chave) it.copy(nome = limpo) else it }
                                },
                                onMudarPreco = { tamChave, cents ->
                                    if (ocupado) return@CartaoAdicionalPago
                                    faltaAdicional = null
                                    erroGeral = null
                                    adicionaisMudou = true
                                    adicionais = adicionais.map { atual ->
                                        if (atual.chave != linha.chave) {
                                            atual
                                        } else {
                                            val novos = LinkedHashMap(atual.precos)
                                            novos[tamChave] = cents
                                            atual.copy(precos = novos)
                                        }
                                    }
                                },
                                onTirar = {
                                    if (ocupado) return@CartaoAdicionalPago
                                    faltaAdicional = null
                                    erroGeral = null
                                    adicionaisMudou = true
                                    desfazerAdicional = DesfazerAdicional(indice, linha)
                                    adicionais = adicionais.filterNot { it.chave == linha.chave }
                                },
                            )
                        }

                        val desfazerAdicAtual = desfazerAdicional
                        if (desfazerAdicAtual != null) {
                            FaixaDesfazer(
                                nome = desfazerAdicAtual.linha.nome.trim().ifEmpty { "Adicional" },
                                onDesfazer = {
                                    if (ocupado) return@FaixaDesfazer
                                    val lista = adicionais.toMutableList()
                                    lista.add(desfazerAdicAtual.indice.coerceIn(0, lista.size), desfazerAdicAtual.linha)
                                    adicionais = lista
                                    desfazerAdicional = null
                                },
                            )
                        }

                        BotaoAdicionar(
                            texto = "+ Novo adicional",
                            habilitado = !ocupado && adicionais.size < MAX_OPCOES,
                            onClick = {
                                if (ocupado || adicionais.size >= MAX_OPCOES) return@BotaoAdicionar
                                val chavesTam = adicionais
                                    .firstOrNull { l -> l.precos.keys.any { it.isNotEmpty() } }
                                    ?.precos
                                    ?.keys
                                    ?.toList()
                                val precosNovos = if (!chavesTam.isNullOrEmpty()) {
                                    LinkedHashMap<String, Long?>(chavesTam.size).apply {
                                        for (t in chavesTam) put(t, null)
                                    }
                                } else {
                                    linkedMapOf("" to null)
                                }
                                adicionaisMudou = true
                                desfazerAdicional = null
                                adicionais = adicionais + LinhaDaFicha(
                                    chave = "novo-adic-${++proximoChaveAdic}",
                                    opcaoId = null,
                                    nome = "",
                                    precos = precosNovos,
                                )
                            },
                        )
                    }
                }

                // 3. O cliente pode pedir sem (linhas de nome)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "O cliente pode pedir sem",
                        style = MaterialTheme.typography.titleLarge,
                        color = cores.onSurface,
                        modifier = Modifier.semantics { heading() },
                    )

                    retiraveis.forEachIndexed { indice, linha ->
                        val erroLinha = if (erroRetiravelChave == linha.chave) erroRetiravelMsg else null
                        val alvoTirar = linha.nome.trim().ifEmpty { "ingrediente" }
                        if (empilharIngrediente) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CampoDeTexto(
                                    rotulo = "Ingrediente",
                                    valor = linha.nome,
                                    onMudar = { valor ->
                                        if (ocupado) return@CampoDeTexto
                                        val limpo = safeTake(valor.replace('\n', ' ').replace('\r', ' '), MAX_NOME_OPCAO_EDITAR)
                                        erroRetiravelChave = null
                                        erroRetiravelMsg = null
                                        retiraveis = retiraveis.map { if (it.chave == linha.chave) it.copy(nome = limpo) else it }
                                    },
                                    habilitado = !ocupado,
                                    modifier = Modifier.fillMaxWidth(),
                                    dica = "ex.: Cebola",
                                    erro = erroLinha,
                                    maximo = MAX_NOME_OPCAO_EDITAR,
                                )
                                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                                    BotaoTirar(
                                        nome = alvoTirar,
                                        habilitado = !ocupado,
                                        onClick = {
                                            if (ocupado) return@BotaoTirar
                                            erroRetiravelChave = null
                                            erroRetiravelMsg = null
                                            desfazerRetiravel = DesfazerRetiravel(indice, linha)
                                            retiraveis = retiraveis.filterNot { it.chave == linha.chave }
                                        },
                                    )
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CampoDeTexto(
                                    rotulo = "Ingrediente",
                                    valor = linha.nome,
                                    onMudar = { valor ->
                                        if (ocupado) return@CampoDeTexto
                                        val limpo = safeTake(valor.replace('\n', ' ').replace('\r', ' '), MAX_NOME_OPCAO_EDITAR)
                                        erroRetiravelChave = null
                                        erroRetiravelMsg = null
                                        retiraveis = retiraveis.map { if (it.chave == linha.chave) it.copy(nome = limpo) else it }
                                    },
                                    habilitado = !ocupado,
                                    modifier = Modifier.weight(1f),
                                    dica = "ex.: Cebola",
                                    erro = erroLinha,
                                    maximo = MAX_NOME_OPCAO_EDITAR,
                                )
                                BotaoTirar(
                                    nome = alvoTirar,
                                    habilitado = !ocupado,
                                    onClick = {
                                        if (ocupado) return@BotaoTirar
                                        erroRetiravelChave = null
                                        erroRetiravelMsg = null
                                        desfazerRetiravel = DesfazerRetiravel(indice, linha)
                                        retiraveis = retiraveis.filterNot { it.chave == linha.chave }
                                    },
                                )
                            }
                        }
                    }

                    val desfazerRetAtual = desfazerRetiravel
                    if (desfazerRetAtual != null) {
                        FaixaDesfazer(
                            nome = desfazerRetAtual.linha.nome.trim().ifEmpty { "Ingrediente" },
                            onDesfazer = {
                                if (ocupado) return@FaixaDesfazer
                                val lista = retiraveis.toMutableList()
                                lista.add(desfazerRetAtual.indice.coerceIn(0, lista.size), desfazerRetAtual.linha)
                                retiraveis = lista
                                desfazerRetiravel = null
                            },
                        )
                    }

                    BotaoAdicionar(
                        texto = "+ Novo ingrediente",
                        habilitado = !ocupado,
                        onClick = {
                            if (ocupado) return@BotaoAdicionar
                            desfazerRetiravel = null
                            retiraveis = retiraveis + LinhaRetiravel(
                                chave = "novo-ret-${++proximoChaveRet}",
                                idOriginal = null,
                                nome = "",
                            )
                        },
                    )
                }

                // 4. Dias em que vende (sete bolinhas S T Q Q S S D, nunca fica sem nenhum dia)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Dias em que vende",
                        style = MaterialTheme.typography.titleLarge,
                        color = cores.onSurface,
                        modifier = Modifier.semantics { heading() },
                    )

                    Surface(
                        shape = FormaCartaoEditar,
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
                            val alternarDia: (Int, Boolean) -> Unit = { diaIso, marcado ->
                                if (marcado) {
                                    if (dias.size > 1) {
                                        dias = dias - diaIso
                                        avisoUltimoDia = false
                                    } else {
                                        avisoUltimoDia = true
                                    }
                                } else {
                                    dias = dias + diaIso
                                    avisoUltimoDia = false
                                }
                            }
                            if (empilharAdicional) {
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    for ((diaIso, letra, nomeCompleto) in DIAS_BOLINHAS) {
                                        val marcado = diaIso in dias
                                        BolinhaDia(
                                            letra = letra,
                                            nomeCompleto = nomeCompleto,
                                            marcado = marcado,
                                            habilitado = !ocupado,
                                            compacta = false,
                                            onAlternar = { alternarDia(diaIso, marcado) },
                                        )
                                    }
                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    for ((diaIso, letra, nomeCompleto) in DIAS_BOLINHAS) {
                                        val marcado = diaIso in dias
                                        BolinhaDia(
                                            letra = letra,
                                            nomeCompleto = nomeCompleto,
                                            marcado = marcado,
                                            habilitado = !ocupado,
                                            compacta = true,
                                            onAlternar = { alternarDia(diaIso, marcado) },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                            Text(
                                text = textoDosDias(dias),
                                style = MaterialTheme.typography.bodyMedium,
                                color = cores.onSurfaceVariant,
                            )
                            if (avisoUltimoDia) {
                                Text(
                                    text = "Pelo menos um dia precisa ficar marcado.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cores.error,
                                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                )
                            }
                        }
                    }
                }

                // 5. É bebida alcoólica
                Surface(
                    shape = FormaCartaoEditar,
                    color = cores.surface,
                    border = BorderStroke(1.dp, cores.outlineVariant),
                    shadowElevation = 0.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    AoLadoOuEmbaixo(
                        principal = {
                            Text(
                                text = "É bebida alcoólica",
                                style = MaterialTheme.typography.titleMedium,
                                color = if (!ocupado) cores.onSurface else cores.onSurfaceVariant,
                                modifier = Modifier.padding(end = 12.dp),
                            )
                        },
                        lateral = {
                            Switch(
                                checked = alcool,
                                onCheckedChange = null,
                                enabled = !ocupado,
                                colors = coresDaChaveEditar(),
                            )
                        },
                        vaoEmbaixo = 8.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .clip(FormaCartaoEditar)
                            .toggleable(
                                value = alcool,
                                enabled = !ocupado,
                                role = Role.Switch,
                                onValueChange = { alcool = it },
                            )
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }
        }
    }

    if (confirmarSaida) {
        DialogoSairSemSalvarEditar(
            onContinuar = { confirmarSaida = false },
            onSair = {
                if (!confirmarSaida || ocupado) return@DialogoSairSemSalvarEditar
                confirmarSaida = false
                onVoltar()
            },
        )
    }
}

@Composable
private fun CartaoLinhaEditar(
    titulo: String,
    subtitulo: String?,
    habilitado: Boolean,
    onClick: () -> Unit,
    destrutivo: Boolean = false,
) {
    val cores = MaterialTheme.colorScheme
    val corTitulo = when {
        !habilitado -> cores.onSurfaceVariant
        destrutivo -> cores.error
        else -> cores.onSurface
    }
    val corSeta = when {
        !habilitado -> cores.onSurfaceVariant
        destrutivo -> cores.error
        else -> cores.onSurfaceVariant
    }
    Surface(
        onClick = onClick,
        enabled = habilitado,
        shape = FormaCartaoEditar,
        color = cores.surface,
        border = BorderStroke(1.dp, cores.outlineVariant),
        shadowElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = titulo,
                    style = MaterialTheme.typography.titleMedium,
                    color = corTitulo,
                )
                if (!subtitulo.isNullOrEmpty()) {
                    Text(
                        text = subtitulo,
                        style = MaterialTheme.typography.bodyMedium,
                        color = cores.onSurfaceVariant,
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = corSeta,
            )
        }
    }
}

@Composable
private fun CartaoAdicionalPago(
    itemId: String,
    linha: LinhaDaFicha,
    nomesDeTamanho: Map<String, String>,
    falta: ResultadoDaFicha.Falta?,
    habilitado: Boolean,
    empilhar: Boolean,
    onMudarNome: (String) -> Unit,
    onMudarPreco: (tamanhoChave: String, cents: Long?) -> Unit,
    onTirar: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    val erroNome = falta?.takeIf { it.chave == linha.chave && it.noNome }?.mensagem
    val nomeAlvo = linha.nome.trim().ifEmpty { "adicional" }
    val entradasPreco: List<Pair<String, Long?>> =
        if (linha.precos.isEmpty()) listOf("" to null) else linha.precos.entries.map { it.key to it.value }

    Surface(
        shape = FormaCartaoEditar,
        color = cores.surface,
        border = BorderStroke(1.dp, cores.outlineVariant),
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (empilhar) {
                CampoDeTexto(
                    rotulo = "Nome",
                    valor = linha.nome,
                    onMudar = onMudarNome,
                    habilitado = habilitado,
                    modifier = Modifier.fillMaxWidth(),
                    dica = "ex.: Bacon",
                    erro = erroNome,
                    maximo = MAX_NOME_OPCAO_EDITAR,
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CampoDeTexto(
                        rotulo = "Nome",
                        valor = linha.nome,
                        onMudar = onMudarNome,
                        habilitado = habilitado,
                        modifier = Modifier.weight(1f),
                        dica = "ex.: Bacon",
                        erro = erroNome,
                        maximo = MAX_NOME_OPCAO_EDITAR,
                    )
                    BotaoTirar(
                        nome = nomeAlvo,
                        habilitado = habilitado,
                        onClick = onTirar,
                    )
                }
            }

            for ((tamChave, cents) in entradasPreco) {
                val rotuloPreco = if (tamChave.isEmpty()) "Preço" else nomesDeTamanho[tamChave] ?: tamChave
                val erroPreco = falta?.takeIf {
                    it.chave == linha.chave && !it.noNome && it.tamanhoId.orEmpty() == tamChave
                }?.mensagem
                val descPreco = if (tamChave.isEmpty()) "Preço de $nomeAlvo" else "Preço de $nomeAlvo, $rotuloPreco"
                CampoDePreco(
                    chave = "adic-$itemId-${linha.chave}-$tamChave",
                    rotulo = rotuloPreco,
                    valorCents = cents,
                    onCentavosChange = { onMudarPreco(tamChave, it) },
                    habilitado = habilitado,
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = descPreco },
                    dica = "ex.: 4,00",
                    erro = erroPreco,
                )
            }

            if (empilhar) {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                    BotaoTirar(
                        nome = nomeAlvo,
                        habilitado = habilitado,
                        onClick = onTirar,
                    )
                }
            }
        }
    }
}

@Composable
private fun BolinhaDia(
    letra: String,
    nomeCompleto: String,
    marcado: Boolean,
    habilitado: Boolean,
    compacta: Boolean,
    onAlternar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cores = MaterialTheme.colorScheme
    val fundo = when {
        marcado && habilitado -> cores.primary
        marcado -> cores.primary.copy(alpha = 0.5f)
        else -> cores.surface
    }
    val borda = if (marcado) {
        Modifier
    } else {
        Modifier.border(
            width = 1.dp,
            color = if (habilitado) cores.outline else cores.outlineVariant,
            shape = CircleShape,
        )
    }
    val corLetra = when {
        marcado -> cores.onPrimary
        habilitado -> cores.onSurface
        else -> cores.onSurfaceVariant
    }
    if (compacta) {
        // 7 por linha em 360 dp: divide a largura em 7 mantendo 48 dp de altura no toque e círculo redondo.
        Box(
            modifier = modifier
                .heightIn(min = 48.dp)
                .toggleable(
                    value = marcado,
                    enabled = habilitado,
                    role = Role.Checkbox,
                    onValueChange = { onAlternar() },
                )
                .semantics { contentDescription = nomeCompleto },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(fundo)
                    .then(borda),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = letra,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = corLetra,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    } else {
        Box(
            modifier = modifier
                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                .clip(CircleShape)
                .background(fundo)
                .then(borda)
                .toggleable(
                    value = marcado,
                    enabled = habilitado,
                    role = Role.Checkbox,
                    onValueChange = { onAlternar() },
                )
                .semantics { contentDescription = nomeCompleto },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = letra,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = corLetra,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun QuadradoAlergia(marcado: Boolean) {
    val cores = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(20.dp)
            .clip(FormaQuadradoEditar)
            .then(
                if (marcado) {
                    Modifier.background(cores.primary)
                } else {
                    Modifier.border(1.5.dp, cores.outline, FormaQuadradoEditar)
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

@Composable
private fun coresDaChaveEditar() = SwitchDefaults.colors(
    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
    checkedTrackColor = MaterialTheme.colorScheme.primary,
    checkedBorderColor = MaterialTheme.colorScheme.primary,
    uncheckedThumbColor = MaterialTheme.colorScheme.surface,
    uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant,
    uncheckedBorderColor = MaterialTheme.colorScheme.outline,
    disabledCheckedThumbColor = MaterialTheme.colorScheme.onPrimary,
    disabledCheckedTrackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
    disabledCheckedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
    disabledUncheckedThumbColor = MaterialTheme.colorScheme.surface,
    disabledUncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant,
    disabledUncheckedBorderColor = MaterialTheme.colorScheme.outlineVariant,
)

@Composable
internal fun DialogoSairSemSalvarEditar(
    onContinuar: () -> Unit,
    onSair: () -> Unit,
    titulo: String = "Sair sem salvar?",
    descricao: String = "As mudanças ainda não foram salvas.",
    sair: String = "Sair",
) {
    val cores = MaterialTheme.colorScheme
    DialogoBase(onDismissRequest = onContinuar) {
        Text(
            text = titulo,
            style = MaterialTheme.typography.titleLarge,
            color = cores.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = descricao,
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
            Text(sair, style = MaterialTheme.typography.titleMedium)
        }
    }
}

private fun tituloEditarProduto(nome: String): String {
    val min = nome.trim().lowercase(LOCALE_PT_BR_EDITAR)
    return if (min.isEmpty()) "Editar produto" else "Editar $min"
}

private fun tituloCompletarProduto(nome: String): String {
    val min = nome.trim().lowercase(LOCALE_PT_BR_EDITAR)
    return if (min.isEmpty()) "Completar produto" else "Completar $min"
}

private fun etapaDeAdicionais(c: CardapioDaCasa, itemId: String): Etapa? =
    c.etapas
        .filter { it.itemId == itemId && it.tipo == TipoEtapa.ESCOLHA }
        .firstOrNull { it.nome.trim().lowercase(LOCALE_PT_BR_EDITAR) in NOMES_ETAPA_ADICIONAIS }

private fun linhaNovaVazia(linha: LinhaDaFicha): Boolean =
    linha.opcaoId == null && linha.nome.isBlank() && linha.precos.values.all { it == null }

private fun resumoDoPasso(
    c: CardapioDaCasa,
    itemId: String,
    passo: PassoDaFicha,
): String {
    val linhas = linhasDaFicha(c, passo)
    return when (passo) {
        is PassoDaFicha.Tamanhos -> {
            if (passo.comPreco) precoCurto(c, itemId).ifBlank { resumoNomes(linhas) } else resumoNomes(linhas)
        }
        is PassoDaFicha.Sabores -> resumoNomes(linhas)
        is PassoDaFicha.Opcoes -> {
            val etapa = c.etapas.firstOrNull { it.id == passo.etapaId }
            when {
                etapa != null && !etapa.ativa && etapa.vemTudo -> {
                    val nomes = resumoNomes(linhas)
                    if (nomes.isEmpty()) "Vem tudo" else "Vem tudo · $nomes"
                }
                etapa != null && !etapa.ativa -> "Não tem"
                else -> resumoNomes(linhas)
            }
        }
        is PassoDaFicha.Quantas -> {
            val quantas = quantasDoPasso(c, passo.etapaId)
            when {
                quantas.isEmpty() -> ""
                quantas.size == 1 && quantas[0].tamanhoId == null -> {
                    val max = quantas[0].max
                    if (max == 1) "Escolhe 1" else "Até $max"
                }
                else -> quantas.joinToString(" · ") { "${it.nome}: até ${it.max}" }
            }
        }
    }
}

private fun resumoNomes(linhas: List<LinhaDaFicha>): String {
    val nomes = linhas.map { it.nome.trim() }.filter { it.isNotEmpty() }
    return when {
        nomes.isEmpty() -> ""
        nomes.size <= 3 -> nomes.joinToString(", ")
        else -> "${nomes.take(3).joinToString(", ")} e mais ${nomes.size - 3}"
    }
}

private fun resumoCompletar(c: CardapioDaCasa, item: Item): String {
    val partes = mutableListOf<String>()
    if (item.contem.isNotEmpty()) {
        partes += if (item.contem.size == 1) {
            "Contém ${rotuloAlergia(item.contem.single()).lowercase(LOCALE_PT_BR_EDITAR)}"
        } else {
            "${item.contem.size} alergias"
        }
    }
    if (item.dias != Dias.TODOS) {
        partes += textoDosDias(item.dias.iso)
    }
    val etapaAdic = etapaDeAdicionais(c, item.id)
    val qtdAdic = if (etapaAdic != null && etapaAdic.ativa) {
        c.opcoes.count { it.etapaId == etapaAdic.id && it.ativa }
    } else {
        0
    }
    if (qtdAdic > 0) {
        partes += if (qtdAdic == 1) "1 adicional" else "$qtdAdic adicionais"
    }
    if (item.retiraveis.isNotEmpty()) {
        partes += if (item.retiraveis.size == 1) {
            "Pode tirar ${item.retiraveis.single().nome.trim()}"
        } else {
            "Pode tirar ${item.retiraveis.size}"
        }
    }
    return if (partes.isEmpty()) "Ainda não preencheu" else partes.joinToString(" · ")
}

private fun rotuloAlergia(contem: Contem): String = when (contem) {
    Contem.GLUTEN -> "Glúten"
    Contem.LEITE -> "Leite"
    Contem.OVO -> "Ovo"
    Contem.AMENDOIM -> "Amendoim"
    Contem.CASTANHAS -> "Castanhas"
    Contem.SOJA -> "Soja"
    Contem.PEIXE -> "Peixe"
    Contem.CRUSTACEOS -> "Crustáceos"
}
