package com.barberflow.app.restaurante.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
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
import com.barberflow.app.cardapio.TipoEtapa
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.cardapio.diaDaCasa
import com.barberflow.app.cardapio.estadoDoCardapio
import com.barberflow.app.cardapio.linhasDosItens
import com.barberflow.app.cardapio.mesmoNomeEmOutroLugar
import com.barberflow.app.cardapio.momento
import com.barberflow.app.cardapio.podeAcompanhar
import com.barberflow.app.cardapio.precoCurto
import com.barberflow.app.cardapio.topoDoCardapio
import com.barberflow.app.messaging.safeTake
import com.barberflow.app.ui.DialogoConfirmarApagar
import com.barberflow.app.ui.ladosLivres
import com.barberflow.app.ui.shell.TabHeader
import com.barberflow.app.ui.theme.BarberColors
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

private val LOCALE_PT_BR: Locale = Locale.forLanguageTag("pt-BR")
private val MARGEM_LATERAL = 24.dp
private val FORMA_CARTAO_UNICO = RoundedCornerShape(16.dp)
private val FORMA_DIALOGO = RoundedCornerShape(24.dp)

private data class GrupoDeItens(
    val categoriaId: String,
    val nomeCategoria: String,
    val linhas: List<LinhaDoItem>,
)

internal enum class AlvoAcabou { ITEM, OPCAO }

internal data class PerguntaAcabou(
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
internal data class ConferirNome(val alvo: AlvoAcabou, val id: String, val nome: String, val ligou: Boolean)

private val ConferirNomeSaver: Saver<ConferirNome?, Any> = listSaver(
    save = { p -> if (p == null) emptyList() else listOf(p.alvo.name, p.id, p.nome, p.ligou.toString()) },
    restore = { l -> if (l.size < 4) null else runCatching { ConferirNome(AlvoAcabou.valueOf(l[0]), l[1], l[2], l[3].toBoolean()) }.getOrNull() },
)

/** "Acabou" e "Voltou" perguntam a mesma coisa na lista e em "O que acabou?": até quando, e se vale para o mesmo nome em outro lugar. */
@Stable
internal class ConversaDoAcabou(
    pergunta: MutableState<PerguntaAcabou?>,
    conferir: MutableState<ConferirNome?>,
) {
    var pergunta by pergunta
    var conferir by conferir

    fun acabou(alvo: AlvoAcabou, id: String, nome: String) {
        pergunta = PerguntaAcabou(alvo, id, nome)
    }

    fun voltou(alvo: AlvoAcabou, id: String, nome: String, gravar: () -> Unit) {
        conferir = ConferirNome(alvo, id, nome, ligou = true)
        gravar()
    }
}

@Composable
internal fun lembrarConversaDoAcabou(): ConversaDoAcabou {
    val pergunta = rememberSaveable(stateSaver = PerguntaAcabouSaver) { mutableStateOf<PerguntaAcabou?>(null) }
    val conferir = rememberSaveable(stateSaver = ConferirNomeSaver) { mutableStateOf<ConferirNome?>(null) }
    return remember(pergunta, conferir) { ConversaDoAcabou(pergunta, conferir) }
}

@Composable
internal fun PerguntasDoAcabou(
    conversa: ConversaDoAcabou,
    cardapio: CardapioDaCasa,
    dia: LocalDate,
    ocupado: Boolean,
    onAcabouItem: (itemId: String, acabou: Acabou?) -> Unit,
    onAcabouOpcao: (opcaoDaCasaId: String, acabou: Acabou?) -> Unit,
    onAcabouTambem: (itens: Set<String>, opcoes: Set<String>, acabou: Acabou?) -> Unit,
) {
    fun responderPergunta(acabou: Acabou) {
        // Zera a pergunta antes de avisar: um segundo toque no mesmo quadro já encontra nulo.
        val atual = conversa.pergunta ?: return
        if (ocupado) return
        conversa.pergunta = null
        conversa.conferir = ConferirNome(atual.alvo, atual.id, atual.nome, ligou = false)
        when (atual.alvo) {
            AlvoAcabou.ITEM -> onAcabouItem(atual.id, acabou)
            AlvoAcabou.OPCAO -> onAcabouOpcao(atual.id, acabou)
        }
    }

    val conferindo = conversa.conferir
    if (conferindo != null && !ocupado && conversa.pergunta == null) {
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
        if (gravou && outro == null) LaunchedEffect(conferindo) { conversa.conferir = null }
        if (outro != null) {
            val onde = outro.onde.joinToString(", ")
            DialogoOpcoesCasa(
                titulo = if (conferindo.ligou) "${conferindo.nome} voltou em $onde também?" else "${conferindo.nome} acabou em $onde também?",
                descricao = if (conferindo.ligou) "Lá continua desligado." else "Lá continua ligado, e o robô segue vendendo.",
                opcoes = listOf(
                    OpcaoDialogoCasa(if (conferindo.ligou) "Sim, ligar lá também" else "Sim, desligar lá também", preenchido = true) {
                        if (conversa.conferir != null) {
                            conversa.conferir = null
                            onAcabouTambem(outro.itens, outro.opcoes, achado?.second)
                        }
                    },
                ),
                habilitado = true,
                onCancelar = { conversa.conferir = null },
                voltar = "Não, só aqui",
            )
        }
    }

    val pergunta = conversa.pergunta
    if (pergunta != null) {
        DialogoAcabou(
            nome = pergunta.nome,
            habilitado = !ocupado,
            onSoHoje = { responderPergunta(Acabou(dia)) },
            onAteReligar = { responderPergunta(Acabou(null)) },
            onCancelar = { conversa.pergunta = null },
        )
    }
}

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
    onEditar: (itemId: String) -> Unit,
    onMudarPreco: (itemId: String) -> Unit,
    onOQueAcabou: (itemId: String) -> Unit,
    onNovoItem: (cardapioId: String) -> Unit,
    onAcabouItem: (itemId: String, acabou: Acabou?) -> Unit,
    onAcabouOpcao: (opcaoDaCasaId: String, acabou: Acabou?) -> Unit,
    onAdicionarCardapio: () -> Unit,
    onMudarNome: (cardapioId: String, nome: String) -> Unit,
    onApagarCardapio: (cardapioId: String) -> Unit,
    onMudarTipo: (cardapioId: String, tipo: TipoCardapio) -> Unit = { _, _ -> },
    onAcabouTambem: (itens: Set<String>, opcoes: Set<String>, acabou: Acabou?) -> Unit = { _, _, _ -> },
    onVenderHoje: (cardapioId: String, vende: Boolean) -> Unit = { _, _ -> },
    mostrarCardapioId: String? = null,
    onMostrado: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val cores = MaterialTheme.colorScheme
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

    // Acabou de cadastrar uma bebida: "Ver o cardápio" abre Bebidas, onde ela entrou.
    LaunchedEffect(mostrarCardapioId) {
        if (mostrarCardapioId != null) {
            if (cardapiosAtivos.any { it.id == mostrarCardapioId }) escolhidoId = mostrarCardapioId
            onMostrado()
        }
    }

    val estado = remember(cardapio, turnos, casa, cardapioEscolhido?.id, agora, fuso) {
        cardapioEscolhido?.let { estadoDoCardapio(cardapio, turnos, casa, it.id, agora, fuso) }
    }
    val gruposDeItens = remember(cardapio, cardapioEscolhido?.id, dia) {
        val id = cardapioEscolhido?.id ?: return@remember emptyList()
        agruparPorCategoria(cardapio, linhasDosItens(cardapio, id, dia))
    }
    val comOpcoes = remember(cardapio) { itensComOpcoes(cardapio) }
    val itensPorId = remember(cardapio.itens) { cardapio.itens.associateBy { it.id } }

    val conversa = lembrarConversaDoAcabou()

    // O cardápio no nome da pergunta: trocar de aba com ela aberta não pode apagar outro.
    var mudandoNomeId by rememberSaveable { mutableStateOf<String?>(null) }
    var apagandoId by rememberSaveable { mutableStateOf<String?>(null) }
    var juntandoId by rememberSaveable { mutableStateOf<String?>(null) }
    var separandoId by rememberSaveable { mutableStateOf<String?>(null) }
    var fechandoHojeId by rememberSaveable { mutableStateOf<String?>(null) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(cores.background)
            .ladosLivres(),
    ) {
        Column(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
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
                    HorarioDoCardapio(
                        estado = estado,
                        // Com a casa toda fechada, quem abre é a tela de horários: aqui o botão não resolveria.
                        vendeHoje = when {
                            casa.fechada?.valeAte(dia) == true -> null
                            else -> cardapioEscolhido?.fechado?.valeEm(dia) != true
                        },
                        habilitado = !ocupado,
                        onHorarios = { if (!ocupado) onHorarios() },
                        onVenderHoje = { vende ->
                            val id = cardapioEscolhido?.id
                            if (!ocupado && id != null) {
                                if (vende) onVenderHoje(id, true) else fechandoHojeId = id
                            }
                        },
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

                        items(
                            items = grupo.linhas,
                            key = { linha -> "item-${linha.itemId}" },
                            contentType = { "item" },
                        ) { linha ->
                            val item = itensPorId[linha.itemId]
                            CartaoDoProduto(
                                nome = linha.nome,
                                preco = remember(cardapio, linha.itemId) { precoCurto(cardapio, linha.itemId) },
                                // Os dias só aparecem em quem não vende todo dia: "sumiu" na terça tem de ter explicação.
                                detalhe = linha.detalhe.takeIf { item != null && item.dias.iso.size < 7 }.orEmpty(),
                                alerta = if (linha.ligado) linha.alerta else textoDoAcabou(item?.acabou, agora, fuso, dia),
                                ligado = linha.ligado,
                                temOpcoes = linha.itemId in comOpcoes,
                                habilitado = !ocupado,
                                onEditar = { if (!ocupado) onEditar(linha.itemId) },
                                onMudarPreco = { if (!ocupado) onMudarPreco(linha.itemId) },
                                onAcabou = {
                                    if (!ocupado) {
                                        when {
                                            !linha.ligado -> conversa.voltou(AlvoAcabou.ITEM, linha.itemId, linha.nome) { onAcabouItem(linha.itemId, null) }
                                            linha.itemId in comOpcoes -> onOQueAcabou(linha.itemId)
                                            else -> conversa.acabou(AlvoAcabou.ITEM, linha.itemId, linha.nome)
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .padding(horizontal = MARGEM_LATERAL)
                                    .padding(top = 12.dp),
                            )
                        }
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
                            onClick = { if (!ocupado) mudandoNomeId = cardapioEscolhido.id },
                            enabled = !ocupado,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Text("Mudar o nome de ${cardapioEscolhido.nome}", style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
                        }
                        val acompanha = cardapioEscolhido.tipo == TipoCardapio.ACOMPANHANTE
                        if (acompanha || cardapio.podeAcompanhar(cardapioEscolhido.id, turnos)) {
                            TextButton(
                                onClick = {
                                    if (!ocupado) {
                                        if (acompanha) separandoId = cardapioEscolhido.id else juntandoId = cardapioEscolhido.id
                                    }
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
                                onClick = { if (!ocupado) apagandoId = cardapioEscolhido.id },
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
            BotaoCadastrar(
                habilitado = !ocupado,
                onClick = { if (!ocupado) onNovoItem(cardapioEscolhido.id) },
                modifier = Modifier.padding(horizontal = MARGEM_LATERAL, vertical = 12.dp),
            )
        }
        }
    }

    cardapiosAtivos.firstOrNull { it.id == fechandoHojeId }?.let { alvo ->
        DialogoOpcoesCasa(
            titulo = "Não vender ${alvo.nome} hoje?",
            descricao = "O robô para de oferecer ${alvo.nome}. Amanhã volta sozinho.",
            opcoes = listOf(
                OpcaoDialogoCasa("Hoje não vou vender", preenchido = true) {
                    if (!ocupado && fechandoHojeId != null) {
                        fechandoHojeId = null
                        onVenderHoje(alvo.id, false)
                    }
                },
            ),
            habilitado = !ocupado,
            onCancelar = { fechandoHojeId = null },
        )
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

    PerguntasDoAcabou(conversa, cardapio, dia, ocupado, onAcabouItem, onAcabouOpcao, onAcabouTambem)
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
                text = "+ Novo cardápio",
                style = MaterialTheme.typography.labelLarge,
                color = cores.primary,
                maxLines = 1,
                softWrap = false,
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
                text = "Este cardápio está vazio",
                style = MaterialTheme.typography.titleMedium,
                color = cores.onSurface,
            )
            Text(
                text = "Toque em + Cadastrar comida ou bebida.",
                style = MaterialTheme.typography.bodyMedium,
                color = cores.onSurfaceVariant,
            )
        }
    }
}

/** Produtos com alguma coisa dentro que pode acabar sozinha: a carne da marmita, o sabor da pizza. */
private fun itensComOpcoes(c: CardapioDaCasa): Set<String> {
    val comOpcao = c.opcoes.filter { it.ativa }.mapTo(HashSet()) { it.etapaId }
    return c.etapas.filter { (it.ativa || it.vemTudo) && it.tipo != TipoEtapa.TAMANHO && it.id in comOpcao }.mapTo(HashSet()) { it.itemId }
}

/** De madrugada o dia da casa ainda é o de ontem, e a volta das 6h já é hoje. */
private fun textoDoAcabou(acabou: Acabou?, agora: Instant, fuso: ZoneId, dia: LocalDate): String = when {
    acabou?.soNoDia == null -> "Acabou até você tocar em Voltou"
    agora.atZone(fuso).toLocalDate().isAfter(dia) -> "Acabou. Volta hoje às 6h"
    else -> "Acabou. Volta amanhã às 6h"
}

private fun textoDoHorario(estado: EstadoDoCardapio): String = when {
    estado.detalhe.startsWith("Hoje: pedidos das ") -> "Vende ${estado.detalhe.removePrefix("Hoje: pedidos ")}"
    estado.detalhe.isEmpty() -> estado.titulo
    else -> "${estado.titulo}. ${estado.detalhe}"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HorarioDoCardapio(
    estado: EstadoDoCardapio,
    vendeHoje: Boolean?,
    habilitado: Boolean,
    onHorarios: () -> Unit,
    onVenderHoje: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        Text(
            text = textoDoHorario(estado),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            BotaoDeTexto("Mudar horário", habilitado, onHorarios)
            if (vendeHoje != null) {
                BotaoDeTexto(if (vendeHoje) "Hoje não vou vender" else "Voltar a vender", habilitado) { onVenderHoje(!vendeHoje) }
            }
        }
    }
}

@Composable
private fun BotaoDeTexto(texto: String, habilitado: Boolean, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        enabled = habilitado,
        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 8.dp),
        modifier = Modifier.heightIn(min = 48.dp),
    ) {
        Text(texto, style = MaterialTheme.typography.labelLarge)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CartaoDoProduto(
    nome: String,
    preco: String,
    detalhe: String,
    alerta: String?,
    ligado: Boolean,
    temOpcoes: Boolean,
    habilitado: Boolean,
    onEditar: () -> Unit,
    onMudarPreco: () -> Unit,
    onAcabou: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cores = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = FORMA_CARTAO_UNICO,
        color = cores.surface,
        border = BorderStroke(1.dp, cores.outlineVariant),
        shadowElevation = 0.dp,
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(enabled = habilitado, role = Role.Button, onClickLabel = "Editar $nome", onClick = onEditar),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = nome,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (ligado) cores.onSurface else cores.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "Editar ›",
                    style = MaterialTheme.typography.labelLarge,
                    color = cores.primary,
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
            if (ligado) {
                Text(text = preco, style = MaterialTheme.typography.bodyLarge, color = cores.onSurface)
            }
            if (alerta != null) {
                Text(text = alerta, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold), color = cores.error)
            }
            if (detalhe.isNotEmpty()) {
                Text(text = detalhe, style = MaterialTheme.typography.bodyMedium, color = cores.onSurfaceVariant)
            }
            // Letra grande: um botão embaixo do outro, sem cortar o texto.
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val textoAcabou = when {
                    !ligado -> "Voltou"
                    temOpcoes -> "O que acabou?"
                    else -> "Acabou"
                }
                BotaoDoCartao("Mudar preço", "Mudar preço de $nome", cores.primary, habilitado, onMudarPreco, Modifier.weight(1f))
                BotaoDoCartao(textoAcabou, "$textoAcabou $nome", if (ligado) cores.onSurface else cores.primary, habilitado, onAcabou, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun BotaoDoCartao(texto: String, descricao: String, cor: Color, habilitado: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val cores = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = habilitado,
        shape = CircleShape,
        color = cores.surface,
        contentColor = if (habilitado) cor else cores.onSurfaceVariant,
        border = BorderStroke(1.dp, if (habilitado) cor else cores.outlineVariant),
        shadowElevation = 0.dp,
        modifier = modifier.widthIn(min = 120.dp).heightIn(min = 48.dp).semantics { contentDescription = descricao },
    ) {
        Box(Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
            Text(texto, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun BotaoCadastrar(habilitado: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val cores = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = habilitado,
        shape = FORMA_CARTAO_UNICO,
        color = if (habilitado) cores.primary else cores.surfaceVariant,
        contentColor = if (habilitado) cores.onPrimary else cores.onSurfaceVariant,
        shadowElevation = 0.dp,
        modifier = modifier.fillMaxWidth().heightIn(min = 52.dp),
    ) {
        Box(Modifier.heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
            Text("+ Cadastrar comida ou bebida", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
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
