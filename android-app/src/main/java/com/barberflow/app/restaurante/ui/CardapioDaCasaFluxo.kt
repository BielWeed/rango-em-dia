package com.barberflow.app.restaurante.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.barberflow.app.adega.conversation.sample.TestarRoboDialogComRelogio
import com.barberflow.app.adega.data.CardapioCodec
import com.barberflow.app.adega.data.CasaParaTestar
import com.barberflow.app.adega.data.DEFAULT_STORE_ZONE
import com.barberflow.app.adega.data.Guardado
import com.barberflow.app.adega.data.RestauranteEntity
import com.barberflow.app.adega.data.ResultadoDaMudanca
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.data.resolveStoreTimeZone
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.barberflow.app.cardapio.Acabou
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.CasaAgora
import com.barberflow.app.cardapio.EstadoDoCardapio
import com.barberflow.app.cardapio.OpcaoDaCasa
import com.barberflow.app.cardapio.OpcaoDaEtapa
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.cardapio.TipoEtapa
import com.barberflow.app.cardapio.comModelos
import com.barberflow.app.cardapio.comTipo
import com.barberflow.app.cardapio.diaDaCasa
import com.barberflow.app.cardapio.diaEData
import com.barberflow.app.cardapio.estadoDoCardapio
import com.barberflow.app.cardapio.gruposDe
import com.barberflow.app.cardapio.juntar
import com.barberflow.app.cardapio.mensagemDoProblema
import com.barberflow.app.cardapio.montar
import com.barberflow.app.cardapio.novoProduto
import com.barberflow.app.cardapio.opcoesDe
import com.barberflow.app.cardapio.saboresDoCardapio
import com.barberflow.app.cardapio.semCardapio
import com.barberflow.app.cardapio.semItem
import com.barberflow.app.cardapio.tamanhos
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.messaging.CasaFechadaReminder
import com.barberflow.app.screens.ScreenHost
import com.barberflow.app.ui.FeedbackBanner
import com.barberflow.app.ui.FeedbackKind
import com.barberflow.app.ui.TelaCheiaDialog
import com.barberflow.app.ui.feedbackAutoDismissMs
import com.barberflow.app.ui.ladosLivres
import com.barberflow.app.ui.parseFeedbackKind
import com.barberflow.app.ui.safeBottomBarPadding
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Base64
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

internal const val LIMITE_RASCUNHO_SALVO: Int = 200_000

private const val MSG_CONFIRA_HORARIOS = "Não consegui guardar. Confira os horários."
private const val MSG_CONFIRA_PRECOS = "Não consegui guardar. Confira os preços."
private const val MSG_FALHA_BANCO = "Não consegui guardar. Tente de novo."
private const val MSG_FALHA_TESTE = "Não consegui abrir o teste. Tente de novo."
private const val MSG_RASCUNHO_PERDIDO = "Suas mudanças não foram guardadas."

private enum class TelaDoFluxo {
    CARDAPIO,
    ADICIONAR,
    TIPO,
    HORARIOS,
    ITEM,
    PERGUNTA,
}

private const val RELER_A_HORA_MS = 30_000L

private val ListaDeStringsSaver: Saver<List<String>, Any> = listSaver(
    save = { it },
    restore = { it.toList() },
)

/**
 * Aplica em `this` (o cardápio gravado agora) apenas o item [itemId] e eventuais itens novos criados no [rascunho]
 * (como por "Copiar item"), com suas etapas, opções e opções novas da lista da casa.
 * Traz também a categoria do item, quando ela nasceu com ele, e o nome novo das que já existiam. Tamanho é de um produto só: não se junta pelo nome.
 * Nome, álcool e o que pode tirar de uma opção valem para a casa toda; numa opção juntada pelo nome, basta um dos lados ter álcool.
 * Não altera outros itens, não apaga da lista da casa, devolve opções da casa apagadas por fora que este item usa
 * e reaproveita a opção da casa de `this` que algum produto ainda usa quando os dois lados criaram o mesmo nome.
 */
internal fun CardapioDaCasa.comItemDe(rascunho: CardapioDaCasa, itemId: String): CardapioDaCasa {
    val idsEmAtual = itens.mapTo(HashSet()) { it.id }
    val alvo = rascunho.itens.firstOrNull { it.id == itemId }
    val novosItens = rascunho.itens.filter { it.id != itemId && it.id !in idsEmAtual }
    val trazidos = listOfNotNull(alvo) + novosItens
    if (trazidos.isEmpty()) return this

    val idsTrazidos = trazidos.mapTo(HashSet()) { it.id }
    val etapasTrazidas = rascunho.etapas.filter { it.itemId in idsTrazidos }
    val idsEtapasTrazidas = etapasTrazidas.mapTo(HashSet()) { it.id }
    val opcoesBrutas = rascunho.opcoes.filter { it.etapaId in idsEtapasTrazidas }

    val atualPorId = lista.associateBy { it.id }
    val rascunhoPorId = rascunho.lista.associateBy { it.id }
    val atualPorNome = HashMap<String, MutableList<OpcaoDaCasa>>(lista.size)
    val tamanhosDaqui = tamanhos()
    val tamanhosDoRascunho = rascunho.tamanhos()
    val saboresDaqui = opcoesDe(TipoEtapa.SABORES)
    val saboresDoRascunho = rascunho.opcoesDe(TipoEtapa.SABORES)
    // Opção que ninguém mais usa não volta: a "Salada" escrita de novo herdaria o "acabou" e o +18 da que a casa apagou.
    val etapasDosOutros = etapas.filter { it.itemId !in idsTrazidos }.mapTo(HashSet()) { it.id }
    val emUso = (opcoes.filter { it.etapaId in etapasDosOutros } + opcoesBrutas).mapTo(HashSet()) { it.opcaoDaCasaId }
    for (opcao in lista) {
        if (opcao.id in tamanhosDaqui || opcao.id !in emUso) continue
        // Mudou de nome no rascunho: o nome antigo ficou livre para uma opção nova.
        if (rascunhoPorId[opcao.id]?.let { chaveNomeOpcao(it.nome) != chaveNomeOpcao(opcao.nome) } == true) continue
        atualPorNome.getOrPut(chaveNomeOpcao(opcao.nome)) { mutableListOf() } += opcao
    }
    fun saboresDaquiNoCardapio(op: OpcaoDaEtapa): Set<String> {
        val itemDaOpcao = etapasTrazidas.firstOrNull { it.id == op.etapaId }?.itemId
        val categoriaDoItem = trazidos.firstOrNull { it.id == itemDaOpcao }?.categoriaId
        return saboresDoCardapio(rascunho.categorias.firstOrNull { it.id == categoriaDoItem }?.cardapioId)
    }
    val mapaDaCasa = HashMap<String, String>()
    val novasDaCasa = mutableListOf<OpcaoDaCasa>()
    val adicionadasPorId = HashSet<String>()

    for (op in opcoesBrutas) {
        val origemId = op.opcaoDaCasaId
        if (origemId in atualPorId || origemId in mapaDaCasa || origemId in adicionadasPorId) continue
        val daRascunho = rascunhoPorId[origemId] ?: continue
        // Sabor só se junta com sabor do mesmo cardápio: acabar o morango do açaí não acaba o sorvete de morango.
        val juntaveis: (OpcaoDaCasa) -> Boolean = if (origemId in saboresDoRascunho) saboresDaquiNoCardapio(op).let { ids -> { it.id in ids } } else { { it.id !in saboresDaqui } }
        val mesmoNomeEmAtual = if (origemId in tamanhosDoRascunho) null else atualPorNome[chaveNomeOpcao(daRascunho.nome)]?.firstOrNull(juntaveis)
        if (mesmoNomeEmAtual != null) {
            mapaDaCasa[origemId] = mesmoNomeEmAtual.id
        } else {
            adicionadasPorId += origemId
            novasDaCasa += daRascunho
        }
    }

    val opcoesTrazidas = if (mapaDaCasa.isEmpty()) {
        opcoesBrutas
    } else {
        opcoesBrutas.map { op -> mapaDaCasa[op.opcaoDaCasaId]?.let { op.copy(opcaoDaCasaId = it) } ?: op }
    }

    val itensAtualizados = buildList(itens.size + novosItens.size + 1) {
        var substituiuAlvo = false
        for (item in itens) {
            if (alvo != null && item.id == itemId) {
                add(alvo)
                substituiuAlvo = true
            } else {
                add(item)
            }
        }
        if (alvo != null && !substituiuAlvo) add(alvo)
        addAll(novosItens)
    }

    val etapasAntigasIds = etapas.filter { it.itemId in idsTrazidos }.mapTo(HashSet()) { it.id }
    val etapasSubstituidas = etapasAntigasIds + idsEtapasTrazidas

    val idsDeCategoria = categorias.mapTo(HashSet()) { it.id }
    val categoriasUsadas = trazidos.mapTo(HashSet()) { it.categoriaId }
    val categoriasNovas = rascunho.categorias.filter { it.id in categoriasUsadas && it.id !in idsDeCategoria && cardapios.any { c -> c.id == it.cardapioId } }

    // Nome, álcool, dias e o que pode tirar são mudados aqui; "acabou" é de outra tela e fica como está no banco.
    val mudadas = HashMap<String, OpcaoDaCasa>()
    val juntadasComAlcool = HashSet<String>()
    for (op in opcoesBrutas) {
        val daRascunho = rascunhoPorId[op.opcaoDaCasaId] ?: continue
        val juntada = mapaDaCasa[op.opcaoDaCasaId]
        if (juntada == null) mudadas[daRascunho.id] = daRascunho else if (daRascunho.alcool) juntadasComAlcool += juntada
    }

    val categoriasDoRascunho = rascunho.categorias.associateBy { it.id }

    return copy(
        categorias = categorias.map { c -> categoriasDoRascunho[c.id]?.let { c.copy(nome = it.nome, variosDeUmaVez = it.variosDeUmaVez) } ?: c } + categoriasNovas,
        itens = itensAtualizados,
        etapas = etapas.filterNot { it.itemId in idsTrazidos } + etapasTrazidas,
        opcoes = opcoes.filterNot { it.etapaId in etapasSubstituidas } + opcoesTrazidas,
        lista = lista.map { o ->
            mudadas[o.id]?.let { o.copy(nome = it.nome, alcool = it.alcool, dias = it.dias, retiraveis = it.retiraveis) } ?: if (o.id in juntadasComAlcool) o.copy(alcool = true) else o
        } + novasDaCasa,
    )
}

internal fun mensagemDeRecusa(recusada: ResultadoDaMudanca.Recusada): String = when {
    recusada.problemas.isNotEmpty() -> mensagemDoProblema(recusada.problemas.first())
    recusada.turnos.isNotEmpty() -> MSG_CONFIRA_HORARIOS
    else -> MSG_CONFIRA_PRECOS
}

private const val MARCA_COMPRIMIDO = "gz:"

/** O rascunho para o Bundle, ou `null` se nem comprimido couber. Uma lanchonete de 45 lanches com 20 adicionais passa de 200 mil letras. */
internal fun codificarRascunhoParaBundle(cardapio: CardapioDaCasa, limite: Int = LIMITE_RASCUNHO_SALVO): String? {
    val saida = ByteArrayOutputStream()
    GZIPOutputStream(saida).use { it.write(CardapioCodec.encode(cardapio, emptyList()).toByteArray(Charsets.UTF_8)) }
    return (MARCA_COMPRIMIDO + Base64.getEncoder().encodeToString(saida.toByteArray())).takeIf { it.length <= limite }
}

/** O JSON do que [codificarRascunhoParaBundle] guardou; `null` se não abrir. */
internal fun jsonDoRascunhoSalvo(salvo: String): String? = runCatching {
    GZIPInputStream(ByteArrayInputStream(Base64.getDecoder().decode(salvo.removePrefix(MARCA_COMPRIMIDO)))).use { it.readBytes().toString(Charsets.UTF_8) }
}.getOrNull()

/** "Só hoje" vale para o dia do toque: a tela pode estar aberta desde ontem. */
internal fun noDiaDeAgora(pedido: Acabou?, agora: Instant, fuso: ZoneId): Acabou? =
    if (pedido?.soNoDia == null) pedido else Acabou(diaDaCasa(agora, fuso))

private fun chaveNomeOpcao(nome: String): String = nome.trim().lowercase()

private fun resolverFuso(raw: String?): ZoneId {
    val texto = raw?.trim().orEmpty()
    if (texto.isEmpty()) return DEFAULT_STORE_ZONE
    return try {
        ZoneId.of(texto)
    } catch (_: DateTimeException) {
        DEFAULT_STORE_ZONE
    }
}

private fun seloDoCardapio(acompanhante: Boolean, estado: EstadoDoCardapio): String = when {
    acompanhante && estado.valendo -> "Com o aberto"
    estado.valendo -> "Valendo agora"
    estado.titulo == "Fechado agora" && estado.detalhe.startsWith("Hoje: pedidos a partir das ") ->
        "Abre às ${estado.detalhe.removePrefix("Hoje: pedidos a partir das ")}"
    estado.titulo == "Fechado agora" && estado.detalhe.startsWith("Abre ") -> estado.detalhe
    else -> estado.titulo
}

private fun montarCardapiosNaTela(
    cardapio: CardapioDaCasa,
    turnos: List<Turno>,
    casa: CasaAgora,
    agora: Instant,
    fuso: ZoneId,
    dia: LocalDate,
): List<CardapioNaTela> = cardapio.cardapios
    .filter { it.ativo }
    .sortedBy { it.ordem }
    .map { c ->
        val estado = estadoDoCardapio(cardapio, turnos, casa, c.id, agora, fuso)
        val acompanhante = c.tipo == TipoCardapio.ACOMPANHANTE
        CardapioNaTela(
            id = c.id,
            nome = c.nome,
            acompanhante = acompanhante,
            selo = seloDoCardapio(acompanhante, estado),
            valendo = estado.valendo,
            fechado = c.fechado?.takeIf { it.valeEm(dia) },
        )
    }

/**
 * Fluxo completo da aba Cardápio: lê o banco, guarda o rascunho de edição, troca de tela e grava sempre sobre o estado
 * atual do banco dentro da transação de [RoomCasaRepository.mudar].
 */
@Composable
internal fun CardapioDaCasaFluxo(
    db: AppDatabase,
    host: ScreenHost,
    abrirHorarios: Boolean = false,
    onHorariosAtendido: () -> Unit = {},
    agora: () -> Instant = Instant::now,
    novoId: () -> String = { UUID.randomUUID().toString() },
    decodificarRascunho: (String?) -> Pair<CardapioDaCasa, List<Turno>>? = CardapioCodec::decode,
) {
    val context = LocalContext.current
    val repo = remember(db) { RoomCasaRepository(db) }
    val guardadoOrNull by remember(repo) { repo.observarCardapio() }.collectAsState(initial = null)
    val restaurante by remember(repo) { repo.observarCasa() }.collectAsState(initial = RestauranteEntity())
    val botSettings by remember(db) { db.dao().settings() }.collectAsState(initial = null)

    val fuso = remember(botSettings?.timezone) { resolverFuso(botSettings?.timezone) }
    val casaAgora = remember(restaurante) { restaurante.casaAgora() }
    // A tela pode ficar aberta de um dia para o outro: relê a hora, para o estado e o dia não serem os de quando abriu.
    val dono = LocalLifecycleOwner.current
    var tique by remember { mutableIntStateOf(0) }
    LaunchedEffect(dono) {
        dono.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                tique++
                delay(RELER_A_HORA_MS)
            }
        }
    }
    val instanteAgora = tique.let { agora() }
    val dia = remember(instanteAgora, fuso) { diaDaCasa(instanteAgora, fuso) }

    var telaNome by rememberSaveable { mutableStateOf(TelaDoFluxo.CARDAPIO.name) }
    val tela = remember(telaNome) {
        runCatching { TelaDoFluxo.valueOf(telaNome) }.getOrDefault(TelaDoFluxo.CARDAPIO)
    }
    var itemAbertoId by rememberSaveable { mutableStateOf<String?>(null) }
    var etapaAbertaId by rememberSaveable { mutableStateOf<String?>(null) }
    var cardapioDoNovoId by rememberSaveable { mutableStateOf<String?>(null) }
    var rascunhoMudou by rememberSaveable { mutableStateOf(false) }

    // Só vira texto quando o Android manda guardar (girar, trocar de aplicativo): a cada tecla, o cardápio inteiro travaria a digitação.
    val rascunhoSaver = remember(decodificarRascunho) {
        Saver<CardapioDaCasa?, String>(
            save = { it?.let { rascunho -> codificarRascunhoParaBundle(rascunho) } },
            restore = { salvo -> decodificarRascunho(jsonDoRascunhoSalvo(salvo))?.first },
        )
    }
    var idsIniciais by rememberSaveable(stateSaver = ListaDeStringsSaver) { mutableStateOf(emptyList()) }

    var rascunhoAberto by rememberSaveable(stateSaver = rascunhoSaver) { mutableStateOf<CardapioDaCasa?>(null) }
    var baseDoRascunho by remember { mutableStateOf<CardapioDaCasa?>(null) }

    var casaParaTestar by remember { mutableStateOf<CasaParaTestar?>(null) }
    val abrindoTeste = remember { AtomicBoolean(false) }
    val escopo = rememberCoroutineScope()

    var avisoTexto by rememberSaveable { mutableStateOf("") }
    var avisoKindNome by rememberSaveable { mutableStateOf(FeedbackKind.WARNING.name) }
    var avisoSeq by rememberSaveable { mutableIntStateOf(0) }
    val avisoKind = parseFeedbackKind(avisoKindNome)

    val gravando = remember { AtomicBoolean(false) }
    var ocupadoLocal by remember { mutableStateOf(false) }
    val ocupado = host.busy || ocupadoLocal

    fun mostrarAviso(texto: String, kind: FeedbackKind) {
        avisoTexto = texto
        avisoKindNome = if (texto.isNotEmpty()) kind.name else FeedbackKind.WARNING.name
        if (texto.isNotEmpty()) avisoSeq += 1
    }

    fun limparAviso() {
        avisoTexto = ""
        avisoKindNome = FeedbackKind.WARNING.name
    }

    LaunchedEffect(avisoTexto, avisoKind, avisoSeq) {
        if (avisoTexto.isNotEmpty()) {
            val tempo = feedbackAutoDismissMs(avisoKind)
            if (tempo != null) {
                delay(tempo)
                limparAviso()
            }
        }
    }

    fun limparRascunho() {
        itemAbertoId = null
        etapaAbertaId = null
        rascunhoMudou = false
        idsIniciais = emptyList()
        rascunhoAberto = null
        baseDoRascunho = null
        casaParaTestar = null
    }

    fun fecharSubtela(manterAviso: Boolean = false) {
        telaNome = TelaDoFluxo.CARDAPIO.name
        limparRascunho()
        if (!manterAviso) limparAviso()
    }

    fun abrirRascunho(
        base: CardapioDaCasa,
        inicial: CardapioDaCasa,
        itemId: String,
        jaMudou: Boolean,
    ) {
        baseDoRascunho = base
        rascunhoAberto = inicial
        idsIniciais = base.itens.map { it.id }.distinct()
        itemAbertoId = itemId
        etapaAbertaId = null
        rascunhoMudou = jaMudou
        casaParaTestar = null
        limparAviso()
        telaNome = TelaDoFluxo.ITEM.name
    }

    fun atualizarRascunho(novo: CardapioDaCasa) {
        rascunhoAberto = novo
        val base = baseDoRascunho
        rascunhoMudou = if (base != null) novo != base else true
    }

    fun executarGravacao(
        aoGravar: () -> Unit = {},
        gravar: suspend () -> ResultadoDaMudanca,
    ) {
        if (ocupado || !gravando.compareAndSet(false, true)) return
        ocupadoLocal = true
        try {
            host.execute {
                try {
                    val resultado = try {
                        gravar()
                    } catch (cancelado: CancellationException) {
                        throw cancelado
                    } catch (_: Exception) {
                        withContext(Dispatchers.Main.immediate) {
                            mostrarAviso(MSG_FALHA_BANCO, FeedbackKind.ERROR)
                        }
                        return@execute ""
                    }
                    when (resultado) {
                        ResultadoDaMudanca.Gravada -> withContext(Dispatchers.Main.immediate) { aoGravar() }
                        is ResultadoDaMudanca.Recusada -> withContext(Dispatchers.Main.immediate) {
                            mostrarAviso(mensagemDeRecusa(resultado), FeedbackKind.WARNING)
                        }
                        ResultadoDaMudanca.Estragado -> withContext(Dispatchers.Main.immediate) {
                            fecharSubtela()
                        }
                    }
                    ""
                } finally {
                    try {
                        withContext(NonCancellable + Dispatchers.Main.immediate) {
                            ocupadoLocal = false
                        }
                    } finally {
                        gravando.set(false)
                    }
                }
            }
        } catch (erro: Throwable) {
            gravando.set(false)
            ocupadoLocal = false
            throw erro
        }
    }

    fun executarMudanca(
        aoGravar: () -> Unit = {},
        mudanca: (CardapioDaCasa, List<Turno>) -> Pair<CardapioDaCasa, List<Turno>>,
    ) = executarGravacao(aoGravar = aoGravar) {
        repo.mudar(mudanca)
    }

    fun executarAcaoDaCasa(aoGravar: () -> Unit = {}, acao: suspend () -> Unit) = executarGravacao(aoGravar = aoGravar) {
        acao()
        ResultadoDaMudanca.Gravada
    }

    fun abrirTeste(rascunho: CardapioDaCasa, itemId: String?) {
        if (ocupado || casaParaTestar != null || !abrindoTeste.compareAndSet(false, true)) return
        ocupadoLocal = true
        val instante = agora()
        try {
            escopo.launch {
                try {
                    val foto = try {
                        withContext(Dispatchers.IO) {
                            repo.paraTestar(rascunho = rascunho, itemId = itemId, agora = instante)
                        }
                    } catch (cancelado: CancellationException) {
                        throw cancelado
                    } catch (_: Exception) {
                        null
                    }
                    if (foto != null) {
                        if (telaNome == TelaDoFluxo.ITEM.name) {
                            limparAviso()
                            casaParaTestar = foto
                        }
                    } else {
                        mostrarAviso(MSG_FALHA_TESTE, FeedbackKind.ERROR)
                    }
                } finally {
                    try {
                        withContext(NonCancellable + Dispatchers.Main.immediate) {
                            ocupadoLocal = false
                        }
                    } finally {
                        abrindoTeste.set(false)
                    }
                }
            }
        } catch (erro: Throwable) {
            abrindoTeste.set(false)
            ocupadoLocal = false
            throw erro
        }
    }

    // Se o banco deixar de estar Pronto (ex.: apagamento ou dado estragado), fecha qualquer sub-tela aberta.
    LaunchedEffect(guardadoOrNull) {
        val g = guardadoOrNull
        if (g != null && g !is Guardado.Pronto && tela != TelaDoFluxo.CARDAPIO) {
            fecharSubtela()
        }
    }

    // Veio de "Horários de atendimento", na aba Casa. Sem cardápio montado, fica na pergunta do que a casa vende.
    LaunchedEffect(abrirHorarios, guardadoOrNull) {
        val g = guardadoOrNull ?: return@LaunchedEffect
        if (!abrirHorarios) return@LaunchedEffect
        // Com um item aberto pela metade ele fica: abrir os horários por cima perderia o rascunho.
        if (g is Guardado.Pronto && tela != TelaDoFluxo.ITEM && tela != TelaDoFluxo.PERGUNTA) {
            limparAviso()
            telaNome = TelaDoFluxo.HORARIOS.name
        }
        onHorariosAtendido()
    }

    // Restaura o rascunho salvo depois de girar ou recriar o processo; se não abrir, volta ao cardápio avisando.
    val precisaDeRascunho = tela == TelaDoFluxo.ITEM || tela == TelaDoFluxo.PERGUNTA
    val rascunhoAtivo = if (precisaDeRascunho) rascunhoAberto else null
    LaunchedEffect(guardadoOrNull, precisaDeRascunho, rascunhoAtivo, itemAbertoId) {
        if (guardadoOrNull !is Guardado.Pronto || !precisaDeRascunho) return@LaunchedEffect
        val id = itemAbertoId
        val restaurado = rascunhoAtivo
        if (restaurado == null || id == null || restaurado.itens.none { it.id == id }) {
            fecharSubtela(manterAviso = true)
            mostrarAviso(MSG_RASCUNHO_PERDIDO, FeedbackKind.WARNING)
        }
    }

    val guardado = guardadoOrNull
    if (guardado == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        )
        return
    }

    val subtelaAberta = guardado is Guardado.Pronto &&
        tela != TelaDoFluxo.CARDAPIO &&
        (!precisaDeRascunho || (rascunhoAtivo != null && itemAbertoId != null))

    Box(Modifier.fillMaxSize()) {
        when (guardado) {
            Guardado.Nenhum -> OQueACasaVende(
                primeiraVez = true,
                ocupado = ocupado,
                onMontar = { ids ->
                    executarMudanca { atual, turnos ->
                        val novo = montar(ids, novoId)
                        atual.juntar(novo) to turnos
                    }
                },
            )

            Guardado.Estragado -> CardapioEstragadoTela()

            is Guardado.Pronto -> CardapioDaCasaTela(
                cardapio = guardado.cardapio,
                turnos = guardado.turnos,
                casa = casaAgora,
                agora = instanteAgora,
                fuso = fuso,
                ocupado = ocupado,
                onInstalacao = host::openInstalacao,
                onHorarios = {
                    if (!ocupado) {
                        limparAviso()
                        telaNome = TelaDoFluxo.HORARIOS.name
                    }
                },
                onItem = { itemId ->
                    if (!ocupado && guardado.cardapio.itens.any { it.id == itemId }) {
                        abrirRascunho(
                            base = guardado.cardapio,
                            inicial = guardado.cardapio,
                            itemId = itemId,
                            jaMudou = false,
                        )
                    }
                },
                onNovoItem = { cardapioId ->
                    if (!ocupado) {
                        limparAviso()
                        cardapioDoNovoId = cardapioId
                        telaNome = TelaDoFluxo.TIPO.name
                    }
                },
                onAcabouItem = { itemId, pedido ->
                    val acabou = noDiaDeAgora(pedido, agora(), fuso)
                    executarMudanca { atual, turnos ->
                        atual.copy(
                            itens = atual.itens.map { if (it.id == itemId) it.copy(acabou = acabou) else it },
                        ) to turnos
                    }
                },
                onAcabouOpcao = { opcaoDaCasaId, pedido ->
                    val acabou = noDiaDeAgora(pedido, agora(), fuso)
                    executarMudanca { atual, turnos ->
                        atual.copy(
                            lista = atual.lista.map { if (it.id == opcaoDaCasaId) it.copy(acabou = acabou) else it },
                        ) to turnos
                    }
                },
                onAdicionarCardapio = {
                    if (!ocupado) {
                        limparAviso()
                        telaNome = TelaDoFluxo.ADICIONAR.name
                    }
                },
                onMudarNome = { cardapioId, nome ->
                    executarMudanca { atual, turnos ->
                        atual.copy(cardapios = atual.cardapios.map { if (it.id == cardapioId) it.copy(nome = nome) else it }) to turnos
                    }
                },
                onAcabouTambem = { itens, opcoes, pedido ->
                    val acabou = noDiaDeAgora(pedido, agora(), fuso)
                    executarMudanca { atual, turnos ->
                        atual.copy(
                            itens = atual.itens.map { if (it.id in itens) it.copy(acabou = acabou) else it },
                            lista = atual.lista.map { if (it.id in opcoes) it.copy(acabou = acabou) else it },
                        ) to turnos
                    }
                },
                onMudarTipo = { cardapioId, tipo ->
                    // Com horário próprio e nenhum dia marcado, ele não vende: a tela de horários abre já.
                    executarMudanca(aoGravar = { if (tipo == TipoCardapio.PRINCIPAL) telaNome = TelaDoFluxo.HORARIOS.name }) { atual, turnos ->
                        val novo = atual.comTipo(cardapioId, tipo, turnos)
                        // Quem vai junto com os outros não tem horário próprio.
                        novo to if (novo.cardapios.any { it.id == cardapioId && it.tipo == TipoCardapio.ACOMPANHANTE }) turnos.filterNot { it.cardapioId == cardapioId } else turnos
                    }
                },
                onApagarCardapio = { cardapioId ->
                    executarMudanca { atual, turnos -> atual.semCardapio(cardapioId) to turnos.filterNot { it.cardapioId == cardapioId } }
                },
            )
        }

        if (!subtelaAberta && avisoTexto.isNotEmpty()) {
            FeedbackBanner(
                message = avisoTexto,
                kind = avisoKind,
                onDismiss = { limparAviso() },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .imePadding()
                    .padding(start = 24.dp, end = 24.dp, bottom = 16.dp),
            )
        }
    }

    if (subtelaAberta && guardado is Guardado.Pronto) {
        TelaCheiaDialog(
            // O botão Voltar é tratado pelo BackHandler da sub-tela aberta, um passo por vez.
            onDismissRequest = {},
        ) {
            Box(Modifier.fillMaxSize()) {
                when (tela) {
                    TelaDoFluxo.CARDAPIO -> Unit

                    TelaDoFluxo.ADICIONAR -> {
                        BackHandler(enabled = true) {
                            if (!ocupado) fecharSubtela()
                        }
                        OQueACasaVende(
                            primeiraVez = false,
                            ocupado = ocupado,
                            onVoltar = { if (!ocupado) fecharSubtela() },
                            onMontar = { ids ->
                                executarMudanca(aoGravar = { fecharSubtela() }) { atual, turnos ->
                                    atual.comModelos(ids, novoId) to turnos
                                }
                            },
                        )
                    }

                    TelaDoFluxo.TIPO -> {
                        BackHandler(enabled = true) {
                            if (!ocupado) fecharSubtela()
                        }
                        val alvo = guardado.cardapio.cardapios.firstOrNull { it.id == cardapioDoNovoId }
                        if (alvo == null) {
                            LaunchedEffect(Unit) { fecharSubtela() }
                        } else {
                            OQueVaiCadastrar(
                                cardapio = alvo.nome,
                                ocupado = ocupado,
                                onVoltar = { if (!ocupado) fecharSubtela() },
                                onEscolher = { tipo ->
                                    val (comNovo, novoItemId) = novoProduto(guardado.cardapio, alvo.id, tipo, novoId)
                                    if (!ocupado && novoItemId.isNotEmpty()) {
                                        abrirRascunho(base = guardado.cardapio, inicial = comNovo, itemId = novoItemId, jaMudou = true)
                                    }
                                },
                            )
                        }
                    }

                    TelaDoFluxo.HORARIOS -> {
                        val cardapiosNaTela = remember(guardado.cardapio, guardado.turnos, casaAgora, instanteAgora, fuso, dia) {
                            montarCardapiosNaTela(guardado.cardapio, guardado.turnos, casaAgora, instanteAgora, fuso, dia)
                        }
                        val casaFechadaHoje = casaAgora.fechada?.takeIf { it.valeAte(dia) }
                        val turnosAntes = guardado.turnos
                        val idsEditados = remember(cardapiosNaTela) {
                            cardapiosNaTela.filterNot { it.acompanhante }.mapTo(HashSet()) { it.id }
                        }
                        Horarios(
                            cardapios = cardapiosNaTela,
                            turnos = turnosAntes,
                            casaFechada = casaFechadaHoje,
                            hoje = dia,
                            ocupado = ocupado,
                            novoId = novoId,
                            onSalvar = { novosTurnos ->
                                val alterados = idsEditados
                                    .filter { id -> gruposDe(novosTurnos, id) != gruposDe(turnosAntes, id) }
                                    .toSet()
                                executarMudanca(aoGravar = { fecharSubtela() }) { atual, turnosAtuais ->
                                    val alvos = if (alterados.isNotEmpty()) alterados else idsEditados
                                    val turnosFinais = turnosAtuais.filterNot { it.cardapioId in alvos } +
                                        novosTurnos.filter { it.cardapioId in alvos }
                                    atual to turnosFinais
                                }
                            },
                            onFecharCasa = { soHoje ->
                                executarAcaoDaCasa { repo.fechar(soHoje, agora()) }
                            },
                            onFecharCasaComVolta = { diaDaVolta ->
                                executarAcaoDaCasa(
                                    aoGravar = { mostrarAviso("Casa fechada. Volta ${diaEData(diaDaVolta)}.", FeedbackKind.SUCCESS) },
                                ) { repo.fecharComVolta(diaDaVolta) }
                            },
                            onAbrirCasa = {
                                executarAcaoDaCasa {
                                    repo.abrir()
                                    // A dona acabou de abrir pelo cardápio: tira o aviso de casa fechada na hora.
                                    CasaFechadaReminder(context).cancel()
                                }
                            },
                            onFecharCardapio = { cardapioId, soHoje ->
                                executarGravacao {
                                    val diaFechamento = if (soHoje) diaDaCasa(agora(), resolveStoreTimeZone(db)) else null
                                    repo.mudar { atual, turnos ->
                                        atual.copy(
                                            cardapios = atual.cardapios.map {
                                                if (it.id == cardapioId) it.copy(fechado = Acabou(diaFechamento)) else it
                                            },
                                        ) to turnos
                                    }
                                }
                            },
                            onAbrirCardapio = { cardapioId ->
                                executarMudanca { atual, turnos ->
                                    atual.copy(
                                        cardapios = atual.cardapios.map {
                                            if (it.id == cardapioId) it.copy(fechado = null) else it
                                        },
                                    ) to turnos
                                }
                            },
                            onVoltar = {
                                if (!ocupado) fecharSubtela()
                            },
                        )
                    }

                    TelaDoFluxo.ITEM -> {
                        val rascunho = rascunhoAtivo
                        val idAtual = itemAbertoId
                        if (rascunho != null && idAtual != null) {
                            MontarItem(
                                rascunho = rascunho,
                                itemId = idAtual,
                                dia = dia,
                                mudou = rascunhoMudou,
                                ocupado = ocupado,
                                novoId = novoId,
                                onMudar = { novo -> atualizarRascunho(novo) },
                                onPergunta = { etapaId ->
                                    if (!ocupado) {
                                        limparAviso()
                                        etapaAbertaId = etapaId
                                        telaNome = TelaDoFluxo.PERGUNTA.name
                                    }
                                },
                                onTestar = {
                                    abrirTeste(rascunho, itemAbertoId)
                                },
                                onSalvar = {
                                    val snapshotRascunho = rascunho
                                    val iniciais = idsIniciais.toSet()
                                    executarMudanca(aoGravar = { fecharSubtela() }) { atual, turnos ->
                                        // Itens que já existiam ao abrir o rascunho e outra tela apagou não podem voltar como novos.
                                        val idsAtuais = atual.itens.mapTo(HashSet()) { it.id }
                                        val apagadosFora = iniciais - idsAtuais - idAtual
                                        val rascunhoLimpo = apagadosFora.fold(snapshotRascunho) { acc, id -> acc.semItem(id) }
                                        atual.comItemDe(rascunhoLimpo, idAtual) to turnos
                                    }
                                },
                                onApagar = {
                                    val iniciais = idsIniciais.toSet()
                                    if (idAtual !in iniciais) {
                                        fecharSubtela()
                                    } else {
                                        executarMudanca(aoGravar = { fecharSubtela() }) { atual, turnos ->
                                            atual.semItem(idAtual) to turnos
                                        }
                                    }
                                },
                                onVoltar = {
                                    if (!ocupado) fecharSubtela()
                                },
                            )
                        }
                    }

                    TelaDoFluxo.PERGUNTA -> {
                        val rascunho = rascunhoAtivo
                        val etapaId = etapaAbertaId
                        if (rascunho != null && etapaId != null) {
                            MudarPergunta(
                                rascunho = rascunho,
                                etapaId = etapaId,
                                hoje = dia,
                                ocupado = ocupado,
                                novoId = novoId,
                                onMudar = { novo -> atualizarRascunho(novo) },
                                onPronto = {
                                    if (!ocupado) {
                                        etapaAbertaId = null
                                        telaNome = TelaDoFluxo.ITEM.name
                                    }
                                },
                            )
                        }
                    }
                }

                if (avisoTexto.isNotEmpty()) {
                    FeedbackBanner(
                        message = avisoTexto,
                        kind = avisoKind,
                        onDismiss = { limparAviso() },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .safeBottomBarPadding()
                            .imePadding()
                            .padding(start = 24.dp, end = 24.dp, bottom = 16.dp),
                    )
                }
            }
        }
    }

    casaParaTestar?.let { foto ->
        TestarRoboDialogComRelogio(
            casa = foto,
            clock = { agora().toEpochMilli() },
            onDismiss = { casaParaTestar = null },
        )
    }
}

@Composable
private fun CardapioEstragadoTela(modifier: Modifier = Modifier) {
    val cores = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxSize(),
        color = cores.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .ladosLivres()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Outlined.ErrorOutline,
                contentDescription = null,
                tint = cores.error,
                modifier = Modifier.size(40.dp),
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
            ) {
                Text(
                    text = "O cardápio não abriu",
                    style = MaterialTheme.typography.headlineSmall,
                    color = cores.onBackground,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = "Nada foi apagado. Restaure uma cópia de segurança, ou fale com quem instalou o aplicativo.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = cores.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
