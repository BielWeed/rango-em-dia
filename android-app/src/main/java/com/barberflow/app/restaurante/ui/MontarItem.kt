package com.barberflow.app.restaurante.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.barberflow.app.adega.ui.AdegaMoney
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.Contem
import com.barberflow.app.cardapio.Defeito
import com.barberflow.app.cardapio.Dias
import com.barberflow.app.cardapio.MAX_VARIOS
import com.barberflow.app.cardapio.ExemploDaConta
import com.barberflow.app.cardapio.Ingrediente
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.Limite
import com.barberflow.app.cardapio.LinhaDaEtapa
import com.barberflow.app.cardapio.MotivoSumiu
import com.barberflow.app.cardapio.OndeFicaOPreco
import com.barberflow.app.cardapio.Situacao
import com.barberflow.app.cardapio.TipoEtapa
import com.barberflow.app.cardapio.cabeMaisUm
import com.barberflow.app.cardapio.comCopiaDoItem
import com.barberflow.app.cardapio.comEtapa
import com.barberflow.app.cardapio.comNome
import com.barberflow.app.cardapio.comPreco
import com.barberflow.app.cardapio.conferir
import com.barberflow.app.cardapio.exemploDaConta
import com.barberflow.app.cardapio.linhasDasEtapas
import com.barberflow.app.cardapio.perguntasDesligadas
import com.barberflow.app.cardapio.lugaresDoPreco
import com.barberflow.app.cardapio.mensagemDoProblema
import com.barberflow.app.cardapio.oQueContem
import com.barberflow.app.cardapio.oQuePodeTirar
import com.barberflow.app.cardapio.ondeFicaOPreco
import com.barberflow.app.cardapio.precoEm
import com.barberflow.app.cardapio.situacao
import com.barberflow.app.cardapio.textoDosDias
import com.barberflow.app.ui.ladosLivres
import com.barberflow.app.ui.safeBottomBarPadding
import java.time.LocalDate
import java.util.Locale

private val FormaCartaoItem = RoundedCornerShape(20.dp)
private val FormaDialogoItem = RoundedCornerShape(24.dp)
private val FormaLinhaItem = RoundedCornerShape(12.dp)
private val FormaQuadradoItem = RoundedCornerShape(6.dp)

private const val MAX_NOME_ITEM = 80
private const val MAX_DESCRICAO_ITEM = 240
private const val MAX_NOME_ETAPA = 60
private const val MAX_NOME_INGREDIENTE = 60
private const val ESCALA_EMPILHAR_ITEM = 1.5f
private const val TRAVA_TOQUE_MS = 250L
private val LOCALE_PT_BR_ITEM: Locale = Locale.forLanguageTag("pt-BR")

private val DIAS_SEMANA_ITEM: List<Pair<Int, String>> = listOf(
    1 to "Segunda",
    2 to "Terça",
    3 to "Quarta",
    4 to "Quinta",
    5 to "Sexta",
    6 to "Sábado",
    7 to "Domingo",
)

internal val IngredientesSaver: Saver<List<Ingrediente>, Any> = listSaver(
    save = { lista -> lista.flatMap { listOf(it.id, it.nome) } },
    restore = { flat ->
        flat.chunked(2).mapNotNull { par ->
            if (par.size == 2) Ingrediente(par[0], par[1]) else null
        }
    },
)

private val ContemSaver: Saver<Set<Contem>, Any> = listSaver(
    save = { conjunto -> conjunto.map { it.name } },
    restore = { lista -> lista.mapNotNull { runCatching { Contem.valueOf(it) }.getOrNull() }.toSet() },
)

internal val DiasSetSaver: Saver<Set<Int>, Any> = listSaver(
    save = { conjunto -> conjunto.sorted().map { it.toString() } },
    restore = { lista -> lista.mapNotNull { it.toIntOrNull() }.toSet() },
)

@Composable
internal fun MontarItem(
    rascunho: CardapioDaCasa,
    itemId: String,
    dia: LocalDate,
    mudou: Boolean,
    ocupado: Boolean,
    novoId: () -> String,
    onMudar: (CardapioDaCasa) -> Unit,
    onPergunta: (etapaId: String) -> Unit,
    onTestar: () -> Unit,
    onSalvar: () -> Unit,
    onApagar: () -> Unit,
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

    val empilhar = LocalDensity.current.fontScale > ESCALA_EMPILHAR_ITEM
    val categoria = remember(rascunho.categorias, item.categoriaId) {
        rascunho.categorias.firstOrNull { it.id == item.categoriaId }
    }
    val cardapio = remember(rascunho.cardapios, categoria?.cardapioId) {
        categoria?.let { cat -> rascunho.cardapios.firstOrNull { it.id == cat.cardapioId } }
    }
    val subtituloCardapio = remember(cardapio?.nome) {
        val nome = cardapio?.nome?.trim().orEmpty()
        if (nome.isNotEmpty()) "Cardápio $nome" else ""
    }
    val variosDeUmaVez = categoria?.variosDeUmaVez == true

    val linhasEtapas = remember(rascunho, itemId) { linhasDasEtapas(rascunho, itemId) + perguntasDesligadas(rascunho, itemId) }
    val jaTemTamanho = remember(rascunho.etapas, itemId) {
        rascunho.etapas.any { it.itemId == itemId && it.tipo == TipoEtapa.TAMANHO }
    }
    val jaTemSabores = remember(rascunho.etapas, itemId) {
        rascunho.etapas.any { it.itemId == itemId && it.tipo == TipoEtapa.SABORES }
    }
    val detalhePreco = remember(rascunho, itemId) { ondeFicaOPreco(rascunho, itemId) }
    val lugaresPreco = remember(rascunho, itemId) { lugaresDoPreco(rascunho, itemId) }
    val detalheTirar = remember(rascunho, itemId) { oQuePodeTirar(rascunho, itemId) }
    val detalheContem = remember(item) { oQueContem(item) }
    val detalheDias = remember(item.dias) { textoDosDias(item.dias.iso) }
    val exemplo = remember(rascunho, itemId, dia) { exemploDaConta(rascunho, itemId, dia) }
    val motivoSemExemplo = remember(rascunho, item, dia, exemplo) {
        if (exemplo == null) motivoSemExemploDoItem(rascunho, item, dia) else null
    }
    val problemas = remember(rascunho) { conferir(rascunho) }
    val primeiroDefeito = remember(problemas) { problemas.firstOrNull()?.let(::mensagemDoProblema) }

    // Estados de diálogos e rascunhos de digitação sobrevivem à rotação.
    var editandoNome by rememberSaveable { mutableStateOf(false) }
    var nomeDigitado by rememberSaveable { mutableStateOf("") }
    var descricaoDigitada by rememberSaveable { mutableStateOf("") }

    var criandoPergunta by rememberSaveable { mutableStateOf(false) }
    var pedindoNomeEscolha by rememberSaveable { mutableStateOf(false) }
    var nomeEscolha by rememberSaveable { mutableStateOf("") }

    var editandoPreco by rememberSaveable { mutableStateOf(false) }
    var lugarPrecoNome by rememberSaveable { mutableStateOf(OndeFicaOPreco.ITEM.name) }
    var precoDigitado by rememberSaveable { mutableStateOf("") }

    var editandoRetiraveis by rememberSaveable { mutableStateOf(false) }
    var retiraveisEditados by rememberSaveable(stateSaver = IngredientesSaver) { mutableStateOf(emptyList()) }
    var novoIngredienteTexto by rememberSaveable { mutableStateOf("") }
    var erroNovoIngrediente by rememberSaveable { mutableStateOf<String?>(null) }

    var editandoContem by rememberSaveable { mutableStateOf(false) }
    var contemEditado by rememberSaveable(stateSaver = ContemSaver) { mutableStateOf(emptySet()) }

    var editandoDias by rememberSaveable { mutableStateOf(false) }
    var editandoCategoria by rememberSaveable { mutableStateOf(false) }
    var diasEditados by rememberSaveable(stateSaver = DiasSetSaver) { mutableStateOf(emptySet()) }

    var confirmarApagar by rememberSaveable { mutableStateOf(false) }
    var confirmarTamanho by rememberSaveable(itemId) { mutableStateOf(false) }
    var pedirConfirmacaoSaida by rememberSaveable { mutableStateOf(false) }
    var avisoCopia by rememberSaveable(itemId) { mutableStateOf(false) }
    var copiaNaoCoube by rememberSaveable(itemId) { mutableStateOf(false) }

    // Trava toque duplo no mesmo quadro sem prender o botão caso a gravação falhe antes de `ocupado` virar true.
    var enviandoSalvar by remember { mutableStateOf(false) }
    var copiando by remember { mutableStateOf(false) }
    var ultimoToqueCopiar by remember { mutableLongStateOf(-TRAVA_TOQUE_MS) }
    var ultimoToqueTestar by remember { mutableLongStateOf(-TRAVA_TOQUE_MS) }

    LaunchedEffect(enviandoSalvar, ocupado) {
        if (enviandoSalvar && !ocupado) {
            enviandoSalvar = false
        }
    }
    LaunchedEffect(copiando, rascunho) {
        if (copiando) {
            copiando = false
        }
    }
    LaunchedEffect(mudou) {
        if (!mudou) {
            avisoCopia = false
            copiaNaoCoube = false
        }
    }

    val podeSalvar = mudou && !ocupado && primeiroDefeito == null

    fun atualizarItem(transformar: (Item) -> Item) {
        if (ocupado) return
        val novo = rascunho.copy(
            itens = rascunho.itens.map { atual -> if (atual.id == itemId) transformar(atual) else atual },
        )
        onMudar(novo)
    }

    fun criarEtapa(tipo: TipoEtapa, nome: String, limite: Limite) {
        if (ocupado) return
        var idGerado: String? = null
        val atualizado = rascunho.comEtapa(itemId, tipo, nome, limite) {
            novoId().also { idGerado = it }
        }
        val criadoId = idGerado
        criandoPergunta = false
        pedindoNomeEscolha = false
        nomeEscolha = ""
        if (criadoId != null && atualizado != rascunho) {
            onMudar(atualizado)
            onPergunta(criadoId)
        }
    }

    fun tentarVoltar() {
        if (mudou) {
            pedirConfirmacaoSaida = true
        } else {
            onVoltar()
        }
    }

    fun clicarSalvar() {
        if (mudou && !ocupado && primeiroDefeito == null && !enviandoSalvar) {
            enviandoSalvar = true
            onSalvar()
        }
    }

    fun clicarCopiar() {
        if (ocupado || copiando) return
        val agora = SystemClock.uptimeMillis()
        if (agora - ultimoToqueCopiar < TRAVA_TOQUE_MS) return
        val copiado = rascunho.comCopiaDoItem(itemId, nomeDaCopia(item.nome), novoId)
        if (copiado != rascunho) {
            copiando = true
            ultimoToqueCopiar = agora
            onMudar(copiado)
            avisoCopia = true
        } else {
            copiaNaoCoube = !rascunho.cabeMaisUm(item.categoriaId)
        }
    }

    fun clicarTestar() {
        if (ocupado) return
        val agora = SystemClock.uptimeMillis()
        if (agora - ultimoToqueTestar < TRAVA_TOQUE_MS) return
        ultimoToqueTestar = agora
        onTestar()
    }

    BackHandler(enabled = true) { tentarVoltar() }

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
                .padding(bottom = 24.dp),
        ) {
            // start = 12.dp + 12.dp internos do IconButton (48.dp) alinha o ícone à margem de 24.dp.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 24.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = { tentarVoltar() },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Voltar",
                        tint = cores.onSurface,
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(FormaLinhaItem)
                        .clickable(enabled = !ocupado, role = Role.Button) {
                            nomeDigitado = item.nome
                            descricaoDigitada = item.descricao
                            editandoNome = true
                        }
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        text = item.nome,
                        style = MaterialTheme.typography.headlineMedium,
                        color = cores.onSurface,
                        modifier = Modifier.semantics { heading() },
                    )
                }
            }

            if (subtituloCardapio.isNotEmpty()) {
                Text(
                    text = subtituloCardapio,
                    style = MaterialTheme.typography.bodyMedium,
                    color = cores.onSurfaceVariant,
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp),
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 24.dp, top = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "O que o robô pergunta",
                        style = MaterialTheme.typography.titleLarge,
                        color = cores.onSurface,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        text = "Na ordem. Toque para mudar.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = cores.onSurfaceVariant,
                    )
                }

                if (linhasEtapas.isEmpty()) {
                    Surface(
                        shape = FormaCartaoItem,
                        color = cores.surface,
                        border = BorderStroke(1.dp, cores.outlineVariant),
                        shadowElevation = 0.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Nenhuma pergunta. O cliente só escolhe a quantidade.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = cores.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                } else {
                    for (linha in linhasEtapas) {
                        CartaoEtapa(
                            linha = linha,
                            habilitado = !ocupado,
                            onClick = { if (!ocupado) onPergunta(linha.etapaId) },
                        )
                    }
                }

                if (variosDeUmaVez) {
                    Text(
                        text = "A categoria ${categoria?.nome.orEmpty()} vende vários de uma vez, sem perguntas. Para ter perguntas, mude a categoria do item logo abaixo.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = cores.onSurfaceVariant,
                    )
                } else {
                    OutlinedButton(
                        onClick = {
                            pedindoNomeEscolha = false
                            nomeEscolha = ""
                            criandoPergunta = true
                        },
                        enabled = !ocupado,
                        shape = MaterialTheme.shapes.medium,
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
                            text = "+ Outra pergunta",
                            style = MaterialTheme.typography.labelLarge,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                Text(
                    text = "Mais sobre o item",
                    style = MaterialTheme.typography.titleLarge,
                    color = cores.onSurface,
                    modifier = Modifier.semantics { heading() },
                )

                CartaoMaisSobreOItem(
                    detalhePreco = detalhePreco,
                    detalheTirar = detalheTirar,
                    detalheContem = detalheContem,
                    detalheDias = detalheDias,
                    detalheCategoria = categoria?.nome.orEmpty(),
                    temAlcool = item.alcool,
                    habilitado = !ocupado,
                    empilhar = empilhar,
                    onTocarPreco = {
                        lugarPrecoNome = item.ondeFicaOPreco.name
                        precoDigitado = item.precoCents?.let(AdegaMoney::inputText).orEmpty()
                        editandoPreco = true
                    },
                    onTocarTirar = {
                        retiraveisEditados = item.retiraveis
                        novoIngredienteTexto = ""
                        erroNovoIngrediente = null
                        editandoRetiraveis = true
                    },
                    onTocarContem = {
                        contemEditado = item.contem
                        editandoContem = true
                    },
                    onTocarDias = {
                        diasEditados = item.dias.iso
                        editandoDias = true
                    },
                    onTocarCategoria = { editandoCategoria = true },
                    onAlternarAlcool = { ligado ->
                        atualizarItem { it.copy(alcool = ligado) }
                    },
                )

                Spacer(Modifier.height(4.dp))

                CartaoExemploDaConta(
                    exemplo = exemplo,
                    motivoSemExemplo = motivoSemExemplo,
                )

                if (avisoCopia || copiaNaoCoube) {
                    Text(
                        text = if (avisoCopia) "Cópia criada. Salve para guardar." else "Não deu para copiar: esta categoria já tem $MAX_VARIOS itens. Passe um deles para outra categoria.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = cores.primary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    TextButton(
                        onClick = ::clicarCopiar,
                        enabled = !ocupado && !copiando,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = "Copiar item",
                            style = MaterialTheme.typography.labelLarge,
                            textAlign = TextAlign.Center,
                        )
                    }
                    TextButton(
                        onClick = { confirmarApagar = true },
                        enabled = !ocupado,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = cores.error,
                            disabledContentColor = cores.onSurfaceVariant,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = "Apagar item",
                            style = MaterialTheme.typography.labelLarge,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }

        BarraInferior(
            defeito = primeiroDefeito,
            empilhar = empilhar,
            // Com pergunta numa lista de "vários de uma vez" o teste diria que o pedido está cheio.
            podeTestar = !ocupado && problemas.none { it.defeito == Defeito.VARIOS_COM_ETAPAS },
            podeSalvar = podeSalvar,
            onTestar = ::clicarTestar,
            onSalvar = ::clicarSalvar,
        )
    }

    if (editandoNome) {
        DialogoNomeEDescricao(
            nome = nomeDigitado,
            descricao = descricaoDigitada,
            empilhar = empilhar,
            onMudarNome = { valor ->
                nomeDigitado = valor.replace('\n', ' ').replace('\r', ' ').take(MAX_NOME_ITEM)
            },
            onMudarDescricao = { valor ->
                descricaoDigitada = valor.take(MAX_DESCRICAO_ITEM)
            },
            onCancelar = { editandoNome = false },
            onPronto = {
                if (ocupado) return@DialogoNomeEDescricao
                val nomeLimpo = nomeDigitado.trim().replace(Regex("[\r\n]+"), " ").take(MAX_NOME_ITEM)
                if (nomeLimpo.isNotEmpty()) {
                    val descLimpa = descricaoDigitada.trim().take(MAX_DESCRICAO_ITEM)
                    atualizarItem { it.comNome(nomeLimpo).copy(descricao = descLimpa) }
                    editandoNome = false
                }
            },
        )
    }

    if (criandoPergunta) {
        DialogoNovaPergunta(
            mostrarTamanho = !jaTemTamanho,
            mostrarSabores = !jaTemSabores,
            pedindoNomeEscolha = pedindoNomeEscolha,
            nomeEscolha = nomeEscolha,
            empilhar = empilhar,
            onEscolherTamanho = {
                // Com tamanho, cada sabor tem um preço por tamanho: o preço único que a casa já digitou some.
                val sabores = rascunho.etapas.filter { it.itemId == itemId && it.tipo == TipoEtapa.SABORES }.map { it.id }
                if (rascunho.opcoes.any { it.etapaId in sabores && it.precoCents != null }) {
                    criandoPergunta = false
                    confirmarTamanho = true
                } else {
                    criarEtapa(TipoEtapa.TAMANHO, "Tamanho", Limite(1, 1))
                }
            },
            onEscolherSabores = { criarEtapa(TipoEtapa.SABORES, "Sabores", Limite(1, 2)) },
            onEscolherEscolha = {
                nomeEscolha = ""
                pedindoNomeEscolha = true
            },
            onMudarNomeEscolha = { valor ->
                nomeEscolha = valor.replace('\n', ' ').replace('\r', ' ').take(MAX_NOME_ETAPA)
            },
            onConfirmarEscolha = {
                val nomeLimpo = nomeEscolha.trim().replace(Regex("[\r\n]+"), " ").take(MAX_NOME_ETAPA)
                if (nomeLimpo.isNotEmpty()) {
                    criarEtapa(TipoEtapa.ESCOLHA, nomeLimpo, Limite(0, 1))
                }
            },
            onCancelar = {
                criandoPergunta = false
                pedindoNomeEscolha = false
                nomeEscolha = ""
            },
        )
    }

    if (editandoPreco) {
        val lugarEscolhido = runCatching { OndeFicaOPreco.valueOf(lugarPrecoNome) }
            .getOrDefault(item.ondeFicaOPreco)
            .let { if (it in lugaresPreco) it else OndeFicaOPreco.ITEM }
        val vaiApagarPrecos = remember(rascunho, item, lugarEscolhido) {
            temPrecosQueSeraoApagados(rascunho, item, lugarEscolhido)
        }
        DialogoOndeFicaOPreco(
            lugares = lugaresPreco,
            lugarEscolhido = lugarEscolhido,
            precoTexto = precoDigitado,
            vaiApagarPrecos = vaiApagarPrecos,
            empilhar = empilhar,
            onEscolherLugar = { novoLugar -> lugarPrecoNome = novoLugar.name },
            onMudarPreco = { precoDigitado = it },
            onCancelar = { editandoPreco = false },
            onPronto = { centavos ->
                if (ocupado) return@DialogoOndeFicaOPreco
                val atualizado = if (lugarEscolhido == OndeFicaOPreco.ITEM) {
                    val trocado = if (item.ondeFicaOPreco != OndeFicaOPreco.ITEM) {
                        rascunho.precoEm(itemId, OndeFicaOPreco.ITEM)
                    } else {
                        rascunho
                    }
                    trocado.comPreco(itemId, null, null, centavos)
                } else {
                    rascunho.precoEm(itemId, lugarEscolhido)
                }
                onMudar(atualizado)
                editandoPreco = false
            },
        )
    }

    if (editandoRetiraveis) {
        DialogoRetiraveis(
            ingredientes = retiraveisEditados,
            novoTexto = novoIngredienteTexto,
            erroNovo = erroNovoIngrediente,
            empilhar = empilhar,
            onMudarTexto = { valor ->
                novoIngredienteTexto = valor.replace('\n', ' ').replace('\r', ' ').take(MAX_NOME_INGREDIENTE)
                erroNovoIngrediente = null
            },
            onAcrescentar = {
                val limpo = limparNomeIngrediente(novoIngredienteTexto)
                if (limpo.isNotEmpty()) {
                    if (ingredienteJaExiste(retiraveisEditados, limpo)) {
                        erroNovoIngrediente = "Já está na lista."
                    } else {
                        retiraveisEditados = retiraveisEditados + Ingrediente(novoId(), limpo)
                        novoIngredienteTexto = ""
                        erroNovoIngrediente = null
                    }
                }
            },
            onRemover = { idRemover ->
                retiraveisEditados = retiraveisEditados.filterNot { it.id == idRemover }
                erroNovoIngrediente = null
            },
            onCancelar = {
                erroNovoIngrediente = null
                editandoRetiraveis = false
            },
            onPronto = {
                if (ocupado) return@DialogoRetiraveis
                val limpo = limparNomeIngrediente(novoIngredienteTexto)
                val listaFinal = if (limpo.isNotEmpty()) {
                    if (ingredienteJaExiste(retiraveisEditados, limpo)) {
                        erroNovoIngrediente = "Já está na lista."
                        return@DialogoRetiraveis
                    }
                    retiraveisEditados + Ingrediente(novoId(), limpo)
                } else {
                    retiraveisEditados
                }
                novoIngredienteTexto = ""
                erroNovoIngrediente = null
                atualizarItem { it.copy(retiraveis = listaFinal) }
                editandoRetiraveis = false
            },
        )
    }

    if (editandoContem) {
        DialogoContem(
            marcados = contemEditado,
            onAlternar = { alvo ->
                contemEditado = if (alvo in contemEditado) contemEditado - alvo else contemEditado + alvo
            },
            onCancelar = { editandoContem = false },
            onPronto = {
                if (ocupado) return@DialogoContem
                atualizarItem { it.copy(contem = contemEditado) }
                editandoContem = false
            },
        )
    }

    if (editandoDias) {
        DialogoDiasDoItem(
            marcados = diasEditados,
            onAlternar = { diaIso ->
                diasEditados = if (diaIso in diasEditados) diasEditados - diaIso else diasEditados + diaIso
            },
            onCancelar = { editandoDias = false },
            onPronto = {
                if (ocupado) return@DialogoDiasDoItem
                if (diasEditados.isNotEmpty()) {
                    atualizarItem { it.copy(dias = Dias(diasEditados)) }
                    editandoDias = false
                }
            },
        )
    }

    if (editandoCategoria && categoria != null) {
        DialogoCategoria(
            rascunho = rascunho,
            itemId = itemId,
            atual = categoria,
            novoId = novoId,
            habilitado = !ocupado,
            onFechar = { editandoCategoria = false },
            onMudar = { novo ->
                editandoCategoria = false
                if (!ocupado && novo != rascunho) onMudar(novo)
            },
        )
    }

    if (confirmarTamanho) {
        DialogoConfirmarApagar(
            titulo = "Criar tamanhos?",
            texto = "Cada sabor passa a ter um preço por tamanho. Os preços que você já colocou nos sabores somem, e você coloca os novos.",
            botao = "Criar tamanhos",
            habilitado = !ocupado,
            onCancelar = { confirmarTamanho = false },
            onConfirmar = {
                if (!confirmarTamanho || ocupado) return@DialogoConfirmarApagar
                confirmarTamanho = false
                criarEtapa(TipoEtapa.TAMANHO, "Tamanho", Limite(1, 1))
            },
        )
    }

    if (confirmarApagar) {
        DialogoConfirmarApagar(
            titulo = "Apagar ${item.nome}?",
            texto = "O item e as perguntas dele saem do cardápio.",
            botao = "Apagar",
            habilitado = !ocupado,
            onCancelar = { confirmarApagar = false },
            onConfirmar = {
                if (!confirmarApagar || ocupado) return@DialogoConfirmarApagar
                confirmarApagar = false
                onApagar()
            },
        )
    }

    if (pedirConfirmacaoSaida) {
        DialogoSairSemSalvarItem(
            onContinuar = { pedirConfirmacaoSaida = false },
            onSair = {
                if (!pedirConfirmacaoSaida) return@DialogoSairSemSalvarItem
                pedirConfirmacaoSaida = false
                onVoltar()
            },
        )
    }
}

@Composable
private fun CartaoEtapa(
    linha: LinhaDaEtapa,
    habilitado: Boolean,
    onClick: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    // Surface clicável funde os textos filhos para o leitor de tela ler número, nome, opções e regra juntos.
    Surface(
        onClick = onClick,
        enabled = habilitado,
        shape = FormaCartaoItem,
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
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .sizeIn(minWidth = 32.dp, minHeight = 32.dp)
                    .clip(CircleShape)
                    .background(cores.primaryContainer)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = linha.numero.toString(),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = cores.onPrimaryContainer,
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = linha.nome,
                    style = MaterialTheme.typography.titleMedium,
                    color = cores.onSurface,
                )
                Text(
                    text = linha.opcoes,
                    style = MaterialTheme.typography.bodyMedium,
                    color = cores.onSurface,
                )
                val alerta = linha.alerta
                if (alerta != null) {
                    Text(
                        text = alerta,
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                        color = cores.error,
                    )
                } else {
                    Text(
                        text = linha.regra,
                        style = MaterialTheme.typography.bodySmall,
                        color = cores.onSurfaceVariant,
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = cores.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CartaoMaisSobreOItem(
    detalhePreco: String,
    detalheTirar: String,
    detalheContem: String,
    detalheDias: String,
    detalheCategoria: String,
    temAlcool: Boolean,
    habilitado: Boolean,
    empilhar: Boolean,
    onTocarPreco: () -> Unit,
    onTocarTirar: () -> Unit,
    onTocarContem: () -> Unit,
    onTocarDias: () -> Unit,
    onTocarCategoria: () -> Unit,
    onAlternarAlcool: (Boolean) -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    Surface(
        shape = FormaCartaoItem,
        color = cores.surface,
        border = BorderStroke(1.dp, cores.outlineVariant),
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            LinhaComMudar(
                titulo = "Onde fica o preço",
                detalhe = detalhePreco,
                habilitado = habilitado,
                empilhar = empilhar,
                onClick = onTocarPreco,
            )
            HorizontalDivider(thickness = 1.dp, color = cores.outlineVariant)
            LinhaComMudar(
                titulo = "O cliente pode tirar",
                detalhe = detalheTirar,
                habilitado = habilitado,
                empilhar = empilhar,
                onClick = onTocarTirar,
            )
            HorizontalDivider(thickness = 1.dp, color = cores.outlineVariant)
            LinhaComMudar(
                titulo = "Contém",
                detalhe = detalheContem,
                habilitado = habilitado,
                empilhar = empilhar,
                onClick = onTocarContem,
            )
            HorizontalDivider(thickness = 1.dp, color = cores.outlineVariant)
            LinhaComMudar(
                titulo = "Dias",
                detalhe = detalheDias,
                habilitado = habilitado,
                empilhar = empilhar,
                onClick = onTocarDias,
            )
            HorizontalDivider(thickness = 1.dp, color = cores.outlineVariant)
            LinhaComMudar(
                titulo = "Categoria",
                detalhe = detalheCategoria,
                habilitado = habilitado,
                empilhar = empilhar,
                onClick = onTocarCategoria,
            )
            HorizontalDivider(thickness = 1.dp, color = cores.outlineVariant)
            LinhaAlcool(
                ligado = temAlcool,
                habilitado = habilitado,
                empilhar = empilhar,
                onAlternar = onAlternarAlcool,
            )
        }
    }
}

@Composable
private fun LinhaComMudar(
    titulo: String,
    detalhe: String,
    habilitado: Boolean,
    empilhar: Boolean,
    onClick: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    val corAcao = if (habilitado) cores.primary else cores.onSurfaceVariant
    if (empilhar) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clickable(enabled = habilitado, role = Role.Button, onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = titulo,
                style = MaterialTheme.typography.titleMedium,
                color = cores.onSurface,
            )
            if (detalhe.isNotEmpty()) {
                Text(
                    text = detalhe,
                    style = MaterialTheme.typography.bodyMedium,
                    color = cores.onSurfaceVariant,
                )
            }
            Text(
                text = "Mudar",
                style = MaterialTheme.typography.labelLarge,
                color = corAcao,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clickable(enabled = habilitado, role = Role.Button, onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = titulo,
                    style = MaterialTheme.typography.titleMedium,
                    color = cores.onSurface,
                )
                if (detalhe.isNotEmpty()) {
                    Text(
                        text = detalhe,
                        style = MaterialTheme.typography.bodyMedium,
                        color = cores.onSurfaceVariant,
                    )
                }
            }
            Text(
                text = "Mudar",
                style = MaterialTheme.typography.labelLarge,
                color = corAcao,
            )
        }
    }
}

@Composable
private fun LinhaAlcool(
    ligado: Boolean,
    habilitado: Boolean,
    empilhar: Boolean,
    onAlternar: (Boolean) -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    val blocoTexto: @Composable (Modifier) -> Unit = { mod ->
        Column(
            modifier = mod
                .clickable(enabled = habilitado, onClick = { onAlternar(!ligado) })
                .heightIn(min = 48.dp)
                .padding(
                    start = 16.dp,
                    end = if (empilhar) 16.dp else 8.dp,
                    top = 14.dp,
                    bottom = if (empilhar) 8.dp else 14.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = "Tem álcool (+18)",
                style = MaterialTheme.typography.titleMedium,
                color = cores.onSurface,
            )
            Text(
                text = "Se ligar, o robô pergunta a idade",
                style = MaterialTheme.typography.bodyMedium,
                color = cores.onSurfaceVariant,
            )
        }
    }

    if (empilhar) {
        Column(modifier = Modifier.fillMaxWidth()) {
            blocoTexto(Modifier.fillMaxWidth())
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                ChaveAlcool(ligado = ligado, habilitado = habilitado, onAlternar = onAlternar)
            }
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            blocoTexto(Modifier.weight(1f))
            Box(
                modifier = Modifier.padding(end = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                ChaveAlcool(ligado = ligado, habilitado = habilitado, onAlternar = onAlternar)
            }
        }
    }
}

@Composable
private fun ChaveAlcool(
    ligado: Boolean,
    habilitado: Boolean,
    onAlternar: (Boolean) -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .sizeIn(minWidth = 52.dp, minHeight = 48.dp)
            .toggleable(
                value = ligado,
                enabled = habilitado,
                role = Role.Switch,
                onValueChange = { novo -> if (habilitado) onAlternar(novo) },
            )
            .semantics { contentDescription = "Tem álcool (+18)" },
        contentAlignment = Alignment.Center,
    ) {
        Switch(
            checked = ligado,
            onCheckedChange = null,
            enabled = habilitado,
            colors = SwitchDefaults.colors(
                checkedThumbColor = cores.onTertiary,
                checkedTrackColor = cores.tertiary,
                checkedBorderColor = cores.tertiary,
                uncheckedThumbColor = cores.surface,
                uncheckedTrackColor = cores.surfaceVariant,
                uncheckedBorderColor = cores.outline,
                disabledCheckedThumbColor = cores.onTertiary,
                disabledCheckedTrackColor = cores.tertiary.copy(alpha = 0.5f),
                disabledCheckedBorderColor = cores.tertiary.copy(alpha = 0.5f),
                disabledUncheckedThumbColor = cores.surface,
                disabledUncheckedTrackColor = cores.surfaceVariant,
                disabledUncheckedBorderColor = cores.outlineVariant,
            ),
        )
    }
}

@Composable
private fun CartaoExemploDaConta(
    exemplo: ExemploDaConta?,
    motivoSemExemplo: String?,
) {
    val cores = MaterialTheme.colorScheme
    Surface(
        shape = FormaCartaoItem,
        color = cores.surface,
        border = BorderStroke(1.dp, cores.outlineVariant),
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (exemplo != null) {
                Text(
                    text = exemplo.escolha,
                    style = MaterialTheme.typography.bodyMedium,
                    color = cores.onSurfaceVariant,
                )
                Text(
                    text = exemplo.conta,
                    style = MaterialTheme.typography.titleMedium,
                    color = cores.onSurface,
                )
            } else {
                Text(
                    text = motivoSemExemplo ?: "Falta preço para o item aparecer para o cliente.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = cores.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun BarraInferior(
    defeito: String?,
    empilhar: Boolean,
    podeTestar: Boolean,
    podeSalvar: Boolean,
    onTestar: () -> Unit,
    onSalvar: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .ladosLivres()
            .safeBottomBarPadding()
            .padding(horizontal = 24.dp, vertical = 16.dp),
    ) {
        if (defeito != null) {
            Text(
                text = defeito,
                style = MaterialTheme.typography.bodySmall,
                color = cores.error,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (empilhar) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BotaoTestarConversa(
                    habilitado = podeTestar,
                    onClick = onTestar,
                    modifier = Modifier.fillMaxWidth(),
                )
                BotaoSalvarItem(
                    habilitado = podeSalvar,
                    onClick = onSalvar,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BotaoTestarConversa(
                    habilitado = podeTestar,
                    onClick = onTestar,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
                BotaoSalvarItem(
                    habilitado = podeSalvar,
                    onClick = onSalvar,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
            }
        }
    }
}

@Composable
private fun BotaoTestarConversa(
    habilitado: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cores = MaterialTheme.colorScheme
    OutlinedButton(
        onClick = onClick,
        enabled = habilitado,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, if (habilitado) cores.outline else cores.outlineVariant),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = cores.onSurface,
            disabledContentColor = cores.onSurfaceVariant,
        ),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
        modifier = modifier.heightIn(min = 56.dp),
    ) {
        Text(
            text = "Testar conversa",
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun BotaoSalvarItem(
    habilitado: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cores = MaterialTheme.colorScheme
    Button(
        onClick = onClick,
        enabled = habilitado,
        shape = MaterialTheme.shapes.medium,
        colors = ButtonDefaults.buttonColors(
            containerColor = cores.primary,
            contentColor = cores.onPrimary,
            disabledContainerColor = cores.surfaceVariant,
            disabledContentColor = cores.onSurfaceVariant,
        ),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
        modifier = modifier.heightIn(min = 56.dp),
    ) {
        Text(
            text = "Salvar",
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DialogoBase(
    onDismissRequest: () -> Unit,
    conteudo: @Composable () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    BasicAlertDialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .widthIn(max = 560.dp)
                .fillMaxWidth(),
            shape = FormaDialogoItem,
            color = cores.surface,
            shadowElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .imePadding()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                conteudo()
            }
        }
    }
}

@Composable
private fun BotoesCancelarEPronto(
    prontoHabilitado: Boolean,
    empilhar: Boolean,
    onCancelar: () -> Unit,
    onPronto: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    if (empilhar) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = onPronto,
                enabled = prontoHabilitado,
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(
                    containerColor = cores.primary,
                    contentColor = cores.onPrimary,
                    disabledContainerColor = cores.surfaceVariant,
                    disabledContentColor = cores.onSurfaceVariant,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text("Pronto", style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
            }
            OutlinedButton(
                onClick = onCancelar,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, cores.outlineVariant),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = cores.onSurface),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text("Cancelar", style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
            }
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = onCancelar,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, cores.outlineVariant),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = cores.onSurface),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .heightIn(min = 48.dp),
            ) {
                Text("Cancelar", style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
            }
            Button(
                onClick = onPronto,
                enabled = prontoHabilitado,
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(
                    containerColor = cores.primary,
                    contentColor = cores.onPrimary,
                    disabledContainerColor = cores.surfaceVariant,
                    disabledContentColor = cores.onSurfaceVariant,
                ),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .heightIn(min = 48.dp),
            ) {
                Text("Pronto", style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun DialogoNomeEDescricao(
    nome: String,
    descricao: String,
    empilhar: Boolean,
    onMudarNome: (String) -> Unit,
    onMudarDescricao: (String) -> Unit,
    onCancelar: () -> Unit,
    onPronto: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    val nomeValido = nome.trim().isNotEmpty()
    DialogoBase(onDismissRequest = onCancelar) {
        Text(
            text = "Nome e descrição",
            style = MaterialTheme.typography.titleLarge,
            color = cores.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        OutlinedTextField(
            value = nome,
            onValueChange = onMudarNome,
            label = { Text("Nome") },
            singleLine = true,
            isError = !nomeValido,
            supportingText = {
                Text(
                    text = if (!nomeValido) "Coloque um nome." else "${nome.length}/$MAX_NOME_ITEM",
                    modifier = if (!nomeValido) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier,
                )
            },
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                imeAction = ImeAction.Next,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = descricao,
            onValueChange = onMudarDescricao,
            label = { Text("Descrição") },
            minLines = 2,
            maxLines = 4,
            supportingText = { Text("${descricao.length}/$MAX_DESCRICAO_ITEM") },
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                imeAction = ImeAction.Done,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        BotoesCancelarEPronto(
            prontoHabilitado = nomeValido,
            empilhar = empilhar,
            onCancelar = onCancelar,
            onPronto = onPronto,
        )
    }
}

@Composable
private fun DialogoNovaPergunta(
    mostrarTamanho: Boolean,
    mostrarSabores: Boolean,
    pedindoNomeEscolha: Boolean,
    nomeEscolha: String,
    empilhar: Boolean,
    onEscolherTamanho: () -> Unit,
    onEscolherSabores: () -> Unit,
    onEscolherEscolha: () -> Unit,
    onMudarNomeEscolha: (String) -> Unit,
    onConfirmarEscolha: () -> Unit,
    onCancelar: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    DialogoBase(onDismissRequest = onCancelar) {
        Text(
            text = "O que o robô vai perguntar?",
            style = MaterialTheme.typography.titleLarge,
            color = cores.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        if (!pedindoNomeEscolha) {
            if (mostrarTamanho) {
                OpcaoTipoPergunta(
                    titulo = "Tamanho",
                    detalhe = "P, M e G",
                    onClick = onEscolherTamanho,
                )
            }
            if (mostrarSabores) {
                OpcaoTipoPergunta(
                    titulo = "Sabores",
                    detalhe = "Partes do mesmo item: metade e metade",
                    onClick = onEscolherSabores,
                )
            }
            OpcaoTipoPergunta(
                titulo = "Escolha",
                detalhe = "Mistura, acompanhamentos, borda, adicionais",
                onClick = onEscolherEscolha,
            )
            TextButton(
                onClick = onCancelar,
                colors = ButtonDefaults.textButtonColors(contentColor = cores.onSurfaceVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text("Cancelar", style = MaterialTheme.typography.labelLarge)
            }
        } else {
            val nomeValido = nomeEscolha.trim().isNotEmpty()
            OutlinedTextField(
                value = nomeEscolha,
                onValueChange = onMudarNomeEscolha,
                label = { Text("Nome da pergunta") },
                placeholder = { Text("Ex.: Borda, Acompanhamentos") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { if (nomeValido) onConfirmarEscolha() }),
                modifier = Modifier.fillMaxWidth(),
            )
            BotoesCancelarEPronto(
                prontoHabilitado = nomeValido,
                empilhar = empilhar,
                onCancelar = onCancelar,
                onPronto = onConfirmarEscolha,
            )
        }
    }
}

@Composable
private fun OpcaoTipoPergunta(
    titulo: String,
    detalhe: String,
    onClick: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = FormaLinhaItem,
        color = cores.surface,
        border = BorderStroke(1.dp, cores.outlineVariant),
        shadowElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = titulo,
                style = MaterialTheme.typography.titleMedium,
                color = cores.onSurface,
            )
            Text(
                text = detalhe,
                style = MaterialTheme.typography.bodyMedium,
                color = cores.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DialogoOndeFicaOPreco(
    lugares: List<OndeFicaOPreco>,
    lugarEscolhido: OndeFicaOPreco,
    precoTexto: String,
    vaiApagarPrecos: Boolean,
    empilhar: Boolean,
    onEscolherLugar: (OndeFicaOPreco) -> Unit,
    onMudarPreco: (String) -> Unit,
    onCancelar: () -> Unit,
    onPronto: (centavos: Long?) -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    val limpo = precoTexto.trim()
    val centavos = remember(limpo) {
        // ",50" é cinquenta centavos, como no preço das opções.
        val comZero = if (limpo.startsWith(',') || limpo.startsWith('.')) "0$limpo" else limpo
        if (limpo.isEmpty()) null else AdegaMoney.parseBrlCents(comZero)
    }
    val precoInvalido = lugarEscolhido == OndeFicaOPreco.ITEM && limpo.isNotEmpty() && centavos == null

    DialogoBase(onDismissRequest = onCancelar) {
        Text(
            text = "Onde fica o preço",
            style = MaterialTheme.typography.titleLarge,
            color = cores.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (lugar in lugares) {
                val selecionado = lugar == lugarEscolhido
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(FormaLinhaItem)
                        .selectable(
                            selected = selecionado,
                            role = Role.RadioButton,
                            onClick = { onEscolherLugar(lugar) },
                        )
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CirculoSelecao(selecionado = selecionado)
                    Text(
                        text = rotuloLugarPreco(lugar),
                        style = MaterialTheme.typography.bodyLarge,
                        color = cores.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        if (lugarEscolhido == OndeFicaOPreco.ITEM) {
            OutlinedTextField(
                value = precoTexto,
                onValueChange = onMudarPreco,
                label = { Text("Preço") },
                prefix = { Text("R$ ") },
                placeholder = { Text("0,00") },
                singleLine = true,
                isError = precoInvalido,
                supportingText = when {
                    precoInvalido -> {
                        {
                            Text(
                                text = "Preço inválido. Ex.: 22,00",
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            )
                        }
                    }
                    centavos != null -> {
                        { Text(AdegaMoney.format(centavos)) }
                    }
                    else -> null
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Done,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (vaiApagarPrecos) {
            Text(
                text = "Os preços de agora serão apagados.",
                style = MaterialTheme.typography.bodyMedium,
                color = cores.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }

        BotoesCancelarEPronto(
            prontoHabilitado = !precoInvalido,
            empilhar = empilhar,
            onCancelar = onCancelar,
            onPronto = { onPronto(if (lugarEscolhido == OndeFicaOPreco.ITEM) centavos else null) },
        )
    }
}

@Composable
internal fun DialogoRetiraveis(
    ingredientes: List<Ingrediente>,
    novoTexto: String,
    erroNovo: String?,
    empilhar: Boolean,
    onMudarTexto: (String) -> Unit,
    onAcrescentar: () -> Unit,
    onRemover: (String) -> Unit,
    onCancelar: () -> Unit,
    onPronto: () -> Unit,
    explicacao: String = "Do produto inteiro. O que é só de uma opção, como a cebola da calabresa, muda na própria opção.",
) {
    val cores = MaterialTheme.colorScheme
    val podeAcrescentar = novoTexto.trim().isNotEmpty()
    DialogoBase(onDismissRequest = onCancelar) {
        Text(
            text = "O cliente pode tirar",
            style = MaterialTheme.typography.titleLarge,
            color = cores.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = explicacao,
            style = MaterialTheme.typography.bodyMedium,
            color = cores.onSurfaceVariant,
        )

        if (ingredientes.isNotEmpty()) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                ingredientes.forEachIndexed { indice, ing ->
                    if (indice > 0) {
                        HorizontalDivider(thickness = 1.dp, color = cores.outlineVariant)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = ing.nome,
                            style = MaterialTheme.typography.bodyLarge,
                            color = cores.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = { onRemover(ing.id) },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Apagar ${ing.nome}",
                                tint = cores.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        val campoNovoIngrediente: @Composable (Modifier) -> Unit = { mod ->
            OutlinedTextField(
                value = novoTexto,
                onValueChange = onMudarTexto,
                label = { Text("Novo ingrediente") },
                placeholder = { Text("Ex.: Cebola") },
                singleLine = true,
                isError = erroNovo != null,
                supportingText = erroNovo?.let { msg ->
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
                keyboardActions = KeyboardActions(onDone = { if (podeAcrescentar) onAcrescentar() }),
                modifier = mod,
            )
        }
        val botaoAdicionar: @Composable (Modifier) -> Unit = { mod ->
            OutlinedButton(
                onClick = onAcrescentar,
                enabled = podeAcrescentar,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, if (podeAcrescentar) cores.outline else cores.outlineVariant),
                modifier = mod.heightIn(min = 48.dp),
            ) {
                Text("Adicionar", style = MaterialTheme.typography.labelLarge)
            }
        }

        if (empilhar) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                campoNovoIngrediente(Modifier.fillMaxWidth())
                botaoAdicionar(Modifier.fillMaxWidth())
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                campoNovoIngrediente(Modifier.weight(1f))
                Box(modifier = Modifier.padding(top = 8.dp)) {
                    botaoAdicionar(Modifier)
                }
            }
        }

        BotoesCancelarEPronto(
            prontoHabilitado = true,
            empilhar = empilhar,
            onCancelar = onCancelar,
            onPronto = onPronto,
        )
    }
}

@Composable
private fun DialogoContem(
    marcados: Set<Contem>,
    onAlternar: (Contem) -> Unit,
    onCancelar: () -> Unit,
    onPronto: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    DialogoBase(onDismissRequest = onCancelar) {
        Text(
            text = "Contém",
            style = MaterialTheme.typography.titleLarge,
            color = cores.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        Column(modifier = Modifier.fillMaxWidth()) {
            for (alvo in Contem.entries) {
                val marcado = alvo in marcados
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(FormaLinhaItem)
                        .toggleable(
                            value = marcado,
                            enabled = true,
                            role = Role.Checkbox,
                            onValueChange = { onAlternar(alvo) },
                        )
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    QuadradoSelecao(marcado = marcado)
                    Text(
                        text = rotuloContem(alvo),
                        style = MaterialTheme.typography.bodyLarge,
                        color = cores.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        Button(
            onClick = onPronto,
            shape = MaterialTheme.shapes.medium,
            colors = ButtonDefaults.buttonColors(
                containerColor = cores.primary,
                contentColor = cores.onPrimary,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
        ) {
            Text("Pronto", style = MaterialTheme.typography.titleMedium)
        }
        TextButton(
            onClick = onCancelar,
            colors = ButtonDefaults.textButtonColors(contentColor = cores.onSurfaceVariant),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
        ) {
            Text("Cancelar", style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
internal fun DialogoDiasDoItem(
    marcados: Set<Int>,
    explicacao: String? = null,
    onAlternar: (Int) -> Unit,
    onCancelar: () -> Unit,
    onPronto: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    DialogoBase(onDismissRequest = onCancelar) {
        Text(
            text = "Dias",
            style = MaterialTheme.typography.titleLarge,
            color = cores.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        if (explicacao != null) Text(text = explicacao, style = MaterialTheme.typography.bodyMedium, color = cores.onSurfaceVariant)
        Column(modifier = Modifier.fillMaxWidth()) {
            for ((diaIso, nome) in DIAS_SEMANA_ITEM) {
                val marcado = diaIso in marcados
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(FormaLinhaItem)
                        .toggleable(
                            value = marcado,
                            enabled = true,
                            role = Role.Checkbox,
                            onValueChange = { onAlternar(diaIso) },
                        )
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    QuadradoSelecao(marcado = marcado)
                    Text(
                        text = nome,
                        style = MaterialTheme.typography.bodyLarge,
                        color = cores.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        if (marcados.isEmpty()) {
            Text(
                text = "Marque pelo menos um dia.",
                style = MaterialTheme.typography.bodySmall,
                color = cores.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        Button(
            onClick = onPronto,
            enabled = marcados.isNotEmpty(),
            shape = MaterialTheme.shapes.medium,
            colors = ButtonDefaults.buttonColors(
                containerColor = cores.primary,
                contentColor = cores.onPrimary,
                disabledContainerColor = cores.surfaceVariant,
                disabledContentColor = cores.onSurfaceVariant,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
        ) {
            Text("Pronto", style = MaterialTheme.typography.titleMedium)
        }
        TextButton(
            onClick = onCancelar,
            colors = ButtonDefaults.textButtonColors(contentColor = cores.onSurfaceVariant),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
        ) {
            Text("Cancelar", style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
internal fun DialogoConfirmarApagar(
    titulo: String,
    texto: String,
    botao: String,
    habilitado: Boolean,
    onCancelar: () -> Unit,
    onConfirmar: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    DialogoBase(onDismissRequest = onCancelar) {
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
                disabledContainerColor = cores.surfaceVariant,
                disabledContentColor = cores.onSurfaceVariant,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
        ) {
            Text(botao, style = MaterialTheme.typography.titleMedium)
        }
        TextButton(
            onClick = onCancelar,
            colors = ButtonDefaults.textButtonColors(contentColor = cores.onSurfaceVariant),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
        ) {
            Text("Cancelar", style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun DialogoSairSemSalvarItem(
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
            text = "As mudanças neste item ainda não foram salvas.",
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

@Composable
private fun QuadradoSelecao(marcado: Boolean) {
    val cores = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(20.dp)
            .clip(FormaQuadradoItem)
            .then(
                if (marcado) {
                    Modifier.background(cores.primary)
                } else {
                    Modifier.border(1.5.dp, cores.outline, FormaQuadradoItem)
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
private fun CirculoSelecao(selecionado: Boolean) {
    val cores = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(20.dp)
            .clip(CircleShape)
            .border(
                width = if (selecionado) 2.dp else 1.5.dp,
                color = if (selecionado) cores.primary else cores.outline,
                shape = CircleShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (selecionado) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(cores.primary),
            )
        }
    }
}

private fun temPrecosQueSeraoApagados(
    c: CardapioDaCasa,
    item: Item,
    novoLugar: OndeFicaOPreco,
): Boolean {
    if (novoLugar == item.ondeFicaOPreco) return false
    val etapasDoItem = c.etapas.filter { it.itemId == item.id }.associateBy { it.id }
    val noItem = novoLugar != OndeFicaOPreco.ITEM && item.precoCents != null
    val nasEtapas = c.opcoes.any { op ->
        when (etapasDoItem[op.etapaId]?.tipo) {
            TipoEtapa.TAMANHO -> novoLugar != OndeFicaOPreco.TAMANHO &&
                (op.precoCents != null || op.precoPorTamanho.isNotEmpty())
            TipoEtapa.SABORES -> novoLugar != OndeFicaOPreco.SABORES &&
                (op.precoCents != null || op.precoPorTamanho.isNotEmpty())
            else -> false
        }
    }
    return noItem || nasEtapas
}

private fun rotuloLugarPreco(lugar: OndeFicaOPreco): String = when (lugar) {
    OndeFicaOPreco.ITEM -> "No item"
    OndeFicaOPreco.TAMANHO -> "No tamanho"
    OndeFicaOPreco.SABORES -> "Nos sabores"
}

private fun rotuloContem(contem: Contem): String = when (contem) {
    Contem.GLUTEN -> "Glúten"
    Contem.LEITE -> "Leite"
    Contem.OVO -> "Ovo"
    Contem.AMENDOIM -> "Amendoim"
    Contem.CASTANHAS -> "Castanhas"
    Contem.SOJA -> "Soja"
    Contem.PEIXE -> "Peixe"
    Contem.CRUSTACEOS -> "Crustáceos"
}

private fun nomeDaCopia(nomeOriginal: String): String {
    val sufixo = " 2"
    val limpo = nomeOriginal.trim()
    val base = limpo.take(MAX_NOME_ITEM - sufixo.length).trimEnd()
    return "$base$sufixo"
}

private fun limparNomeIngrediente(texto: String): String =
    texto.trim().replace(Regex("[\r\n]+"), " ").take(MAX_NOME_INGREDIENTE)

internal fun ingredienteJaExiste(lista: List<Ingrediente>, limpo: String): Boolean {
    val chave = limpo.lowercase(LOCALE_PT_BR_ITEM)
    return lista.any { it.nome.trim().lowercase(LOCALE_PT_BR_ITEM) == chave }
}

private fun limparTextoItem(nome: String): String = nome.filterNot { it in "*_~`" }.trim()

private fun minusculaNaFrase(nome: String): String =
    if (nome.length > 1 && nome[1].isLowerCase()) nome.replaceFirstChar { it.lowercase() } else nome

private fun motivoSemExemploDoItem(c: CardapioDaCasa, item: Item, dia: LocalDate): String {
    val sit = when (val hoje = situacao(c, item.id, dia)) {
        is Situacao.Sumiu -> if (hoje.motivo == MotivoSumiu.FORA_DO_DIA) {
            val proximoDia = (1L..7L).map(dia::plusDays).firstOrNull { it in item.dias }
            if (proximoDia != null) situacao(c, item.id, proximoDia) else hoje
        } else {
            hoje
        }
        is Situacao.AVenda -> hoje
    }
    return when (sit) {
        is Situacao.Sumiu -> when (sit.motivo) {
            MotivoSumiu.SEM_PRECO -> "Falta preço para o item aparecer para o cliente."
            MotivoSumiu.SEM_OPCAO -> {
                val pergunta = minusculaNaFrase(limparTextoItem(sit.onde))
                if (pergunta.isNotEmpty()) {
                    "Não aparece: faltam opções em $pergunta"
                } else {
                    "Não aparece: faltam opções"
                }
            }
            MotivoSumiu.ACABOU -> if (item.acabou?.soNoDia != null) {
                "ACABOU · só hoje, volta às 6h"
            } else {
                "ACABOU · até você religar"
            }
            MotivoSumiu.DESLIGADO -> when {
                !item.ativo -> "Não aparece: item desligado"
                c.categorias.firstOrNull { it.id == item.categoriaId }?.ativa != true ->
                    "Não aparece: categoria desligada"
                else -> "Não aparece: cardápio desligado"
            }
            MotivoSumiu.FORA_DO_DIA -> "Hoje não aparece"
        }
        is Situacao.AVenda -> "Falta preço para o item aparecer para o cliente."
    }
}
