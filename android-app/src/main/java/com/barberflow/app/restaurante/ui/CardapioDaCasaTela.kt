package com.barberflow.app.restaurante.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.barberflow.app.adega.ui.DialogoOpcoesCasa
import com.barberflow.app.adega.ui.OpcaoDialogoCasa
import com.barberflow.app.cardapio.Acabou
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.CasaAgora
import com.barberflow.app.cardapio.EstadoDoCardapio
import com.barberflow.app.cardapio.LinhaDoItem
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.cardapio.diaDaCasa
import com.barberflow.app.cardapio.estadoDoCardapio
import com.barberflow.app.cardapio.linhasDosItens
import com.barberflow.app.cardapio.mesmoNomeEmOutroLugar
import com.barberflow.app.cardapio.momento
import com.barberflow.app.cardapio.oQueTemHoje
import com.barberflow.app.cardapio.podeAcompanhar
import com.barberflow.app.cardapio.topoDoCardapio
import com.barberflow.app.messaging.safeTake
import com.barberflow.app.ui.AoLadoOuEmbaixo
import com.barberflow.app.ui.DialogoConfirmarApagar
import com.barberflow.app.ui.ladosLivres
import com.barberflow.app.ui.shell.TabHeader
import com.barberflow.app.ui.theme.BarberColors
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

private val LOCALE_PT_BR: Locale = Locale.forLanguageTag("pt-BR")
private val MARGEM_LATERAL = 24.dp
private val RAIO_CARTAO = 16.dp
private val FORMA_CARTAO_UNICO = RoundedCornerShape(RAIO_CARTAO)
private val FORMA_CARTAO_TOPO = RoundedCornerShape(topStart = RAIO_CARTAO, topEnd = RAIO_CARTAO)
private val FORMA_CARTAO_BASE = RoundedCornerShape(bottomStart = RAIO_CARTAO, bottomEnd = RAIO_CARTAO)
private val FORMA_ESTADO = RoundedCornerShape(20.dp)
private val FORMA_BOTAO_FLUTUANTE = RoundedCornerShape(20.dp)
private val FORMA_DIALOGO = RoundedCornerShape(24.dp)
private const val ESCALA_EMPILHAR = 1.5f

private data class GrupoDeItens(
    val categoriaId: String,
    val nomeCategoria: String,
    val linhas: List<LinhaDoItem>,
)

private enum class AlvoAcabou { ITEM, OPCAO }

private data class PerguntaAcabou(
    val alvo: AlvoAcabou,
    val id: String,
    val nome: String,
)

private val PerguntaAcabouSaver: Saver<PerguntaAcabou?, Any> = listSaver(
    save = { p -> if (p == null) emptyList() else listOf(p.alvo.name, p.id, p.nome) },
    restore = { lista ->
        if (lista.size < 3) {
            null
        } else {
            runCatching { PerguntaAcabou(AlvoAcabou.valueOf(lista[0]), lista[1], lista[2]) }.getOrNull()
        }
    },
)

/** O que ela acabou de desligar ou religar, para perguntar do mesmo produto em outro lugar do cardápio. */
private data class ConferirNome(val alvo: AlvoAcabou, val id: String, val nome: String, val ligou: Boolean)

private val ConferirNomeSaver: Saver<ConferirNome?, Any> = listSaver(
    save = { p -> if (p == null) emptyList() else listOf(p.alvo.name, p.id, p.nome, p.ligou.toString()) },
    restore = { l -> if (l.size < 4) null else runCatching { ConferirNome(AlvoAcabou.valueOf(l[0]), l[1], l[2], l[3].toBoolean()) }.getOrNull() },
)

@Composable
internal fun CardapioDaCasaTela(
    cardapio: CardapioDaCasa,
    turnos: List<Turno>,
    casa: CasaAgora,
    agora: Instant,
    fuso: ZoneId,
    ocupado: Boolean,
    onInstalacao: () -> Unit,
    onHorarios: () -> Unit,
    onItem: (itemId: String) -> Unit,
    onNovoItem: (cardapioId: String) -> Unit,
    onAcabouItem: (itemId: String, acabou: Acabou?) -> Unit,
    onAcabouOpcao: (opcaoDaCasaId: String, acabou: Acabou?) -> Unit,
    onAdicionarCardapio: () -> Unit,
    onMudarNome: (cardapioId: String, nome: String) -> Unit,
    onApagarCardapio: (cardapioId: String) -> Unit,
    onMudarTipo: (cardapioId: String, tipo: TipoCardapio) -> Unit = { _, _ -> },
    onAcabouTambem: (itens: Set<String>, opcoes: Set<String>, acabou: Acabou?) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier,
) {
    val cores = MaterialTheme.colorScheme
    val empilhar = LocalDensity.current.fontScale > ESCALA_EMPILHAR
    val dia = remember(agora, fuso) { diaDaCasa(agora, fuso) }
    val overline = remember(cardapio, dia) { topoDoCardapio(cardapio, dia).uppercase(LOCALE_PT_BR) }

    val cardapiosAtivos = remember(cardapio.cardapios) {
        cardapio.cardapios.filter { it.ativo }.sortedBy { it.ordem }
    }
    val inicialId = remember(cardapio.cardapios, cardapiosAtivos, turnos, casa, agora, fuso) {
        val m = momento(cardapio.cardapios, turnos, casa, agora, fuso)
        val valendo = m.valendo.mapTo(HashSet()) { it.cardapioId }.apply { addAll(m.acompanhantes) }
        cardapiosAtivos.firstOrNull { it.id in valendo }?.id ?: cardapiosAtivos.firstOrNull()?.id
    }
    var escolhidoId by rememberSaveable { mutableStateOf(inicialId) }
    val cardapioEscolhido = remember(cardapiosAtivos, escolhidoId, inicialId) {
        val atual = escolhidoId
        if (atual != null) {
            cardapiosAtivos.firstOrNull { it.id == atual } ?: cardapiosAtivos.firstOrNull()
        } else {
            cardapiosAtivos.firstOrNull { it.id == inicialId } ?: cardapiosAtivos.firstOrNull()
        }
    }
    LaunchedEffect(cardapiosAtivos, escolhidoId, inicialId) {
        val atual = escolhidoId
        if (atual == null && inicialId != null) {
            escolhidoId = inicialId
        } else if (atual != null && cardapiosAtivos.none { it.id == atual }) {
            escolhidoId = cardapiosAtivos.firstOrNull()?.id
        }
    }

    val estado = remember(cardapio, turnos, casa, cardapioEscolhido?.id, agora, fuso) {
        cardapioEscolhido?.let { estadoDoCardapio(cardapio, turnos, casa, it.id, agora, fuso) }
    }
    val gruposDeItens = remember(cardapio, cardapioEscolhido?.id, dia) {
        val id = cardapioEscolhido?.id ?: return@remember emptyList()
        agruparPorCategoria(cardapio, linhasDosItens(cardapio, id, dia))
    }
    val opcoesHoje = remember(cardapio, cardapioEscolhido?.id, dia) {
        cardapioEscolhido?.let { oQueTemHoje(cardapio, it.id, dia) }.orEmpty()
    }

    var perguntaAcabou by rememberSaveable(stateSaver = PerguntaAcabouSaver) {
        mutableStateOf<PerguntaAcabou?>(null)
    }

    // O cardápio no nome da pergunta: trocar de aba com ela aberta não pode apagar outro.
    var mudandoNomeId by rememberSaveable { mutableStateOf<String?>(null) }
    var apagandoId by rememberSaveable { mutableStateOf<String?>(null) }
    var juntandoId by rememberSaveable { mutableStateOf<String?>(null) }
    var separandoId by rememberSaveable { mutableStateOf<String?>(null) }
    var conferirNome by rememberSaveable(stateSaver = ConferirNomeSaver) { mutableStateOf<ConferirNome?>(null) }

    fun responderPergunta(acabou: Acabou) {
        // Zera a pergunta antes de avisar: um segundo toque no mesmo quadro já encontra nulo.
        val atual = perguntaAcabou ?: return
        if (ocupado) return
        perguntaAcabou = null
        conferirNome = ConferirNome(atual.alvo, atual.id, atual.nome, ligou = false)
        when (atual.alvo) {
            AlvoAcabou.ITEM -> onAcabouItem(atual.id, acabou)
            AlvoAcabou.OPCAO -> onAcabouOpcao(atual.id, acabou)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(cores.background)
            .ladosLivres(),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 8.dp, bottom = 96.dp),
        ) {
            item(key = "cabecalho", contentType = "cabecalho") {
                Box(Modifier.padding(horizontal = MARGEM_LATERAL)) {
                    TabHeader(
                        overline = overline,
                        title = "Cardápio",
                        onOpenInstalacao = { if (!ocupado) onInstalacao() },
                    )
                }
            }

            item(key = "chips", contentType = "chips") {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    contentPadding = PaddingValues(horizontal = MARGEM_LATERAL),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(cardapiosAtivos, key = { "cardapio-${it.id}" }) { itemCardapio ->
                        ChipDeCardapio(
                            nome = itemCardapio.nome,
                            escolhido = itemCardapio.id == cardapioEscolhido?.id,
                            habilitado = !ocupado,
                            onClick = { if (!ocupado) escolhidoId = itemCardapio.id },
                        )
                    }
                    item(key = "adicionar-cardapio") {
                        ChipAdicionarCardapio(
                            habilitado = !ocupado,
                            onClick = { if (!ocupado) onAdicionarCardapio() },
                        )
                    }
                }
            }

            if (estado != null) {
                item(key = "estado", contentType = "estado") {
                    CartaoDeEstado(
                        estado = estado,
                        habilitado = !ocupado,
                        empilhar = empilhar,
                        onClick = { if (!ocupado) onHorarios() },
                        modifier = Modifier
                            .padding(horizontal = MARGEM_LATERAL)
                            .padding(top = 12.dp),
                    )
                }
            }

            if (cardapioEscolhido != null) {
                if (gruposDeItens.isEmpty()) {
                    item(key = "sem-itens", contentType = "vazio") {
                        CartaoSemItens(
                            modifier = Modifier
                                .padding(horizontal = MARGEM_LATERAL)
                                .padding(top = 16.dp),
                        )
                    }
                } else {
                    val variasCategorias = gruposDeItens.size > 1
                    gruposDeItens.forEachIndexed { indiceGrupo, grupo ->
                        val mostrarTitulo = variasCategorias && grupo.nomeCategoria.isNotEmpty()
                        if (mostrarTitulo) {
                            item(key = "cat-${grupo.categoriaId}", contentType = "categoria") {
                                Text(
                                    text = grupo.nomeCategoria,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = cores.onSurfaceVariant,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = MARGEM_LATERAL)
                                        .padding(top = if (indiceGrupo == 0) 16.dp else 20.dp, bottom = 8.dp)
                                        .semantics { heading() },
                                )
                            }
                        }

                        itemsIndexed(
                            items = grupo.linhas,
                            key = { _, linha -> "item-${linha.itemId}" },
                            contentType = { _, _ -> "item" },
                        ) { index, linha ->
                            val primeiro = index == 0
                            val ultimo = index == grupo.linhas.lastIndex
                            val espacoTopo = if (primeiro && !mostrarTitulo) 16.dp else 0.dp
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = MARGEM_LATERAL)
                                    .then(if (espacoTopo > 0.dp) Modifier.padding(top = espacoTopo) else Modifier)
                                    .itemDeCartaoAgrupado(
                                        primeiro = primeiro,
                                        ultimo = ultimo,
                                        fundo = cores.surface,
                                        borda = cores.outlineVariant,
                                    ),
                            ) {
                                if (!primeiro) {
                                    HorizontalDivider(thickness = 1.dp, color = cores.outlineVariant)
                                }
                                LinhaComChave(
                                    nome = linha.nome,
                                    preco = linha.preco,
                                    detalhe = linha.detalhe,
                                    alerta = linha.alerta,
                                    ligado = linha.ligado,
                                    habilitado = !ocupado,
                                    chaveEmbaixo = empilhar,
                                    onLinhaClick = { if (!ocupado) onItem(linha.itemId) },
                                    onAlternar = { ligar ->
                                        if (ocupado) return@LinhaComChave
                                        if (ligar) {
                                            conferirNome = ConferirNome(AlvoAcabou.ITEM, linha.itemId, linha.nome, ligou = true)
                                            onAcabouItem(linha.itemId, null)
                                        } else {
                                            perguntaAcabou = PerguntaAcabou(AlvoAcabou.ITEM, linha.itemId, linha.nome)
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }

            if (opcoesHoje.isNotEmpty()) {
                item(key = "hoje-titulo", contentType = "secao") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = MARGEM_LATERAL)
                            .padding(top = 24.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "O que tem hoje",
                            style = MaterialTheme.typography.titleLarge,
                            color = cores.onSurface,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            text = "Desligou aqui, sai de todos os itens que têm essa opção.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = cores.onSurfaceVariant,
                        )
                    }
                }

                itemsIndexed(
                    items = opcoesHoje,
                    key = { _, opcao -> "opcao-${opcao.opcaoDaCasaId}" },
                    contentType = { _, _ -> "opcao" },
                ) { index, opcao ->
                    val primeiro = index == 0
                    val ultimo = index == opcoesHoje.lastIndex
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = MARGEM_LATERAL)
                            .itemDeCartaoAgrupado(
                                primeiro = primeiro,
                                ultimo = ultimo,
                                fundo = cores.surface,
                                borda = cores.outlineVariant,
                            ),
                    ) {
                        if (!primeiro) {
                            HorizontalDivider(thickness = 1.dp, color = cores.outlineVariant)
                        }
                        LinhaComChave(
                            nome = opcao.nome,
                            preco = null,
                            detalhe = opcao.detalhe,
                            alerta = opcao.alerta,
                            ligado = opcao.ligado,
                            habilitado = !ocupado,
                            chaveEmbaixo = empilhar,
                            onLinhaClick = null,
                            onAlternar = { ligar ->
                                if (ocupado) return@LinhaComChave
                                if (ligar) {
                                    conferirNome = ConferirNome(AlvoAcabou.OPCAO, opcao.opcaoDaCasaId, opcao.nome, ligou = true)
                                    onAcabouOpcao(opcao.opcaoDaCasaId, null)
                                } else {
                                    perguntaAcabou = PerguntaAcabou(AlvoAcabou.OPCAO, opcao.opcaoDaCasaId, opcao.nome)
                                }
                            },
                        )
                    }
                }
            }

            if (cardapioEscolhido != null) {
                item(key = "cuidar-do-cardapio", contentType = "cuidar") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = MARGEM_LATERAL)
                            .padding(top = 16.dp),
                    ) {
                        TextButton(
                            onClick = { mudandoNomeId = cardapioEscolhido.id },
                            enabled = !ocupado,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Text("Mudar o nome de ${cardapioEscolhido.nome}", style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
                        }
                        val acompanha = cardapioEscolhido.tipo == TipoCardapio.ACOMPANHANTE
                        if (acompanha || cardapio.podeAcompanhar(cardapioEscolhido.id, turnos)) {
                            TextButton(
                                onClick = {
                                    if (acompanha) separandoId = cardapioEscolhido.id else juntandoId = cardapioEscolhido.id
                                },
                                enabled = !ocupado,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) {
                                Text(
                                    if (acompanha) "Dar horário próprio a ${cardapioEscolhido.nome}" else "Vender ${cardapioEscolhido.nome} junto com os outros",
                                    style = MaterialTheme.typography.labelLarge,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                        // Com um cardápio só, apagar deixaria a casa sem nada: primeiro monta o outro.
                        if (cardapiosAtivos.size > 1) {
                            TextButton(
                                onClick = { apagandoId = cardapioEscolhido.id },
                                enabled = !ocupado,
                                colors = ButtonDefaults.textButtonColors(contentColor = cores.error, disabledContentColor = cores.onSurfaceVariant),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) {
                                Text("Apagar ${cardapioEscolhido.nome}", style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
            }
        }

        if (cardapioEscolhido != null) {
            BotaoNovoItem(
                habilitado = !ocupado,
                onClick = { if (!ocupado) onNovoItem(cardapioEscolhido.id) },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = MARGEM_LATERAL, bottom = 16.dp),
            )
        }
    }

    cardapiosAtivos.firstOrNull { it.id == mudandoNomeId }?.let { alvo ->
        DialogoNomeDoCardapio(
            nome = alvo.nome,
            habilitado = !ocupado,
            onCancelar = { mudandoNomeId = null },
            onPronto = { nome ->
                mudandoNomeId = null
                if (nome != alvo.nome) onMudarNome(alvo.id, nome)
            },
        )
    }

    cardapiosAtivos.firstOrNull { it.id == juntandoId }?.let { alvo ->
        DialogoConfirmarApagar(
            titulo = "Vender ${alvo.nome} junto?",
            texto = "${alvo.nome} aparece sempre que outro cardápio estiver aberto, como acontece com bebidas. O horário próprio some.",
            botao = "Vender junto",
            habilitado = !ocupado,
            onCancelar = { juntandoId = null },
            onConfirmar = {
                if (!ocupado && juntandoId != null) {
                    juntandoId = null
                    onMudarTipo(alvo.id, TipoCardapio.ACOMPANHANTE)
                }
            },
        )
    }

    cardapiosAtivos.firstOrNull { it.id == separandoId }?.let { alvo ->
        DialogoOpcoesCasa(
            titulo = "Dar horário próprio a ${alvo.nome}?",
            descricao = "${alvo.nome} para de vender até você marcar os dias e as horas. A tela de horários abre em seguida.",
            opcoes = listOf(
                OpcaoDialogoCasa("Dar horário próprio", preenchido = true) {
                    if (!ocupado && separandoId != null) {
                        separandoId = null
                        onMudarTipo(alvo.id, TipoCardapio.PRINCIPAL)
                    }
                },
            ),
            habilitado = !ocupado,
            onCancelar = { separandoId = null },
        )
    }

    cardapiosAtivos.firstOrNull { it.id == apagandoId }?.let { alvo ->
        val categorias = cardapio.categorias.filter { it.cardapioId == alvo.id }.mapTo(HashSet()) { it.id }
        val quantos = cardapio.itens.count { it.categoriaId in categorias }
        DialogoConfirmarApagar(
            titulo = "Apagar ${alvo.nome}?",
            texto = when (quantos) {
                0 -> "Os horários dele saem junto. Não dá para desfazer."
                1 -> "O item e os horários dele saem junto. Não dá para desfazer."
                else -> "Os $quantos itens e os horários dele saem junto. Não dá para desfazer."
            },
            botao = "Apagar",
            habilitado = !ocupado,
            onCancelar = { apagandoId = null },
            onConfirmar = {
                if (!ocupado && apagandoId != null) {
                    apagandoId = null
                    onApagarCardapio(alvo.id)
                }
            },
        )
    }

    val conferindo = conferirNome
    if (conferindo != null && !ocupado && perguntaAcabou == null) {
        val achado = when (conferindo.alvo) {
            AlvoAcabou.ITEM -> cardapio.itens.firstOrNull { it.id == conferindo.id }?.let { it.nome to it.acabou }
            AlvoAcabou.OPCAO -> cardapio.lista.firstOrNull { it.id == conferindo.id }?.let { it.nome to it.acabou }
        }
        // Só depois de a primeira mudança estar gravada: antes disso a comparação sairia ao contrário.
        val gravou = achado != null && (achado.second?.valeEm(dia) != true) == conferindo.ligou
        val outro = if (!gravou) null else remember(cardapio, conferindo, dia) {
            mesmoNomeEmOutroLugar(
                cardapio, achado!!.first, conferindo.ligou, dia,
                foraItem = conferindo.id.takeIf { conferindo.alvo == AlvoAcabou.ITEM }, foraOpcao = conferindo.id.takeIf { conferindo.alvo == AlvoAcabou.OPCAO },
            )
        }
        // Não há outro igual: a pergunta não fica guardada para aparecer sozinha quando ela criar um.
        if (gravou && outro == null) LaunchedEffect(conferindo) { conferirNome = null }
        if (outro != null) {
            val onde = outro.onde.joinToString(", ")
            DialogoOpcoesCasa(
                titulo = if (conferindo.ligou) "${conferindo.nome} voltou em $onde também?" else "${conferindo.nome} acabou em $onde também?",
                descricao = if (conferindo.ligou) "Lá continua desligado." else "Lá continua ligado, e o robô segue vendendo.",
                opcoes = listOf(
                    OpcaoDialogoCasa(if (conferindo.ligou) "Sim, ligar lá também" else "Sim, desligar lá também", preenchido = true) {
                        if (conferirNome != null) {
                            conferirNome = null
                            onAcabouTambem(outro.itens, outro.opcoes, achado?.second)
                        }
                    },
                ),
                habilitado = true,
                onCancelar = { conferirNome = null },
                voltar = "Não, só aqui",
            )
        }
    }

    val pergunta = perguntaAcabou
    if (pergunta != null) {
        DialogoAcabou(
            nome = pergunta.nome,
            habilitado = !ocupado,
            onSoHoje = { responderPergunta(Acabou(dia)) },
            onAteReligar = { responderPergunta(Acabou(null)) },
            onCancelar = { perguntaAcabou = null },
        )
    }
}

private fun agruparPorCategoria(
    cardapio: CardapioDaCasa,
    linhas: List<LinhaDoItem>,
): List<GrupoDeItens> {
    if (linhas.isEmpty()) return emptyList()
    val categoriaDoItem = cardapio.itens.associate { it.id to it.categoriaId }
    val nomeDaCategoria = cardapio.categorias.associate { it.id to it.nome.trim() }
    val grupos = LinkedHashMap<String, MutableList<LinhaDoItem>>()
    for (linha in linhas) {
        val categoriaId = categoriaDoItem[linha.itemId].orEmpty()
        grupos.getOrPut(categoriaId) { mutableListOf() }.add(linha)
    }
    return grupos.map { (categoriaId, lista) ->
        GrupoDeItens(
            categoriaId = categoriaId,
            nomeCategoria = nomeDaCategoria[categoriaId].orEmpty(),
            linhas = lista,
        )
    }
}

@Composable
private fun ChipDeCardapio(
    nome: String,
    escolhido: Boolean,
    habilitado: Boolean,
    onClick: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = habilitado,
        shape = CircleShape,
        color = if (escolhido) BarberColors.ChipSelected else cores.surface,
        border = if (escolhido) null else BorderStroke(1.dp, cores.outlineVariant),
        shadowElevation = 0.dp,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .semantics { selected = escolhido },
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = nome,
                style = MaterialTheme.typography.labelLarge,
                color = if (escolhido) cores.onSecondary else cores.onSurface,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun ChipAdicionarCardapio(
    habilitado: Boolean,
    onClick: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = habilitado,
        shape = CircleShape,
        color = cores.surface,
        border = BorderStroke(1.dp, cores.outlineVariant),
        shadowElevation = 0.dp,
        modifier = Modifier.heightIn(min = 48.dp),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "+ Adicionar",
                style = MaterialTheme.typography.labelLarge,
                color = cores.primary,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun CartaoDeEstado(
    estado: EstadoDoCardapio,
    habilitado: Boolean,
    empilhar: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cores = MaterialTheme.colorScheme
    val corBolinha = if (estado.valendo) BarberColors.Ok else cores.onSurfaceVariant
    val corTitulo = if (estado.valendo) cores.onPrimaryContainer else cores.onSurface
    val corDetalhe = if (estado.valendo) cores.onPrimaryContainer else cores.onSurfaceVariant
    val lineHeightTitulo = MaterialTheme.typography.titleMedium.lineHeight
    val alturaDaLinha = with(LocalDensity.current) {
        if (lineHeightTitulo.isSp) lineHeightTitulo.toDp() else 22.dp
    }

    Surface(
        onClick = onClick,
        enabled = habilitado,
        shape = FORMA_ESTADO,
        color = if (estado.valendo) cores.primaryContainer else cores.surfaceVariant,
        shadowElevation = 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
    ) {
        val blocoTexto: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.Top) {
                    Box(
                        modifier = Modifier
                            .padding(top = (alturaDaLinha / 2 - 4.dp).coerceAtLeast(0.dp))
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(corBolinha),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = estado.titulo,
                        style = MaterialTheme.typography.titleMedium,
                        color = corTitulo,
                    )
                }
                if (estado.detalhe.isNotEmpty()) {
                    Text(
                        text = estado.detalhe,
                        style = MaterialTheme.typography.bodyMedium,
                        color = corDetalhe,
                        modifier = Modifier.padding(start = 16.dp),
                    )
                }
            }
        }
        val linkHorarios: @Composable () -> Unit = {
            Text(
                text = "Horários",
                style = MaterialTheme.typography.labelLarge,
                color = cores.primary,
                modifier = if (empilhar) Modifier.padding(start = 16.dp) else Modifier.padding(start = 12.dp),
            )
        }

        if (empilhar) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                blocoTexto()
                linkHorarios()
            }
        } else {
            AoLadoOuEmbaixo(
                principal = blocoTexto,
                lateral = linkHorarios,
                vaoEmbaixo = 8.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            )
        }
    }
}

@Composable
private fun CartaoSemItens(modifier: Modifier = Modifier) {
    val cores = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = FORMA_CARTAO_UNICO,
        color = cores.surface,
        border = BorderStroke(1.dp, cores.outlineVariant),
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "Nenhum item neste cardápio",
                style = MaterialTheme.typography.titleMedium,
                color = cores.onSurface,
            )
            Text(
                text = "Toque em + Item para criar o primeiro.",
                style = MaterialTheme.typography.bodyMedium,
                color = cores.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LinhaComChave(
    nome: String,
    preco: String?,
    detalhe: String,
    alerta: String?,
    ligado: Boolean,
    habilitado: Boolean,
    chaveEmbaixo: Boolean,
    onLinhaClick: (() -> Unit)?,
    onAlternar: (Boolean) -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    val corNome = if (ligado) cores.onSurface else cores.onSurfaceVariant
    val corPreco = if (ligado) cores.onSurface else cores.onSurfaceVariant

    val blocoTexto: @Composable (Modifier) -> Unit = { mod ->
        Column(
            modifier = mod
                .then(
                    if (onLinhaClick != null) {
                        Modifier.clickable(
                            enabled = habilitado,
                            role = Role.Button,
                            onClick = onLinhaClick,
                        )
                    } else {
                        Modifier
                    },
                )
                .heightIn(min = 48.dp)
                .padding(
                    start = 16.dp,
                    end = if (chaveEmbaixo) 16.dp else 8.dp,
                    top = 14.dp,
                    bottom = if (chaveEmbaixo) 8.dp else 14.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = nome,
                style = MaterialTheme.typography.titleMedium,
                color = corNome,
            )
            if (!preco.isNullOrEmpty()) {
                Text(
                    text = preco,
                    style = MaterialTheme.typography.bodyMedium,
                    color = corPreco,
                )
            }
            if (alerta != null) {
                Text(
                    text = alerta,
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                    color = cores.error,
                )
            } else if (detalhe.isNotEmpty()) {
                Text(
                    text = detalhe,
                    style = MaterialTheme.typography.bodySmall,
                    color = cores.onSurfaceVariant,
                )
            }
        }
    }

    if (chaveEmbaixo) {
        Column(modifier = Modifier.fillMaxWidth()) {
            blocoTexto(Modifier.fillMaxWidth())
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                ChaveAcabou(
                    nome = nome,
                    ligado = ligado,
                    habilitado = habilitado,
                    onAlternar = onAlternar,
                )
            }
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 72.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            blocoTexto(Modifier.weight(1f))
            Box(
                modifier = Modifier.padding(end = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                ChaveAcabou(
                    nome = nome,
                    ligado = ligado,
                    habilitado = habilitado,
                    onAlternar = onAlternar,
                )
            }
        }
    }
}

@Composable
private fun ChaveAcabou(
    nome: String,
    ligado: Boolean,
    habilitado: Boolean,
    onAlternar: (Boolean) -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    val descricao = if (ligado) "$nome, tem hoje" else "$nome, acabou"
    Box(
        modifier = Modifier
            .sizeIn(minWidth = 52.dp, minHeight = 48.dp)
            .toggleable(
                value = ligado,
                enabled = habilitado,
                role = Role.Switch,
                onValueChange = { novo -> if (habilitado) onAlternar(novo) },
            )
            .semantics { contentDescription = descricao },
        contentAlignment = Alignment.Center,
    ) {
        Switch(
            checked = ligado,
            onCheckedChange = null,
            enabled = habilitado,
            colors = SwitchDefaults.colors(
                checkedThumbColor = cores.onTertiary,
                checkedTrackColor = BarberColors.Ok,
                checkedBorderColor = BarberColors.Ok,
                uncheckedThumbColor = cores.surface,
                uncheckedTrackColor = cores.surfaceVariant,
                uncheckedBorderColor = cores.outline,
                disabledCheckedThumbColor = cores.onTertiary,
                disabledCheckedTrackColor = BarberColors.Ok.copy(alpha = 0.5f),
                disabledCheckedBorderColor = BarberColors.Ok.copy(alpha = 0.5f),
                disabledUncheckedThumbColor = cores.surface,
                disabledUncheckedTrackColor = cores.surfaceVariant,
                disabledUncheckedBorderColor = cores.outlineVariant,
            ),
        )
    }
}

@Composable
private fun BotaoNovoItem(
    habilitado: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cores = MaterialTheme.colorScheme
    // Surface no lugar de FloatingActionButton para desligar de verdade com `ocupado` e manter sem sombra.
    Surface(
        onClick = onClick,
        enabled = habilitado,
        shape = FORMA_BOTAO_FLUTUANTE,
        color = if (habilitado) cores.primary else cores.surfaceVariant,
        contentColor = if (habilitado) cores.onPrimary else cores.onSurfaceVariant,
        shadowElevation = 0.dp,
        modifier = modifier.heightIn(min = 56.dp),
    ) {
        Box(
            modifier = Modifier
                .heightIn(min = 56.dp)
                .padding(horizontal = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "+ Item",
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

private const val MAX_NOME_CARDAPIO = 40

@Composable
private fun DialogoNomeDoCardapio(nome: String, habilitado: Boolean, onCancelar: () -> Unit, onPronto: (String) -> Unit) {
    var escrito by rememberSaveable { mutableStateOf(nome) }
    val pronto = escrito.trim()
    DialogoBase(onDismissRequest = onCancelar) {
        Text(
            text = "Nome do cardápio",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        OutlinedTextField(
            value = escrito,
            onValueChange = { escrito = safeTake(it.replace('\n', ' ').replace('\r', ' '), MAX_NOME_CARDAPIO) },
            label = { Text("Nome") },
            singleLine = true,
            isError = pronto.isEmpty(),
            supportingText = { Text(if (pronto.isEmpty()) "Coloque um nome." else "O cliente vê este nome na conversa.") },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth(),
        )
        BotaoDialogo(rotulo = "Salvar", preenchido = true, comBorda = false, habilitado = habilitado && pronto.isNotEmpty(), onClick = { onPronto(pronto) })
        BotaoDialogo(rotulo = "Cancelar", preenchido = false, comBorda = false, habilitado = true, onClick = onCancelar)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DialogoAcabou(
    nome: String,
    habilitado: Boolean,
    onSoHoje: () -> Unit,
    onAteReligar: () -> Unit,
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
                    .padding(horizontal = 20.dp, vertical = 24.dp),
            ) {
                Text(
                    text = "Acabou $nome?",
                    style = MaterialTheme.typography.titleLarge,
                    color = cores.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "O robô para de oferecer.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = cores.onSurfaceVariant,
                )
                Spacer(Modifier.height(20.dp))
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    BotaoDialogo(
                        rotulo = "Só hoje, volta às 6h",
                        preenchido = true,
                        comBorda = false,
                        habilitado = habilitado,
                        onClick = onSoHoje,
                    )
                    BotaoDialogo(
                        rotulo = "Até eu religar",
                        preenchido = false,
                        comBorda = true,
                        habilitado = habilitado,
                        onClick = onAteReligar,
                    )
                    BotaoDialogo(
                        rotulo = "Cancelar",
                        preenchido = false,
                        comBorda = false,
                        habilitado = habilitado,
                        onClick = onCancelar,
                    )
                }
            }
        }
    }
}

@Composable
private fun BotaoDialogo(
    rotulo: String,
    preenchido: Boolean,
    comBorda: Boolean,
    habilitado: Boolean,
    onClick: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = habilitado,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        shape = CircleShape,
        color = when {
            !habilitado && preenchido -> cores.surfaceVariant
            preenchido -> cores.primary
            else -> cores.surface
        },
        contentColor = when {
            !habilitado -> cores.onSurfaceVariant
            preenchido -> cores.onPrimary
            comBorda -> cores.onSurface
            else -> cores.onSurfaceVariant
        },
        border = if (comBorda) BorderStroke(1.dp, cores.outlineVariant) else null,
        shadowElevation = 0.dp,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = rotulo,
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Center,
            )
        }
    }
}

// Cada linha desenha a própria parte da borda externa do cartão para manter a lista virtualizada no LazyColumn.
private fun Modifier.itemDeCartaoAgrupado(
    primeiro: Boolean,
    ultimo: Boolean,
    fundo: Color,
    borda: Color,
    larguraBorda: Dp = 1.dp,
): Modifier {
    val forma = when {
        primeiro && ultimo -> FORMA_CARTAO_UNICO
        primeiro -> FORMA_CARTAO_TOPO
        ultimo -> FORMA_CARTAO_BASE
        else -> RectangleShape
    }
    return this
        .clip(forma)
        .background(fundo, forma)
        .drawWithCache {
            val traco = larguraBorda.toPx()
            val metade = traco / 2f
            val w = size.width
            val h = size.height
            val raioMax = minOf(RAIO_CARTAO.toPx(), w / 2f, h / 2f)
            val r = (raioMax - metade).coerceAtLeast(0f)
            val caminho = when {
                w <= traco || h <= 0f -> null
                primeiro && ultimo -> null
                primeiro -> Path().apply {
                    moveTo(metade, h)
                    lineTo(metade, metade + r)
                    if (r > 0f) {
                        arcTo(
                            rect = Rect(metade, metade, metade + 2f * r, metade + 2f * r),
                            startAngleDegrees = 180f,
                            sweepAngleDegrees = 90f,
                            forceMoveTo = false,
                        )
                    }
                    lineTo(w - metade - r, metade)
                    if (r > 0f) {
                        arcTo(
                            rect = Rect(w - metade - 2f * r, metade, w - metade, metade + 2f * r),
                            startAngleDegrees = 270f,
                            sweepAngleDegrees = 90f,
                            forceMoveTo = false,
                        )
                    }
                    lineTo(w - metade, h)
                }
                ultimo -> Path().apply {
                    moveTo(metade, 0f)
                    lineTo(metade, h - metade - r)
                    if (r > 0f) {
                        arcTo(
                            rect = Rect(metade, h - metade - 2f * r, metade + 2f * r, h - metade),
                            startAngleDegrees = 180f,
                            sweepAngleDegrees = -90f,
                            forceMoveTo = false,
                        )
                    }
                    lineTo(w - metade - r, h - metade)
                    if (r > 0f) {
                        arcTo(
                            rect = Rect(w - metade - 2f * r, h - metade - 2f * r, w - metade, h - metade),
                            startAngleDegrees = 90f,
                            sweepAngleDegrees = -90f,
                            forceMoveTo = false,
                        )
                    }
                    lineTo(w - metade, 0f)
                }
                else -> null
            }
            val estiloTraco = Stroke(width = traco)
            onDrawWithContent {
                drawContent()
                if (w <= traco || h <= 0f) return@onDrawWithContent
                when {
                    primeiro && ultimo -> {
                        drawRoundRect(
                            color = borda,
                            topLeft = Offset(metade, metade),
                            size = Size(w - traco, (h - traco).coerceAtLeast(0f)),
                            cornerRadius = CornerRadius(r, r),
                            style = estiloTraco,
                        )
                    }
                    caminho != null -> drawPath(path = caminho, color = borda, style = estiloTraco)
                    else -> {
                        drawLine(
                            color = borda,
                            start = Offset(metade, 0f),
                            end = Offset(metade, h),
                            strokeWidth = traco,
                        )
                        drawLine(
                            color = borda,
                            start = Offset(w - metade, 0f),
                            end = Offset(w - metade, h),
                            strokeWidth = traco,
                        )
                    }
                }
            }
        }
}
