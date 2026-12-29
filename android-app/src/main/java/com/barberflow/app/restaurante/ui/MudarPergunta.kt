package com.barberflow.app.restaurante.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.Cents
import com.barberflow.app.cardapio.Dias
import com.barberflow.app.cardapio.Etapa
import com.barberflow.app.cardapio.Ingrediente
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.Limite
import com.barberflow.app.cardapio.MAX_OPCOES
import com.barberflow.app.cardapio.MAX_SABORES
import com.barberflow.app.cardapio.OndeFicaOPreco
import com.barberflow.app.cardapio.OpcaoDaCasa
import com.barberflow.app.cardapio.OpcaoDaEtapa
import com.barberflow.app.cardapio.TipoEtapa
import com.barberflow.app.cardapio.comGrupoDaOpcao
import com.barberflow.app.cardapio.comNomeDaOpcao
import com.barberflow.app.cardapio.comOpcao
import com.barberflow.app.cardapio.comPreco
import com.barberflow.app.cardapio.etapaParaBaixo
import com.barberflow.app.cardapio.etapaParaCima
import com.barberflow.app.cardapio.linhasDasEtapas
import com.barberflow.app.cardapio.precoEm
import com.barberflow.app.cardapio.comAcrescimoPorTamanho
import com.barberflow.app.cardapio.comLimiteUnico
import com.barberflow.app.cardapio.reaproveitaveisEm
import com.barberflow.app.cardapio.umAcrescimoSoApagaPrecos
import com.barberflow.app.cardapio.semEtapa
import com.barberflow.app.cardapio.semOpcao
import com.barberflow.app.cardapio.textoDosDias
import com.barberflow.app.messaging.safeTake
import com.barberflow.app.ui.ladosLivres
import com.barberflow.app.ui.safeBottomBarPadding
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

private val LOCALE_PT_BR: Locale = Locale.forLanguageTag("pt-BR")
private val MARCAS_DIACRITICAS = Regex("\\p{InCombiningDiacriticalMarks}+")
private val REGEX_PREFIXO_REAIS = Regex("^[Rr]\\$[\\s\\u00A0]*")
private val REGEX_MILHAR = Regex("^[1-9][0-9]{0,2}(\\.[0-9]{3})+$")

private val MARGEM_LATERAL = 24.dp
private val FORMA_CARTAO = RoundedCornerShape(20.dp)
private val FORMA_BOTAO_CONTADOR = RoundedCornerShape(12.dp)
private val FORMA_DIALOGO = RoundedCornerShape(24.dp)
private val FORMA_QUADRADO = RoundedCornerShape(6.dp)
private val FORMA_LINHA_TOCAVEL = RoundedCornerShape(12.dp)

private const val ESCALA_EMPILHAR = 1.5f
private const val MAX_NOME = 60
private const val MAX_SUGESTOES = 4

@Composable
internal fun MudarPergunta(
    rascunho: CardapioDaCasa,
    etapaId: String,
    ocupado: Boolean,
    novoId: () -> String,
    onMudar: (CardapioDaCasa) -> Unit,
    onPronto: () -> Unit,
    modifier: Modifier = Modifier,
    hoje: java.time.LocalDate? = null,
) {
    val cores = MaterialTheme.colorScheme
    val onProntoAtual by rememberUpdatedState(onPronto)
    var saiuPorSumir by remember(etapaId) { mutableStateOf(false) }

    val etapa = rascunho.etapas.firstOrNull { it.id == etapaId }
    val item = etapa?.let { e -> rascunho.itens.firstOrNull { it.id == e.itemId } }

    if (etapa == null || item == null) {
        LaunchedEffect(etapaId) {
            if (!saiuPorSumir) {
                saiuPorSumir = true
                onProntoAtual()
            }
        }
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(cores.background),
        )
        return
    }

    val empilhar = LocalDensity.current.fontScale > ESCALA_EMPILHAR

    val etapaTamanho = remember(rascunho.etapas, item.id) {
        rascunho.etapas.firstOrNull { it.itemId == item.id && it.ativa && it.tipo == TipoEtapa.TAMANHO }
    }
    val tamanhos = remember(rascunho.opcoes, rascunho.lista, etapaTamanho?.id) {
        etapaTamanho?.let { opcoesOrdenadas(rascunho, it.id, somenteAtivas = true) }.orEmpty()
    }
    val opcoesDaEtapa = remember(rascunho.opcoes, rascunho.lista, etapa.id) {
        opcoesOrdenadas(rascunho, etapa.id, somenteAtivas = false)
    }
    val opcoesAtivas = remember(opcoesDaEtapa) { opcoesDaEtapa.filter { it.first.ativa } }
    val tetoOpcoes = if (etapa.tipo == TipoEtapa.SABORES) MAX_SABORES else MAX_OPCOES
    val maxEscolhas = minOf(opcoesAtivas.size, tetoOpcoes).coerceAtLeast(1)

    val regraAtual = remember(rascunho, item.id, etapa.id, etapa.ativa) {
        val base = if (etapa.ativa) {
            rascunho
        } else {
            rascunho.copy(etapas = rascunho.etapas.map { if (it.id == etapa.id) it.copy(ativa = true) else it })
        }
        linhasDasEtapas(base, item.id).firstOrNull { it.etapaId == etapa.id }?.regra.orEmpty()
    }

    val tituloPergunta = tituloLimpo(etapa.nome)
    val nomeItem = item.nome.trim()

    val moveis = remember(rascunho.etapas, item.id) {
        rascunho.etapas
            .filter { it.itemId == item.id && it.ativa && it.tipo != TipoEtapa.TAMANHO }
            .sortedWith(compareBy<Etapa> { it.ordem }.thenBy { it.id })
    }
    val indiceMovel = moveis.indexOfFirst { it.id == etapa.id }
    val podeSubirPergunta = !ocupado && etapa.ativa && indiceMovel > 0
    val podeDescerPergunta = !ocupado && etapa.ativa && indiceMovel in 0 until moveis.lastIndex

    var confirmarUmAcrescimoSo by rememberSaveable(etapaId) { mutableStateOf(false) }
    var acrescimoPorTamanhoLigado by rememberSaveable(etapaId) {
        mutableStateOf(opcoesDaEtapa.any { it.first.precoPorTamanho.isNotEmpty() })
    }
    // Se alguma opção já tem preço por tamanho no rascunho, o modo por tamanho fica refletido na chave.
    val acrescimoPorTamanho = etapa.tipo == TipoEtapa.ESCOLHA &&
        tamanhos.isNotEmpty() &&
        (acrescimoPorTamanhoLigado || opcoesDaEtapa.any { it.first.precoPorTamanho.isNotEmpty() })

    val limiteMudaComTamanho = etapa.tipo != TipoEtapa.TAMANHO &&
        tamanhos.isNotEmpty() &&
        etapa.limitePorTamanho.isNotEmpty()

    var editandoNome by rememberSaveable(etapaId) { mutableStateOf(false) }
    var nomeRascunho by rememberSaveable(etapaId) { mutableStateOf("") }
    var erroNome by rememberSaveable(etapaId) { mutableStateOf<String?>(null) }

    var menuOpcaoId by rememberSaveable(etapaId) { mutableStateOf<String?>(null) }
    var renomeandoOpcaoId by rememberSaveable(etapaId) { mutableStateOf<String?>(null) }
    var nomeDaOpcao by rememberSaveable(etapaId) { mutableStateOf("") }
    var erroNomeDaOpcao by rememberSaveable(etapaId) { mutableStateOf<String?>(null) }
    var tirandoDaOpcaoId by rememberSaveable(etapaId) { mutableStateOf<String?>(null) }
    var tiraDaOpcao by rememberSaveable(etapaId, stateSaver = IngredientesSaver) { mutableStateOf(emptyList()) }
    var novoTira by rememberSaveable(etapaId) { mutableStateOf("") }
    var erroTira by rememberSaveable(etapaId) { mutableStateOf<String?>(null) }
    var grupoDaOpcaoId by rememberSaveable(etapaId) { mutableStateOf<String?>(null) }
    var grupoDaOpcao by rememberSaveable(etapaId) { mutableStateOf("") }
    var diasDaOpcaoId by rememberSaveable(etapaId) { mutableStateOf<String?>(null) }
    var diasDaOpcao by rememberSaveable(etapaId, stateSaver = DiasSetSaver) { mutableStateOf(emptySet()) }
    var confirmarApagarTamanhoId by rememberSaveable(etapaId) { mutableStateOf<String?>(null) }
    var confirmarApagarPergunta by rememberSaveable(etapaId) { mutableStateOf(false) }

    var novaOpcao by rememberSaveable(etapaId) { mutableStateOf("") }
    var erroNovaOpcao by rememberSaveable(etapaId) { mutableStateOf<String?>(null) }
    var pedirFocoNovaOpcao by remember { mutableIntStateOf(0) }
    val focoNovaOpcao = remember { FocusRequester() }

    LaunchedEffect(pedirFocoNovaOpcao) {
        if (pedirFocoNovaOpcao > 0) {
            runCatching { focoNovaOpcao.requestFocus() }
        }
    }

    val sugestoes = remember(novaOpcao, rascunho.lista, opcoesDaEtapa) {
        // Só o que esta pergunta pode mesmo usar: tamanho é de um produto só, e sabor não é adicional.
        sugestoesDaCasa(novaOpcao, rascunho.reaproveitaveisEm(etapa.id), opcoesDaEtapa)
    }

    val etapaSeguraPreco = (etapa.tipo == TipoEtapa.TAMANHO && item.ondeFicaOPreco == OndeFicaOPreco.TAMANHO) ||
        (etapa.tipo == TipoEtapa.SABORES && item.ondeFicaOPreco == OndeFicaOPreco.SABORES)

    fun mudar(novo: CardapioDaCasa) {
        if (!ocupado) onMudar(novo)
    }

    fun mudarEtapa(transformar: (Etapa) -> Etapa) {
        if (ocupado) return
        onMudar(
            rascunho.copy(
                etapas = rascunho.etapas.map { if (it.id == etapa.id) transformar(it) else it },
            ),
        )
    }

    fun tentarAdicionarOpcao(texto: String) {
        if (ocupado) return
        val limpo = texto.replace("\n", "").replace("\r", "").trim()
        if (limpo.isEmpty()) return
        val chave = limpo.lowercase(LOCALE_PT_BR)
        if (opcoesDaEtapa.any { (_, casa) -> casa.nome.trim().lowercase(LOCALE_PT_BR) == chave }) {
            erroNovaOpcao = "Já existe nesta pergunta."
            return
        }
        if (opcoesAtivas.size >= tetoOpcoes) {
            erroNovaOpcao = "Limite de $tetoOpcoes opções nesta pergunta."
            return
        }
        val atualizado = rascunho.comOpcao(etapa.id, safeTake(limpo, MAX_NOME), novoId)
        novaOpcao = ""
        erroNovaOpcao = null
        pedirFocoNovaOpcao += 1
        runCatching { focoNovaOpcao.requestFocus() }
        onMudar(atualizado)
    }

    BackHandler(enabled = true) {
        if (!ocupado) onPronto()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(cores.background)
            .statusBarsPadding()
            .imePadding(),
    ) {
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .ladosLivres(),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item(key = "topo", contentType = "topo") {
                TopoPergunta(
                    titulo = tituloPergunta,
                    nomeItem = nomeItem,
                    habilitado = !ocupado,
                    onVoltar = { if (!ocupado) onPronto() },
                    onTocarTitulo = {
                        if (!ocupado) {
                            nomeRascunho = etapa.nome
                            erroNome = null
                            editandoNome = true
                        }
                    },
                )
            }

            if (!etapa.ativa) {
                item(key = "desligada", contentType = "desligada") {
                    PerguntaDesligada(
                        habilitado = !ocupado,
                        onLigar = { mudarEtapa { it.copy(ativa = true) } },
                        modifier = Modifier.padding(horizontal = MARGEM_LATERAL).padding(bottom = 12.dp),
                    )
                }
            }

            if (etapa.tipo != TipoEtapa.TAMANHO) {
                item(key = "quantas", contentType = "quantas") {
                    CartaoQuantasEscolhe(
                        etapa = etapa,
                        regraAtual = regraAtual,
                        tamanhos = tamanhos,
                        maxEscolhas = maxEscolhas,
                        mudaComTamanho = limiteMudaComTamanho,
                        habilitado = !ocupado,
                        empilhar = empilhar,
                        onObrigatoriaChange = { obrigatoria ->
                            mudarEtapa { atual ->
                                val novoMin = if (obrigatoria) 1 else 0
                                val novoLimite = Limite(min = novoMin, max = maxOf(atual.limite.max, 1))
                                val novoMapa = atual.limitePorTamanho.mapValues { (_, lim) ->
                                    Limite(min = novoMin, max = maxOf(lim.max, 1))
                                }
                                atual.copy(limite = novoLimite, limitePorTamanho = novoMapa)
                            }
                        },
                        onMudarMaxGeral = { novoMax ->
                            mudarEtapa { atual ->
                                val maxAjustado = novoMax.coerceIn(1, maxEscolhas)
                                val minPiso = if (atual.tipo == TipoEtapa.SABORES) 1 else 0
                                val minAjustado = minOf(atual.limite.min, maxAjustado).coerceAtLeast(minPiso)
                                atual.copy(limite = Limite(min = minAjustado, max = maxAjustado))
                            }
                        },
                        onMudaComTamanhoChange = { ligar ->
                            if (!ligar) {
                                mudar(rascunho.comLimiteUnico(etapa.id))
                            } else {
                                mudarEtapa { atual ->
                                    atual.copy(limitePorTamanho = tamanhos.associate { (tam, _) -> tam.id to (atual.limitePorTamanho[tam.id] ?: atual.limite) })
                                }
                            }
                        },
                        onMudarMaxTamanho = { tamanhoId, novoMax ->
                            mudarEtapa { atual ->
                                val maxAjustado = novoMax.coerceIn(1, maxEscolhas)
                                val minPiso = if (atual.tipo == TipoEtapa.SABORES) 1 else 0
                                val mapa = tamanhos.associate { (tam, _) ->
                                    val base = atual.limitePorTamanho[tam.id] ?: atual.limite
                                    if (tam.id == tamanhoId) {
                                        val minAjustado = minOf(base.min, maxAjustado).coerceAtLeast(minPiso)
                                        tam.id to Limite(min = minAjustado, max = maxAjustado)
                                    } else {
                                        tam.id to base
                                    }
                                }
                                atual.copy(limitePorTamanho = mapa)
                            }
                        },
                        modifier = Modifier
                            .padding(horizontal = MARGEM_LATERAL)
                            .padding(top = 16.dp),
                    )
                }
            }

            item(key = "opcoes-cabecalho", contentType = "opcoes-cabecalho") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = MARGEM_LATERAL)
                        .padding(top = 24.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Opções",
                        style = MaterialTheme.typography.titleLarge,
                        color = cores.onSurface,
                        modifier = Modifier.semantics { heading() },
                    )
                    val avisoPreco = avisoOndeFicaOPreco(item, etapa, etapaTamanho, tamanhos)
                    if (avisoPreco != null) {
                        Text(
                            text = avisoPreco,
                            style = MaterialTheme.typography.bodyMedium,
                            color = cores.onSurfaceVariant,
                        )
                    }
                    if (etapa.tipo == TipoEtapa.ESCOLHA && tamanhos.isNotEmpty()) {
                        Surface(
                            shape = FORMA_CARTAO,
                            color = cores.surface,
                            border = BorderStroke(1.dp, cores.outlineVariant),
                            shadowElevation = 0.dp,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            LinhaChave(
                                titulo = "Acréscimo muda com o tamanho",
                                ligado = acrescimoPorTamanho,
                                habilitado = !ocupado,
                                empilhar = empilhar,
                                onMudar = { ligar ->
                                    if (ocupado) return@LinhaChave
                                    if (!ligar && rascunho.umAcrescimoSoApagaPrecos(etapa.id)) {
                                        confirmarUmAcrescimoSo = true
                                    } else {
                                        acrescimoPorTamanhoLigado = ligar
                                        onMudar(rascunho.comAcrescimoPorTamanho(etapa.id, ligar))
                                    }
                                },
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }

            itemsIndexed(
                items = opcoesDaEtapa,
                key = { _, (op, _) -> "opcao-${op.id}" },
                contentType = { _, _ -> "opcao" },
            ) { _, (opcao, casa) ->
                val modoPreco = modoDePreco(
                    item = item,
                    etapa = etapa,
                    etapaTamanho = etapaTamanho,
                    tamanhos = tamanhos,
                    acrescimoPorTamanho = acrescimoPorTamanho,
                )
                CartaoOpcao(
                    opcao = opcao,
                    nome = casa.nome.trim(),
                    alcool = casa.alcool,
                    dias = casa.dias,
                    acabou = hoje != null && casa.acabou?.valeEm(hoje) == true,
                    etapaTipo = etapa.tipo,
                    modoPreco = modoPreco,
                    habilitado = !ocupado,
                    empilhar = empilhar,
                    onPrecoChange = { tamanhoId, cents ->
                        mudar(atualizarPrecoOpcao(rascunho, item, etapa, opcao.id, tamanhoId, cents))
                    },
                    onAbrirMais = {
                        if (!ocupado) menuOpcaoId = opcao.id
                    },
                    modifier = Modifier
                        .padding(horizontal = MARGEM_LATERAL)
                        .padding(bottom = 12.dp),
                )
            }

            item(key = "nova-opcao", contentType = "nova-opcao") {
                BlocoNovaOpcao(
                    texto = novaOpcao,
                    erro = erroNovaOpcao,
                    sugestoes = sugestoes,
                    habilitado = !ocupado,
                    empilhar = empilhar,
                    focusRequester = focoNovaOpcao,
                    onTextoChange = { digitado ->
                        novaOpcao = safeTake(digitado.replace("\n", "").replace("\r", ""), MAX_NOME)
                        erroNovaOpcao = null
                    },
                    onAdicionar = { tentarAdicionarOpcao(novaOpcao) },
                    onEscolherSugestao = { tentarAdicionarOpcao(it) },
                    modifier = Modifier
                        .padding(horizontal = MARGEM_LATERAL)
                        .padding(top = 4.dp),
                )
            }

            item(key = "acoes-pergunta", contentType = "acoes-pergunta") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = MARGEM_LATERAL)
                        .padding(top = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (etapa.tipo != TipoEtapa.TAMANHO) {
                        TextButton(
                            onClick = { mudar(rascunho.etapaParaCima(etapa.id)) },
                            enabled = podeSubirPergunta,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                        ) {
                            Text("Subir pergunta", style = MaterialTheme.typography.labelLarge)
                        }
                        TextButton(
                            onClick = { mudar(rascunho.etapaParaBaixo(etapa.id)) },
                            enabled = podeDescerPergunta,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                        ) {
                            Text("Descer pergunta", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    if (etapa.ativa && etapa.tipo == TipoEtapa.ESCOLHA) {
                        TextButton(
                            onClick = { mudarEtapa { it.copy(ativa = false) } },
                            enabled = !ocupado,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                        ) {
                            Text("Desligar pergunta", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    TextButton(
                        onClick = { if (!ocupado) confirmarApagarPergunta = true },
                        enabled = !ocupado,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = cores.error,
                            disabledContentColor = cores.onSurfaceVariant,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Text("Apagar pergunta", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .ladosLivres()
                .safeBottomBarPadding()
                .padding(horizontal = MARGEM_LATERAL, vertical = 16.dp),
        ) {
            Button(
                // Texto digitado e não adicionado entra na lista e a tela fica: falta pôr o preço dele.
                onClick = { if (!ocupado) if (novaOpcao.isNotBlank()) tentarAdicionarOpcao(novaOpcao) else onPronto() },
                enabled = !ocupado,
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
                    text = "Pronto",
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }

    if (editandoNome) {
        DialogoNome(
            titulo = "Nome da pergunta",
            nome = nomeRascunho,
            erro = erroNome,
            habilitado = !ocupado,
            onNomeChange = { digitado ->
                nomeRascunho = safeTake(digitado.replace("\n", "").replace("\r", ""), MAX_NOME)
                erroNome = null
            },
            onCancelar = { editandoNome = false },
            onSalvar = {
                val limpo = nomeRascunho.trim()
                if (limpo.isEmpty()) {
                    erroNome = "Coloque um nome para a pergunta."
                } else {
                    editandoNome = false
                    mudarEtapa { it.copy(nome = safeTake(limpo, MAX_NOME)) }
                }
            },
        )
    }

    renomeandoOpcaoId?.let { id ->
        DialogoNome(
            titulo = "Nome da opção",
            nome = nomeDaOpcao,
            erro = erroNomeDaOpcao,
            habilitado = !ocupado,
            onNomeChange = { digitado ->
                nomeDaOpcao = safeTake(digitado.replace("\n", "").replace("\r", ""), MAX_NOME)
                erroNomeDaOpcao = null
            },
            onCancelar = { renomeandoOpcaoId = null },
            onSalvar = {
                val limpo = nomeDaOpcao.trim()
                val chave = limpo.lowercase(LOCALE_PT_BR)
                when {
                    limpo.isEmpty() -> erroNomeDaOpcao = "Coloque um nome para a opção."
                    opcoesDaEtapa.any { (op, casa) -> op.id != id && casa.nome.trim().lowercase(LOCALE_PT_BR) == chave } ->
                        erroNomeDaOpcao = "Já existe nesta pergunta."
                    else -> {
                        renomeandoOpcaoId = null
                        mudar(rascunho.comNomeDaOpcao(id, limpo, novoId))
                    }
                }
            },
        )
    }

    grupoDaOpcaoId?.let { id ->
        DialogoNome(
            titulo = "Grupo do sabor",
            nome = grupoDaOpcao,
            erro = null,
            explicacao = "O cliente vê os sabores separados por grupo: Tradicionais, Especiais, Doces. Em branco, fica sem grupo.",
            habilitado = !ocupado,
            onNomeChange = { grupoDaOpcao = safeTake(it.replace("\n", "").replace("\r", ""), MAX_NOME) },
            onCancelar = { grupoDaOpcaoId = null },
            onSalvar = {
                grupoDaOpcaoId = null
                mudar(rascunho.comGrupoDaOpcao(id, grupoDaOpcao))
            },
        )
    }

    val casaTirando = tirandoDaOpcaoId?.let { id -> opcoesDaEtapa.firstOrNull { it.first.id == id }?.second }
    if (casaTirando != null) {
        /** A lista com o que está digitado, ou `null` (e o aviso na tela) quando ele já está nela. */
        fun comDigitado(): List<Ingrediente>? {
            val limpo = novoTira.trim()
            if (limpo.isEmpty()) return tiraDaOpcao
            if (ingredienteJaExiste(tiraDaOpcao, limpo)) {
                erroTira = "Já está na lista."
                return null
            }
            return tiraDaOpcao + Ingrediente(novoId(), limpo)
        }
        DialogoRetiraveis(
            ingredientes = tiraDaOpcao,
            novoTexto = novoTira,
            empilhar = empilhar,
            erroNovo = erroTira,
            onMudarTexto = {
                novoTira = safeTake(it.replace("\n", " ").replace("\r", " "), MAX_NOME)
                erroTira = null
            },
            onAcrescentar = {
                comDigitado()?.let {
                    tiraDaOpcao = it
                    novoTira = ""
                }
            },
            onRemover = { id ->
                tiraDaOpcao = tiraDaOpcao.filterNot { it.id == id }
                erroTira = null
            },
            onCancelar = { tirandoDaOpcaoId = null },
            onPronto = {
                comDigitado()?.let { novos ->
                    tirandoDaOpcaoId = null
                    mudar(rascunho.copy(lista = rascunho.lista.map { if (it.id == casaTirando.id) it.copy(retiraveis = novos) else it }))
                }
            },
            explicacao = "Vale para todo produto que usa ${casaTirando.nome.trim()}.",
        )
    }

    val casaDosDias = diasDaOpcaoId?.let { id -> opcoesDaEtapa.firstOrNull { it.first.id == id }?.second }
    if (casaDosDias != null) {
        DialogoDiasDoItem(
            marcados = diasDaOpcao,
            explicacao = "Vale para todo produto que usa ${casaDosDias.nome.trim()}.",
            onAlternar = { diaIso -> diasDaOpcao = if (diaIso in diasDaOpcao) diasDaOpcao - diaIso else diasDaOpcao + diaIso },
            onCancelar = { diasDaOpcaoId = null },
            onPronto = {
                if (!ocupado && diasDaOpcao.isNotEmpty()) {
                    diasDaOpcaoId = null
                    mudar(rascunho.copy(lista = rascunho.lista.map { if (it.id == casaDosDias.id) it.copy(dias = Dias(diasDaOpcao)) else it }))
                }
            },
        )
    }

    val parMenu = menuOpcaoId?.let { id ->
        val indice = opcoesDaEtapa.indexOfFirst { it.first.id == id }
        if (indice >= 0) indice to opcoesDaEtapa[indice] else null
    }
    if (parMenu != null) {
        val (indiceOpcao, parOpcao) = parMenu
        val (opAlvo, casaAlvo) = parOpcao
        val podeLigar = opAlvo.ativa || opcoesAtivas.size < tetoOpcoes
        DialogoMaisOpcao(
            nome = casaAlvo.nome.trim(),
            etapaTipo = etapa.tipo,
            ativa = opAlvo.ativa,
            naoMistura = opAlvo.naoMistura,
            alcool = casaAlvo.alcool,
            podeSubir = !ocupado && indiceOpcao > 0,
            podeDescer = !ocupado && indiceOpcao < opcoesDaEtapa.lastIndex,
            podeAlternarAtiva = !ocupado && podeLigar,
            tetoAtingido = !opAlvo.ativa && !podeLigar,
            tetoOpcoes = tetoOpcoes,
            habilitado = !ocupado,
            onMudarNome = {
                menuOpcaoId = null
                nomeDaOpcao = casaAlvo.nome.trim()
                erroNomeDaOpcao = null
                renomeandoOpcaoId = opAlvo.id
            },
            onTirar = {
                menuOpcaoId = null
                tiraDaOpcao = casaAlvo.retiraveis
                novoTira = ""
                erroTira = null
                tirandoDaOpcaoId = opAlvo.id
            },
            onGrupo = {
                menuOpcaoId = null
                grupoDaOpcao = opAlvo.grupo.orEmpty()
                grupoDaOpcaoId = opAlvo.id
            },
            onDias = {
                menuOpcaoId = null
                diasDaOpcao = casaAlvo.dias.iso
                diasDaOpcaoId = opAlvo.id
            },
            onSubir = {
                menuOpcaoId = null
                mudar(moverOpcao(rascunho, etapa.id, opAlvo.id, -1))
            },
            onDescer = {
                menuOpcaoId = null
                mudar(moverOpcao(rascunho, etapa.id, opAlvo.id, +1))
            },
            onAlternarAtiva = {
                menuOpcaoId = null
                mudar(
                    rascunho.copy(
                        opcoes = rascunho.opcoes.map { if (it.id == opAlvo.id) it.copy(ativa = !it.ativa) else it },
                    ),
                )
            },
            onAlternarNaoMistura = {
                menuOpcaoId = null
                mudar(
                    rascunho.copy(
                        opcoes = rascunho.opcoes.map { if (it.id == opAlvo.id) it.copy(naoMistura = !it.naoMistura) else it },
                    ),
                )
            },
            onAlternarAlcool = {
                menuOpcaoId = null
                mudar(rascunho.copy(lista = rascunho.lista.map { if (it.id == casaAlvo.id) it.copy(alcool = !it.alcool) else it }))
            },
            onApagar = {
                menuOpcaoId = null
                // "Apagar" fica ao lado de "Cancelar": com preço já digitado, um toque errado custaria refazer os quatro tamanhos.
                val temPreco = (opAlvo.precoPorTamanho.values + listOfNotNull(opAlvo.precoCents)).any { it > 0L }
                if (etapa.tipo == TipoEtapa.TAMANHO || temPreco) {
                    confirmarApagarTamanhoId = opAlvo.id
                } else {
                    mudar(rascunho.semOpcao(opAlvo.id))
                }
            },
            onCancelar = { menuOpcaoId = null },
        )
    }

    if (confirmarUmAcrescimoSo) {
        DialogoConfirmacao(
            titulo = "Usar um acréscimo só?",
            texto = "Os preços diferentes por tamanho somem.",
            rotuloConfirmar = "Usar um só",
            habilitado = !ocupado,
            onConfirmar = {
                confirmarUmAcrescimoSo = false
                acrescimoPorTamanhoLigado = false
                mudar(rascunho.comAcrescimoPorTamanho(etapa.id, false))
            },
            onCancelar = { confirmarUmAcrescimoSo = false },
        )
    }

    val tamanhoParaApagar = confirmarApagarTamanhoId?.let { id ->
        opcoesDaEtapa.firstOrNull { it.first.id == id }
    }
    if (tamanhoParaApagar != null) {
        val (opTam, casaTam) = tamanhoParaApagar
        val nomeTam = casaTam.nome.trim()
        DialogoConfirmacao(
            titulo = "Apagar $nomeTam?",
            texto = if (etapa.tipo == TipoEtapa.TAMANHO) "Os preços deste tamanho somem." else "O preço some junto. Para guardar o preço, use Desligar.",
            rotuloConfirmar = "Apagar",
            habilitado = !ocupado,
            onConfirmar = {
                confirmarApagarTamanhoId = null
                mudar(rascunho.semOpcao(opTam.id))
            },
            onCancelar = { confirmarApagarTamanhoId = null },
        )
    }

    if (confirmarApagarPergunta) {
        val corpo = when {
            etapaSeguraPreco -> "O preço passa a ficar no item."
            etapa.tipo == TipoEtapa.TAMANHO -> "Os preços e limites por tamanho somem."
            else -> "As opções desta pergunta saem deste item."
        }
        DialogoConfirmacao(
            titulo = "Apagar $tituloPergunta?",
            texto = corpo,
            rotuloConfirmar = "Apagar",
            habilitado = !ocupado,
            onConfirmar = {
                if (ocupado) return@DialogoConfirmacao
                confirmarApagarPergunta = false
                // Marca saída antes de mudar o rascunho para não disparar onPronto duas vezes quando a etapa sumir.
                saiuPorSumir = true
                val depois = if (etapaSeguraPreco) {
                    rascunho.precoEm(item.id, OndeFicaOPreco.ITEM).semEtapa(etapa.id)
                } else {
                    rascunho.semEtapa(etapa.id)
                }
                onMudar(depois)
                onPronto()
            },
            onCancelar = { confirmarApagarPergunta = false },
        )
    }
}

private sealed interface ModoDePreco {
    data object SemCampo : ModoDePreco
    data class Unico(val rotulo: String, val escolha: Boolean) : ModoDePreco
    data class PorTamanho(val tamanhos: List<Pair<OpcaoDaEtapa, OpcaoDaCasa>>, val escolha: Boolean) : ModoDePreco
}

private fun modoDePreco(
    item: Item,
    etapa: Etapa,
    etapaTamanho: Etapa?,
    tamanhos: List<Pair<OpcaoDaEtapa, OpcaoDaCasa>>,
    acrescimoPorTamanho: Boolean,
): ModoDePreco = when (etapa.tipo) {
    TipoEtapa.TAMANHO -> if (item.ondeFicaOPreco == OndeFicaOPreco.TAMANHO) {
        ModoDePreco.Unico(rotulo = "Preço", escolha = false)
    } else {
        ModoDePreco.SemCampo
    }
    TipoEtapa.SABORES -> if (item.ondeFicaOPreco != OndeFicaOPreco.SABORES) {
        ModoDePreco.SemCampo
    } else if (etapaTamanho != null) {
        if (tamanhos.isEmpty()) ModoDePreco.SemCampo else ModoDePreco.PorTamanho(tamanhos, escolha = false)
    } else {
        ModoDePreco.Unico(rotulo = "Preço", escolha = false)
    }
    TipoEtapa.ESCOLHA -> if (acrescimoPorTamanho && tamanhos.isNotEmpty()) {
        ModoDePreco.PorTamanho(tamanhos, escolha = true)
    } else {
        ModoDePreco.Unico(rotulo = "Acréscimo", escolha = true)
    }
}

private fun avisoOndeFicaOPreco(
    item: Item,
    etapa: Etapa,
    etapaTamanho: Etapa?,
    tamanhos: List<Pair<OpcaoDaEtapa, OpcaoDaCasa>>,
): String? = when (etapa.tipo) {
    TipoEtapa.TAMANHO -> if (item.ondeFicaOPreco != OndeFicaOPreco.TAMANHO) textoOndeFicaOPreco(item.ondeFicaOPreco) else null
    TipoEtapa.SABORES -> when {
        item.ondeFicaOPreco != OndeFicaOPreco.SABORES -> textoOndeFicaOPreco(item.ondeFicaOPreco)
        etapaTamanho != null && tamanhos.isEmpty() -> "Coloque os tamanhos primeiro para pôr o preço por tamanho."
        else -> null
    }
    TipoEtapa.ESCOLHA -> null
}

private fun textoOndeFicaOPreco(onde: OndeFicaOPreco): String = when (onde) {
    OndeFicaOPreco.ITEM -> "O preço fica no item."
    OndeFicaOPreco.TAMANHO -> "O preço fica no tamanho."
    OndeFicaOPreco.SABORES -> "O preço fica nos sabores."
}

@Composable
private fun TopoPergunta(
    titulo: String,
    nomeItem: String,
    habilitado: Boolean,
    onVoltar: () -> Unit,
    onTocarTitulo: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    // start = 12.dp + 12.dp internos do IconButton (48.dp) alinha o ícone à margem de 24.dp.
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = MARGEM_LATERAL, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = onVoltar,
            enabled = habilitado,
            modifier = Modifier.size(48.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Voltar",
                tint = if (habilitado) cores.onSurface else cores.onSurfaceVariant,
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .clip(FORMA_LINHA_TOCAVEL)
                .clickable(enabled = habilitado, role = Role.Button, onClick = onTocarTitulo)
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = titulo,
                style = MaterialTheme.typography.headlineMedium,
                color = cores.onSurface,
                modifier = Modifier.semantics { heading() },
            )
            if (nomeItem.isNotEmpty()) {
                Text(
                    text = nomeItem,
                    style = MaterialTheme.typography.bodyMedium,
                    color = cores.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CartaoQuantasEscolhe(
    etapa: Etapa,
    regraAtual: String,
    tamanhos: List<Pair<OpcaoDaEtapa, OpcaoDaCasa>>,
    maxEscolhas: Int,
    mudaComTamanho: Boolean,
    habilitado: Boolean,
    empilhar: Boolean,
    onObrigatoriaChange: (Boolean) -> Unit,
    onMudarMaxGeral: (Int) -> Unit,
    onMudaComTamanhoChange: (Boolean) -> Unit,
    onMudarMaxTamanho: (tamanhoId: String, novoMax: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cores = MaterialTheme.colorScheme
    Surface(
        shape = FORMA_CARTAO,
        color = cores.surface,
        border = BorderStroke(1.dp, cores.outlineVariant),
        shadowElevation = 0.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Quantas o cliente escolhe",
                    style = MaterialTheme.typography.titleLarge,
                    color = cores.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
                if (regraAtual.isNotEmpty()) {
                    Text(
                        text = regraAtual,
                        style = MaterialTheme.typography.bodyMedium,
                        color = cores.onSurfaceVariant,
                    )
                }
            }

            if (etapa.tipo == TipoEtapa.ESCOLHA) {
                val obrigatoria = etapa.limite.min > 0 || etapa.limitePorTamanho.values.any { it.min > 0 }
                LinhaChave(
                    titulo = "Obrigatória",
                    ligado = obrigatoria,
                    habilitado = habilitado,
                    empilhar = empilhar,
                    onMudar = onObrigatoriaChange,
                )
            }

            if (tamanhos.isNotEmpty()) {
                LinhaChave(
                    titulo = "Muda com o tamanho",
                    ligado = mudaComTamanho,
                    habilitado = habilitado,
                    empilhar = empilhar,
                    onMudar = onMudaComTamanhoChange,
                )
            }

            if (mudaComTamanho && tamanhos.isNotEmpty()) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    tamanhos.forEach { (tamOp, tamCasa) ->
                        val nomeTam = tamCasa.nome.trim()
                        val atual = (etapa.limitePorTamanho[tamOp.id] ?: etapa.limite).max
                        LinhaContador(
                            rotulo = "Até quantas em $nomeTam",
                            valor = atual,
                            podeDiminuir = habilitado && atual > 1,
                            podeAumentar = habilitado && atual < maxEscolhas,
                            empilhar = empilhar,
                            descricaoMenos = "Diminuir até quantas em $nomeTam",
                            descricaoMais = "Aumentar até quantas em $nomeTam",
                            onDiminuir = { onMudarMaxTamanho(tamOp.id, (atual - 1).coerceIn(1, maxEscolhas)) },
                            onAumentar = { onMudarMaxTamanho(tamOp.id, (atual + 1).coerceIn(1, maxEscolhas)) },
                        )
                    }
                }
            } else {
                val atual = etapa.limite.max
                LinhaContador(
                    rotulo = "Até quantas",
                    valor = atual,
                    podeDiminuir = habilitado && atual > 1,
                    podeAumentar = habilitado && atual < maxEscolhas,
                    empilhar = empilhar,
                    descricaoMenos = "Diminuir até quantas",
                    descricaoMais = "Aumentar até quantas",
                    onDiminuir = { onMudarMaxGeral((atual - 1).coerceIn(1, maxEscolhas)) },
                    onAumentar = { onMudarMaxGeral((atual + 1).coerceIn(1, maxEscolhas)) },
                )
            }
        }
    }
}

@Composable
private fun LinhaChave(
    titulo: String,
    ligado: Boolean,
    habilitado: Boolean,
    empilhar: Boolean,
    onMudar: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cores = MaterialTheme.colorScheme
    if (empilhar) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(FORMA_LINHA_TOCAVEL)
                .toggleable(
                    value = ligado,
                    enabled = habilitado,
                    role = Role.Switch,
                    onValueChange = onMudar,
                )
                .padding(vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = titulo,
                style = MaterialTheme.typography.titleMedium,
                color = if (habilitado) cores.onSurface else cores.onSurfaceVariant,
            )
            Switch(
                checked = ligado,
                enabled = habilitado,
                onCheckedChange = null,
                colors = coresDaChave(),
            )
        }
    } else {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(FORMA_LINHA_TOCAVEL)
                .toggleable(
                    value = ligado,
                    enabled = habilitado,
                    role = Role.Switch,
                    onValueChange = onMudar,
                )
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = titulo,
                style = MaterialTheme.typography.titleMedium,
                color = if (habilitado) cores.onSurface else cores.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = ligado,
                enabled = habilitado,
                onCheckedChange = null,
                colors = coresDaChave(),
            )
        }
    }
}

@Composable
private fun LinhaContador(
    rotulo: String,
    valor: Int,
    podeDiminuir: Boolean,
    podeAumentar: Boolean,
    empilhar: Boolean,
    descricaoMenos: String,
    descricaoMais: String,
    onDiminuir: () -> Unit,
    onAumentar: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    val controles: @Composable () -> Unit = {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BotaoContador(
                simbolo = "−",
                descricao = descricaoMenos,
                habilitado = podeDiminuir,
                onClick = onDiminuir,
            )
            Text(
                text = valor.toString(),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                ),
                color = cores.onSurface,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(min = 28.dp),
            )
            BotaoContador(
                simbolo = "+",
                descricao = descricaoMais,
                habilitado = podeAumentar,
                onClick = onAumentar,
            )
        }
    }

    if (empilhar) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = rotulo,
                style = MaterialTheme.typography.titleMedium,
                color = cores.onSurface,
            )
            controles()
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = rotulo,
                style = MaterialTheme.typography.titleMedium,
                color = cores.onSurface,
                modifier = Modifier.weight(1f),
            )
            controles()
        }
    }
}

@Composable
private fun BotaoContador(
    simbolo: String,
    descricao: String,
    habilitado: Boolean,
    onClick: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = habilitado,
        shape = FORMA_BOTAO_CONTADOR,
        color = if (habilitado) cores.surfaceVariant else cores.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, if (habilitado) cores.outlineVariant else cores.outlineVariant.copy(alpha = 0.5f)),
        shadowElevation = 0.dp,
        modifier = Modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .semantics { contentDescription = descricao },
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = simbolo,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = if (habilitado) cores.onSurface else cores.onSurfaceVariant.copy(alpha = 0.5f),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun CartaoOpcao(
    opcao: OpcaoDaEtapa,
    nome: String,
    alcool: Boolean,
    dias: Dias,
    acabou: Boolean,
    etapaTipo: TipoEtapa,
    modoPreco: ModoDePreco,
    habilitado: Boolean,
    empilhar: Boolean,
    onPrecoChange: (tamanhoId: String?, cents: Long?) -> Unit,
    onAbrirMais: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cores = MaterialTheme.colorScheme
    Surface(
        shape = FORMA_CARTAO,
        color = cores.surface,
        border = BorderStroke(1.dp, cores.outlineVariant),
        shadowElevation = 0.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = nome,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (opcao.ativa) cores.onSurface else cores.onSurfaceVariant,
                    )
                    opcao.grupo?.let { grupo ->
                        Text(text = grupo, style = MaterialTheme.typography.bodySmall, color = cores.onSurfaceVariant)
                    }
                    if (alcool) {
                        Text(text = "Tem álcool (+18)", style = MaterialTheme.typography.bodySmall, color = cores.onSurfaceVariant)
                    }
                    if (dias != Dias.TODOS) {
                        Text(text = "Só ${textoDosDias(dias.iso).lowercase(LOCALE_PT_BR)}", style = MaterialTheme.typography.bodySmall, color = cores.onSurfaceVariant)
                    }
                    if (acabou && opcao.ativa) {
                        Text(text = "Acabou. Religue em \"O que tem hoje\".", style = MaterialTheme.typography.bodySmall, color = cores.error)
                    }
                    if (!opcao.ativa) {
                        Text(
                            text = "Desligada até você ligar",
                            style = MaterialTheme.typography.bodySmall,
                            color = cores.onSurfaceVariant,
                        )
                    } else if (etapaTipo == TipoEtapa.SABORES && opcao.naoMistura) {
                        Text(
                            text = "Não mistura com outro",
                            style = MaterialTheme.typography.bodySmall,
                            color = cores.onSurfaceVariant,
                        )
                    }
                }
                IconButton(
                    onClick = onAbrirMais,
                    enabled = habilitado,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = "Mais opções de $nome",
                        tint = if (habilitado) cores.onSurfaceVariant else cores.onSurfaceVariant.copy(alpha = 0.5f),
                    )
                }
            }

            when (modoPreco) {
                ModoDePreco.SemCampo -> Unit
                is ModoDePreco.Unico -> {
                    val descricao = if (modoPreco.escolha) "Acréscimo de $nome" else "Preço de $nome"
                    Box(modifier = Modifier.padding(end = 8.dp)) {
                        CampoDeDinheiro(
                            chaveCampo = "${opcao.id}:unico",
                            rotulo = modoPreco.rotulo,
                            descricao = descricao,
                            valorCents = opcao.precoCents,
                            escolha = modoPreco.escolha,
                            descricaoSemCusto = "Sem custo para $nome",
                            habilitado = habilitado,
                            empilhar = empilhar,
                            onCentavosChange = { onPrecoChange(null, it) },
                        )
                    }
                }
                is ModoDePreco.PorTamanho -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (empilhar || modoPreco.escolha) {
                            modoPreco.tamanhos.forEach { (tamOp, tamCasa) ->
                                val nomeTam = tamCasa.nome.trim()
                                val descricao = if (modoPreco.escolha) {
                                    "Acréscimo de $nome, $nomeTam"
                                } else {
                                    "Preço de $nome, $nomeTam"
                                }
                                CampoDeDinheiro(
                                    chaveCampo = "${opcao.id}:${tamOp.id}",
                                    rotulo = nomeTam,
                                    descricao = descricao,
                                    valorCents = opcao.precoPorTamanho[tamOp.id],
                                    escolha = modoPreco.escolha,
                                    descricaoSemCusto = "Sem custo para $nome, $nomeTam",
                                    habilitado = habilitado,
                                    empilhar = empilhar,
                                    onCentavosChange = { onPrecoChange(tamOp.id, it) },
                                )
                            }
                        } else {
                            modoPreco.tamanhos.chunked(2).forEach { linha ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    linha.forEach { (tamOp, tamCasa) ->
                                        val nomeTam = tamCasa.nome.trim()
                                        CampoDeDinheiro(
                                            chaveCampo = "${opcao.id}:${tamOp.id}",
                                            rotulo = nomeTam,
                                            descricao = "Preço de $nome, $nomeTam",
                                            valorCents = opcao.precoPorTamanho[tamOp.id],
                                            escolha = false,
                                            descricaoSemCusto = "",
                                            habilitado = habilitado,
                                            empilhar = false,
                                            onCentavosChange = { onPrecoChange(tamOp.id, it) },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    if (linha.size == 1) {
                                        Spacer(Modifier.weight(1f))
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
private fun CampoDeDinheiro(
    chaveCampo: String,
    rotulo: String,
    descricao: String,
    valorCents: Long?,
    escolha: Boolean,
    descricaoSemCusto: String,
    habilitado: Boolean,
    empilhar: Boolean,
    onCentavosChange: (Long?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cores = MaterialTheme.colorScheme
    var campo by rememberSaveable(chaveCampo, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(
            valorCents?.let { cents ->
                val formatado = textoParaCampo(cents)
                TextFieldValue(formatado, TextRange(formatado.length))
            } ?: TextFieldValue(""),
        )
    }

    // Acompanha mudanças vindas de botões ("Sem custo", desligar por tamanho) sem mover o cursor enquanto digita.
    LaunchedEffect(valorCents) {
        val noCampo = if (campo.text.isEmpty()) null else parseDinheiroEmCentavos(campo.text)
        if (noCampo != valorCents) {
            val novoTexto = valorCents?.let(::textoParaCampo).orEmpty()
            campo = TextFieldValue(novoTexto, TextRange(novoTexto.length))
        }
    }

    val estaVazio = valorCents == null && campo.text.isEmpty()
    val apoioTexto = when {
        valorCents == null -> if (escolha) "Sem preço, não aparece" else "Falta o preço"
        valorCents == 0L -> if (escolha) "Sem custo" else "Falta o preço"
        else -> null
    }
    val mostrarBotaoSemCusto = escolha && estaVazio
    // Zero num sabor ou tamanho tira o item do ar igual ao vazio: também fica vermelho.
    val faltaPreco = valorCents == null || (!escolha && valorCents == 0L)

    val campoTextField: @Composable (Modifier) -> Unit = { mod ->
        OutlinedTextField(
            value = campo,
            onValueChange = { novo ->
                if (!habilitado) return@OutlinedTextField
                if (novo.text == campo.text) {
                    campo = novo
                    return@OutlinedTextField
                }
                if (novo.text.isEmpty()) {
                    campo = novo
                    if (valorCents != null) onCentavosChange(null)
                    return@OutlinedTextField
                }
                val limpo = limparTextoDinheiro(novo.text)
                if (limpo.isEmpty()) {
                    campo = TextFieldValue("")
                    if (valorCents != null) onCentavosChange(null)
                    return@OutlinedTextField
                }
                // Vírgula ou ponto no começo vira "0,": recusar a tecla fazia ",50" gravar R$ 50,00.
                val comecaNoSeparador = limpo[0] in ",." && (campo.text.isEmpty() || limpo.length == 1)
                val texto = if (comecaNoSeparador) "0," + limpo.drop(1) else limpo
                val cents = parseDinheiroEmCentavos(texto) ?: return@OutlinedTextField
                campo = if (texto == novo.text) novo else TextFieldValue(texto, TextRange(texto.length))
                if (cents != valorCents) onCentavosChange(cents)
            },
            label = { Text(rotulo) },
            prefix = { Text("R$ ") },
            placeholder = { Text("0,00") },
            singleLine = true,
            enabled = habilitado,
            isError = faltaPreco,
            supportingText = apoioTexto?.let { msg ->
                {
                    Text(
                        text = msg,
                        color = if (faltaPreco) cores.error else cores.onSurfaceVariant,
                    )
                }
            },
            visualTransformation = TransformacaoMilhar,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Decimal,
                imeAction = ImeAction.Next,
            ),
            modifier = mod.semantics { contentDescription = descricao },
        )
    }

    val botaoSemCusto: @Composable (Modifier) -> Unit = { mod ->
        OutlinedButton(
            onClick = { if (habilitado) onCentavosChange(0L) },
            enabled = habilitado,
            shape = MaterialTheme.shapes.small,
            border = BorderStroke(1.dp, if (habilitado) cores.outline else cores.outlineVariant),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = cores.primary,
                disabledContentColor = cores.onSurfaceVariant,
            ),
            modifier = mod
                .heightIn(min = 48.dp)
                .semantics { contentDescription = descricaoSemCusto },
        ) {
            Text("Sem custo", style = MaterialTheme.typography.labelLarge)
        }
    }

    // O campo fica sempre no mesmo lugar da árvore: se mudasse de ramo ao sumir o botão, perderia o foco no primeiro dígito.
    if (empilhar) {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            campoTextField(Modifier.fillMaxWidth())
            if (mostrarBotaoSemCusto) botaoSemCusto(Modifier.fillMaxWidth())
        }
    } else {
        Row(
            modifier = modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            campoTextField(Modifier.weight(1f))
            if (mostrarBotaoSemCusto) {
                Box(modifier = Modifier.padding(top = 8.dp)) { botaoSemCusto(Modifier) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BlocoNovaOpcao(
    texto: String,
    erro: String?,
    sugestoes: List<OpcaoDaCasa>,
    habilitado: Boolean,
    empilhar: Boolean,
    focusRequester: FocusRequester,
    onTextoChange: (String) -> Unit,
    onAdicionar: () -> Unit,
    onEscolherSugestao: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cores = MaterialTheme.colorScheme
    Surface(
        shape = FORMA_CARTAO,
        color = cores.surface,
        border = BorderStroke(1.dp, cores.outlineVariant),
        shadowElevation = 0.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val campoNova: @Composable (Modifier) -> Unit = { mod ->
                OutlinedTextField(
                    value = texto,
                    onValueChange = onTextoChange,
                    label = { Text("Nova opção") },
                    singleLine = true,
                    enabled = habilitado,
                    isError = erro != null,
                    supportingText = erro?.let { msg ->
                        {
                            Text(
                                text = msg,
                                color = cores.error,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { onAdicionar() }),
                    modifier = mod.focusRequester(focusRequester),
                )
            }

            val botaoAdicionar: @Composable (Modifier) -> Unit = { mod ->
                Button(
                    onClick = onAdicionar,
                    enabled = habilitado && texto.trim().isNotEmpty(),
                    shape = MaterialTheme.shapes.small,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = cores.primary,
                        contentColor = cores.onPrimary,
                        disabledContainerColor = cores.surfaceVariant,
                        disabledContentColor = cores.onSurfaceVariant,
                    ),
                    modifier = mod.heightIn(min = 48.dp),
                ) {
                    Text("Adicionar", style = MaterialTheme.typography.labelLarge)
                }
            }

            if (empilhar) {
                campoNova(Modifier.fillMaxWidth())
                botaoAdicionar(Modifier.fillMaxWidth())
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    campoNova(Modifier.weight(1f))
                    Box(modifier = Modifier.padding(top = 8.dp)) {
                        botaoAdicionar(Modifier)
                    }
                }
            }

            if (sugestoes.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    sugestoes.forEach { sugestao ->
                        Surface(
                            onClick = { if (habilitado) onEscolherSugestao(sugestao.nome) },
                            enabled = habilitado,
                            shape = CircleShape,
                            color = cores.surface,
                            border = BorderStroke(1.dp, cores.outlineVariant),
                            shadowElevation = 0.dp,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = sugestao.nome.trim(),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (habilitado) cores.onSurface else cores.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DialogoNome(
    titulo: String,
    nome: String,
    erro: String?,
    habilitado: Boolean,
    onNomeChange: (String) -> Unit,
    onCancelar: () -> Unit,
    onSalvar: () -> Unit,
    explicacao: String? = null,
) {
    val cores = MaterialTheme.colorScheme
    BasicAlertDialog(
        onDismissRequest = { if (habilitado) onCancelar() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .padding(horizontal = MARGEM_LATERAL)
                .widthIn(max = 560.dp)
                .fillMaxWidth(),
            shape = FORMA_DIALOGO,
            color = cores.surface,
            shadowElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = titulo,
                    style = MaterialTheme.typography.titleLarge,
                    color = cores.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
                if (explicacao != null) Text(text = explicacao, style = MaterialTheme.typography.bodyMedium, color = cores.onSurfaceVariant)
                OutlinedTextField(
                    value = nome,
                    onValueChange = onNomeChange,
                    label = { Text("Nome") },
                    singleLine = true,
                    enabled = habilitado,
                    isError = erro != null,
                    supportingText = erro?.let { msg ->
                        {
                            Text(
                                text = msg,
                                color = cores.error,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { onSalvar() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = onSalvar,
                    enabled = habilitado,
                    shape = MaterialTheme.shapes.medium,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = cores.primary,
                        contentColor = cores.onPrimary,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text("Salvar", style = MaterialTheme.typography.titleMedium)
                }
                TextButton(
                    onClick = onCancelar,
                    enabled = habilitado,
                    colors = ButtonDefaults.textButtonColors(contentColor = cores.onSurfaceVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text("Cancelar", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DialogoMaisOpcao(
    nome: String,
    etapaTipo: TipoEtapa,
    ativa: Boolean,
    naoMistura: Boolean,
    alcool: Boolean,
    podeSubir: Boolean,
    podeDescer: Boolean,
    podeAlternarAtiva: Boolean,
    tetoAtingido: Boolean,
    tetoOpcoes: Int,
    habilitado: Boolean,
    onMudarNome: () -> Unit,
    onTirar: () -> Unit,
    onDias: () -> Unit,
    onGrupo: () -> Unit,
    onSubir: () -> Unit,
    onDescer: () -> Unit,
    onAlternarAtiva: () -> Unit,
    onAlternarNaoMistura: () -> Unit,
    onAlternarAlcool: () -> Unit,
    onApagar: () -> Unit,
    onCancelar: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    BasicAlertDialog(
        onDismissRequest = { if (habilitado) onCancelar() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .padding(horizontal = MARGEM_LATERAL)
                .widthIn(max = 560.dp)
                .fillMaxWidth(),
            shape = FORMA_DIALOGO,
            color = cores.surface,
            shadowElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = nome,
                    style = MaterialTheme.typography.titleLarge,
                    color = cores.onSurface,
                    modifier = Modifier
                        .padding(bottom = 8.dp)
                        .semantics { heading() },
                )
                ItemDeMenu(texto = "Mudar nome", habilitado = habilitado, onClick = onMudarNome)
                if (etapaTipo != TipoEtapa.TAMANHO) ItemDeMenu(texto = "O cliente pode tirar", habilitado = habilitado, onClick = onTirar)
                if (etapaTipo != TipoEtapa.TAMANHO) ItemDeMenu(texto = "Dias em que tem", habilitado = habilitado, onClick = onDias)
                if (etapaTipo == TipoEtapa.SABORES) ItemDeMenu(texto = "Grupo", habilitado = habilitado, onClick = onGrupo)
                ItemDeMenu(texto = "Subir", habilitado = podeSubir, onClick = onSubir)
                ItemDeMenu(texto = "Descer", habilitado = podeDescer, onClick = onDescer)
                ItemDeMenu(
                    texto = if (ativa) "Desligar" else "Ligar",
                    habilitado = podeAlternarAtiva,
                    onClick = onAlternarAtiva,
                )
                if (ativa && etapaTipo != TipoEtapa.TAMANHO) {
                    Text(
                        text = "Acabou só hoje? Marque em \"O que tem hoje\".",
                        style = MaterialTheme.typography.bodySmall,
                        color = cores.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
                if (tetoAtingido) {
                    Text(
                        text = "Limite de $tetoOpcoes opções ligadas.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cores.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                if (etapaTipo == TipoEtapa.SABORES) {
                    MarcaDeMenu("Não mistura com outro", naoMistura, habilitado, onAlternarNaoMistura)
                }
                if (etapaTipo != TipoEtapa.TAMANHO) {
                    MarcaDeMenu("Tem álcool (+18)", alcool, habilitado, onAlternarAlcool)
                }
                HorizontalDivider(
                    color = cores.outlineVariant,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
                ItemDeMenu(
                    texto = "Apagar",
                    habilitado = habilitado,
                    destrutivo = true,
                    onClick = onApagar,
                )
                TextButton(
                    onClick = onCancelar,
                    enabled = habilitado,
                    colors = ButtonDefaults.textButtonColors(contentColor = cores.onSurfaceVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text("Cancelar", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun PerguntaDesligada(habilitado: Boolean, onLigar: () -> Unit, modifier: Modifier = Modifier) {
    val cores = MaterialTheme.colorScheme
    Surface(
        shape = FORMA_CARTAO,
        color = cores.surfaceVariant,
        shadowElevation = 0.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Pergunta desligada. O cliente não vê.",
                style = MaterialTheme.typography.bodyLarge,
                color = cores.onSurface,
            )
            Button(onClick = onLigar, enabled = habilitado, shape = MaterialTheme.shapes.small, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Ligar pergunta", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun MarcaDeMenu(texto: String, marcado: Boolean, habilitado: Boolean, onAlternar: () -> Unit) {
    val cores = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(FORMA_LINHA_TOCAVEL)
            .toggleable(value = marcado, enabled = habilitado, role = Role.Checkbox, onValueChange = { onAlternar() })
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        QuadradoMarcacao(marcado = marcado)
        Text(
            text = texto,
            style = MaterialTheme.typography.bodyLarge,
            color = if (habilitado) cores.onSurface else cores.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ItemDeMenu(
    texto: String,
    habilitado: Boolean,
    destrutivo: Boolean = false,
    onClick: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    val cor = when {
        !habilitado -> cores.onSurfaceVariant.copy(alpha = 0.5f)
        destrutivo -> cores.error
        else -> cores.onSurface
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(FORMA_LINHA_TOCAVEL)
            .clickable(enabled = habilitado, role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text = texto,
            style = MaterialTheme.typography.bodyLarge,
            color = cor,
        )
    }
}

@Composable
private fun QuadradoMarcacao(marcado: Boolean) {
    val cores = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(20.dp)
            .clip(FORMA_QUADRADO)
            .then(
                if (marcado) {
                    Modifier.background(cores.primary)
                } else {
                    Modifier.border(1.5.dp, cores.outline, FORMA_QUADRADO)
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DialogoConfirmacao(
    titulo: String,
    texto: String,
    rotuloConfirmar: String,
    habilitado: Boolean,
    onConfirmar: () -> Unit,
    onCancelar: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    BasicAlertDialog(
        onDismissRequest = { if (habilitado) onCancelar() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .padding(horizontal = MARGEM_LATERAL)
                .widthIn(max = 560.dp)
                .fillMaxWidth(),
            shape = FORMA_DIALOGO,
            color = cores.surface,
            shadowElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = titulo,
                    style = MaterialTheme.typography.titleLarge,
                    color = cores.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = texto,
                    style = MaterialTheme.typography.bodyMedium,
                    color = cores.onSurfaceVariant,
                )
                Button(
                    onClick = onConfirmar,
                    enabled = habilitado,
                    shape = MaterialTheme.shapes.medium,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = cores.error,
                        contentColor = cores.onError,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text(rotuloConfirmar, style = MaterialTheme.typography.titleMedium)
                }
                TextButton(
                    onClick = onCancelar,
                    enabled = habilitado,
                    colors = ButtonDefaults.textButtonColors(contentColor = cores.onSurfaceVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text("Cancelar", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun coresDaChave() = SwitchDefaults.colors(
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

// ---- Apoio puro

private val porNomePtBr: Comparator<String> = run {
    val collator = Collator.getInstance(LOCALE_PT_BR).apply { strength = Collator.SECONDARY }
    Comparator { a, b -> synchronized(collator) { collator.compare(a, b) } }
}

private fun tituloLimpo(texto: String): String =
    texto.trim().replaceFirstChar { it.uppercase(LOCALE_PT_BR) }

private fun normalizarBusca(texto: String): String {
    val decomposto = Normalizer.normalize(texto.trim(), Normalizer.Form.NFD)
    return MARCAS_DIACRITICAS.replace(decomposto, "").lowercase(LOCALE_PT_BR)
}

private fun opcoesOrdenadas(
    rascunho: CardapioDaCasa,
    etapaId: String,
    somenteAtivas: Boolean,
): List<Pair<OpcaoDaEtapa, OpcaoDaCasa>> {
    val listaPorId = rascunho.lista.associateBy { it.id }
    return rascunho.opcoes
        .filter { it.etapaId == etapaId && (!somenteAtivas || it.ativa) }
        .mapNotNull { op -> listaPorId[op.opcaoDaCasaId]?.let { op to it } }
        .sortedWith(
            compareBy<Pair<OpcaoDaEtapa, OpcaoDaCasa>> { it.first.ordem }
                .thenBy(porNomePtBr) { it.second.nome }
                .thenBy { it.first.id },
        )
        // A mesma ordem do WhatsApp: grupo junto ("Tradicionais", depois "Especiais").
        .groupBy { it.first.grupo }.values.flatten()
}

/** Sobe ou desce uma casa. Na divisa entre dois grupos, a opção passa para o grupo vizinho; sozinha no grupo, é o grupo que muda de lugar. */
private fun moverOpcao(
    rascunho: CardapioDaCasa,
    etapaId: String,
    opcaoId: String,
    delta: Int,
): CardapioDaCasa {
    val ordenadas = opcoesOrdenadas(rascunho, etapaId, somenteAtivas = false).map { it.first }.toMutableList()
    val idx = ordenadas.indexOfFirst { it.id == opcaoId }
    val destino = idx + delta
    if (idx < 0 || destino !in ordenadas.indices) return rascunho
    val grupoVizinho = ordenadas[destino].grupo
    val grupo = ordenadas[idx].grupo
    val sozinha = grupo != null && ordenadas.count { it.grupo == grupo } == 1
    val trocaDeGrupo = grupo != grupoVizinho && !sozinha
    when {
        grupo == grupoVizinho -> ordenadas.add(destino, ordenadas.removeAt(idx))
        sozinha -> {
            val movida = ordenadas.removeAt(idx)
            ordenadas.add(if (delta < 0) ordenadas.indexOfFirst { it.grupo == grupoVizinho } else ordenadas.indexOfLast { it.grupo == grupoVizinho } + 1, movida)
        }
    }
    val novasOrdens = HashMap<String, Int>(ordenadas.size)
    ordenadas.forEachIndexed { i, op -> novasOrdens[op.id] = i }
    return rascunho.copy(
        opcoes = rascunho.opcoes.map { op ->
            novasOrdens[op.id]?.let { op.copy(ordem = it, grupo = if (trocaDeGrupo && op.id == opcaoId) grupoVizinho else op.grupo) } ?: op
        },
    )
}

private fun atualizarPrecoOpcao(
    rascunho: CardapioDaCasa,
    item: Item,
    etapa: Etapa,
    opcaoId: String,
    tamanhoId: String?,
    cents: Long?,
): CardapioDaCasa {
    val atualizado = rascunho.comPreco(item.id, opcaoId, tamanhoId, cents)
    // Garante preço num lugar só na opção: gravar por tamanho limpa o geral; gravar geral limpa o mapa.
    return atualizado.copy(
        opcoes = atualizado.opcoes.map { op ->
            if (op.id != opcaoId) {
                op
            } else if (tamanhoId != null) {
                if (op.precoCents != null) op.copy(precoCents = null) else op
            } else if (etapa.tipo != TipoEtapa.TAMANHO && op.precoPorTamanho.isNotEmpty()) {
                op.copy(precoPorTamanho = emptyMap())
            } else {
                op
            }
        },
    )
}

private fun sugestoesDaCasa(
    busca: String,
    lista: List<OpcaoDaCasa>,
    naEtapa: List<Pair<OpcaoDaEtapa, OpcaoDaCasa>>,
): List<OpcaoDaCasa> {
    val termo = normalizarBusca(busca)
    if (termo.isEmpty()) return emptyList()
    val idsNaEtapa = naEtapa.mapTo(HashSet()) { it.first.opcaoDaCasaId }
    val nomesNaEtapa = naEtapa.mapTo(HashSet()) { it.second.nome.trim().lowercase(LOCALE_PT_BR) }
    val vistos = HashSet<String>()
    return lista
        .asSequence()
        .filter { op ->
            val nomeKey = op.nome.trim().lowercase(LOCALE_PT_BR)
            op.id !in idsNaEtapa && nomeKey !in nomesNaEtapa && vistos.add(nomeKey)
        }
        .mapNotNull { op ->
            val norm = normalizarBusca(op.nome)
            if (!norm.contains(termo)) null else (norm.startsWith(termo) to op)
        }
        .sortedWith(
            compareByDescending<Pair<Boolean, OpcaoDaCasa>> { it.first }
                .thenBy(porNomePtBr) { it.second.nome },
        )
        .map { it.second }
        .take(MAX_SUGESTOES)
        .toList()
}

private fun textoParaCampo(cents: Long): String {
    val reais = cents / 100L
    val frac = (cents % 100L).toString().padStart(2, '0')
    return "$reais,$frac"
}

/** O texto do campo sem "R$" nem espaços nas pontas. Nada além disso é reescrito enquanto ela digita. */
private fun limparTextoDinheiro(raw: String): String =
    REGEX_PREFIXO_REAIS.replace(raw.trim { it.isWhitespace() || it == '\u00A0' }, "")
        .trim { it.isWhitespace() || it == '\u00A0' }

/**
 * Lê o que está no campo como a dona lê: a vírgula separa os centavos; sem vírgula, o último ponto com até 2 dígitos
 * depois também ("1.80" = 1,80; "18.00" = 18,00) e com 3 é milhar ("1.800" = 1.800,00). `null` = não é um valor.
 */
private fun parseDinheiroEmCentavos(raw: String): Long? {
    val texto = limparTextoDinheiro(raw)
    val virgula = texto.indexOf(',')
    val ponto = texto.lastIndexOf('.')
    val separador = when {
        virgula >= 0 -> virgula
        ponto >= 0 && texto.length - ponto - 1 <= 2 -> ponto
        else -> texto.length
    }
    val inteiro = texto.substring(0, separador)
    val fracStr = texto.drop(separador + 1)
    if (inteiro.isEmpty() && fracStr.isEmpty()) return null
    if ('.' in inteiro && !REGEX_MILHAR.matches(inteiro)) return null
    val digitos = inteiro.replace(".", "")
    if (digitos.length > 9 || !digitos.all(Char::isDigit)) return null
    if (fracStr.length > 2 || !fracStr.all(Char::isDigit)) return null
    val reais = digitos.trimStart('0').ifEmpty { "0" }.toLongOrNull() ?: return null
    if (reais > Cents.MAX / 100L) return null
    val frac = fracStr.padEnd(2, '0').toLongOrNull() ?: return null
    val total = try {
        Cents.plus(Cents.times(reais, 100), frac)
    } catch (_: ArithmeticException) {
        return null
    }
    return total.takeIf(Cents::isValid)
}

// Formata separador de milhar (ex.: "2200" -> "2.200") mantendo o mapeamento exato do cursor.
private val TransformacaoMilhar = VisualTransformation { text ->
    val original = text.text
    val virgula = original.indexOf(',')
    val fimInteiro = if (virgula >= 0) virgula else original.length
    // Com ponto digitado por ela, o texto aparece como está: outro ponto por cima mudaria o que se lê.
    if (fimInteiro <= 3 || '.' in original) {
        return@VisualTransformation TransformedText(text, OffsetMapping.Identity)
    }
    val sb = StringBuilder(original.length + fimInteiro / 3)
    val origParaTrans = IntArray(original.length + 1)
    val transParaOrig = ArrayList<Int>(original.length + fimInteiro / 3 + 1)
    for (i in 0 until fimInteiro) {
        val restantes = fimInteiro - i
        if (i > 0 && restantes % 3 == 0) {
            sb.append('.')
            transParaOrig.add(i)
        }
        origParaTrans[i] = sb.length
        sb.append(original[i])
        transParaOrig.add(i)
    }
    for (i in fimInteiro until original.length) {
        origParaTrans[i] = sb.length
        sb.append(original[i])
        transParaOrig.add(i)
    }
    origParaTrans[original.length] = sb.length
    transParaOrig.add(original.length)
    val mapa = object : OffsetMapping {
        override fun originalToTransformed(offset: Int): Int =
            origParaTrans[offset.coerceIn(0, original.length)]

        override fun transformedToOriginal(offset: Int): Int =
            transParaOrig[offset.coerceIn(0, sb.length)]
    }
    TransformedText(AnnotatedString(sb.toString()), mapa)
}
