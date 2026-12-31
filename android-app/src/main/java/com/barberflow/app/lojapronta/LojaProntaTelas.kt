package com.barberflow.app.lojapronta

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barberflow.app.adega.data.Guardado
import com.barberflow.app.adega.data.RestauranteEntity
import com.barberflow.app.adega.data.ResultadoDaMudanca
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.data.resolveStoreTimeZone
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.adega.ui.AdegaMinOrderSheet
import com.barberflow.app.adega.ui.AdegaNeighborhoodsSheet
import com.barberflow.app.adega.ui.AdegaPixSheet
import com.barberflow.app.adega.ui.applyPixGuard
import com.barberflow.app.cardapio.Acabou
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.cardapio.diaDaCasa
import com.barberflow.app.cardapio.estadoDoCardapio
import com.barberflow.app.cardapio.reais
import com.barberflow.app.mensagens.chavePixParaLer
import com.barberflow.app.restaurante.ui.CardapioNaTela
import com.barberflow.app.restaurante.ui.Horarios
import com.barberflow.app.safeDatabaseFlow
import kotlinx.coroutines.CancellationException
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/** As telas do arquivo recebido. [abrirWhatsApp] é `null` quando não há WhatsApp no celular. */
@Composable
internal fun LojaProntaTelas(fluxo: LojaProntaFluxo, abrirWhatsApp: (() -> Unit)?, sair: (Saida) -> Unit) {
    val seletor = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? -> uri?.let(fluxo::abrir) }
    val procurar = {
        try {
            seletor.launch(TIPOS_DO_ARQUIVO)
        } catch (_: RuntimeException) {
            fluxo.aviso = "Não foi possível abrir os arquivos deste celular. Tente de novo."
        }
    }
    when (val tela = fluxo.tela) {
        TelaDaLoja.Carregando, is TelaDaLoja.Sair -> Esperando()
        TelaDaLoja.Comeco -> Comeco(fluxo)
        TelaDaLoja.ComoAbrir -> ComoAbrir(fluxo, procurar, abrirWhatsApp)
        is TelaDaLoja.Resumo -> Resumo(fluxo, tela.resumo)
        is TelaDaLoja.NaoAbriu -> NaoAbriu(fluxo, tela.texto, procurar, abrirWhatsApp)
        TelaDaLoja.JaTemLoja -> JaTemLoja { sair(Saida.APP) }
        is TelaDaLoja.Conferir -> Conferencia(fluxo, tela.passo, aoSair = { sair(Saida.APP) })
    }
}

@Composable
private fun Esperando() {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.semantics { contentDescription = "Abrindo" })
        }
    }
}

@Composable
private fun Comeco(fluxo: LojaProntaFluxo) {
    TelaDaLojaPronta(titulo = null, onVoltar = null, ocupado = fluxo.ocupado) {
        Spacer(Modifier.height(16.dp))
        Pergunta("Você recebeu um arquivo com a sua loja pronta?", "Quem te vendeu pode ter mandado pelo WhatsApp.")
        BotaoDaLoja(Acao("Sim, abrir o arquivo") { fluxo.mostrar(TelaDaLoja.ComoAbrir) }, fluxo.ocupado)
        OutlinedButton(
            onClick = fluxo::vouCadastrar,
            enabled = !fluxo.ocupado,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        ) { Text("Não, vou cadastrar", fontSize = 17.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface) }
    }
}

@Composable
private fun ComoAbrir(fluxo: LojaProntaFluxo, procurar: () -> Unit, abrirWhatsApp: (() -> Unit)?) {
    val voltar = { fluxo.mostrar(TelaDaLoja.Comeco) }
    BackHandler(onBack = voltar)
    TelaDaLojaPronta(
        titulo = "Abrir o arquivo pronto",
        onVoltar = voltar,
        ocupado = fluxo.ocupado,
        aviso = fluxo.aviso,
        principal = abrirWhatsApp?.let { Acao("Abrir o WhatsApp", it) },
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Instrucao(1, "No WhatsApp, abra a conversa com quem te mandou")
                Instrucao(2, "Toque no arquivo")
                Instrucao(3, "Se o celular perguntar, escolha Rango em Dia")
            }
        }
        Cartao(
            { Linha("O arquivo já está no celular", "Procurar e abrir", !fluxo.ocupado, aoTocar = procurar) },
            { Linha("Não achei o arquivo", "Cadastrar a loja agora", !fluxo.ocupado, aoTocar = fluxo::vouCadastrar) },
        )
    }
}

@Composable
private fun Instrucao(numero: Int, texto: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(32.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
            Text("$numero", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Text(texto, fontSize = 16.sp, lineHeight = 22.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun Resumo(fluxo: LojaProntaFluxo, resumo: ResumoDaLoja) {
    var vendoPrecos by rememberSaveable { mutableStateOf(false) }
    if (vendoPrecos) {
        BackHandler { vendoPrecos = false }
        TelaDaLojaPronta(titulo = "Cardápio e preços", onVoltar = { vendoPrecos = false }, ocupado = false) {
            if (resumo.precos.isNotEmpty()) {
                Cartao(*resumo.precos.map { linha -> @Composable { Linha(linha.titulo, linha.texto) } }.toTypedArray())
            }
        }
        return
    }
    BackHandler { fluxo.naoEOMeu() }
    TelaDaLojaPronta(
        titulo = "É este o seu restaurante?",
        onVoltar = fluxo::naoEOMeu,
        ocupado = fluxo.ocupado,
        aviso = fluxo.aviso,
        principal = Acao("Sim, é o meu", fluxo::eOMeu),
        alternativa = Acao("Não é o meu restaurante", fluxo::naoEOMeu),
    ) {
        Pergunta(resumo.nome, "Algo errado? Toque em Sim e corrija depois.")
        val linhas = buildList<@Composable () -> Unit> {
            add { Linha("Cardápio", "${itensEmTexto(resumo.itens)}. Toque para ver os preços", !fluxo.ocupado) { vendoPrecos = true } }
            add { Linha("Horário", resumo.horario) }
            add { Linha("Entrega", resumo.entrega) }
            add { Linha("Pagamento", resumo.pagamento) }
            add { Linha("Endereço da casa", resumo.endereco) }
            add { Linha("WhatsApp da cozinha", resumo.cozinha) }
            resumo.pessoas?.let { pessoas -> add { Linha("Clientes e pedidos", pessoas) } }
        }
        Cartao(*linhas.toTypedArray())
    }
}

@Composable
private fun NaoAbriu(fluxo: LojaProntaFluxo, texto: String, procurar: () -> Unit, abrirWhatsApp: (() -> Unit)?) {
    val voltar = { fluxo.mostrar(TelaDaLoja.ComoAbrir) }
    BackHandler(onBack = voltar)
    TelaDaLojaPronta(
        titulo = "Abrir o arquivo pronto",
        onVoltar = voltar,
        ocupado = fluxo.ocupado,
        aviso = fluxo.aviso,
        principal = abrirWhatsApp?.let { Acao("Pedir de novo pelo WhatsApp", it) },
    ) {
        Pergunta("Este arquivo não abriu", texto)
        Cartao(
            { Linha("Escolher outro arquivo", habilitada = !fluxo.ocupado, aoTocar = procurar) },
            { Linha("Cadastrar sem o arquivo", habilitada = !fluxo.ocupado, aoTocar = fluxo::vouCadastrar) },
        )
    }
}

@Composable
private fun JaTemLoja(aoSair: () -> Unit) {
    BackHandler(onBack = aoSair)
    TelaDaLojaPronta(
        titulo = "Abrir o arquivo pronto",
        onVoltar = aoSair,
        ocupado = false,
        principal = Acao("Abrir o Rango em Dia", aoSair),
    ) {
        Pergunta("Este celular já tem um restaurante", "Nada mudou no aplicativo.")
        Cartao({ Linha("Quer trocar pelo do arquivo?", "Em Ajustes, toque em Mais ajustes, depois em Guardar ou mandar a loja e em Voltar para uma cópia.") })
    }
}

/** Os três passos antes do robô. Lê sempre o banco: o que a pessoa muda numa folha aparece aqui na hora. */
@Composable
private fun Conferencia(fluxo: LojaProntaFluxo, passo: PassoDaConferencia, aoSair: () -> Unit) {
    val db = fluxo.db
    val loja = remember(db) { RoomStoreRepository(db) }
    val casaRepo = remember(db) { RoomCasaRepository(db) }
    val ajustes by remember(loja) { safeDatabaseFlow({ loja.observeSettings() }, fluxo::bancoFalhou) }.collectAsState(null)
    val bairros by remember(loja) { safeDatabaseFlow({ loja.observeNeighborhoods() }, fluxo::bancoFalhou) }.collectAsState(null)
    val casa by remember(casaRepo) { safeDatabaseFlow({ casaRepo.observarCasa() }, fluxo::bancoFalhou) }.collectAsState(null)
    val guardado by remember(casaRepo) { safeDatabaseFlow({ casaRepo.observarCardapio() }, fluxo::bancoFalhou) }.collectAsState(null)
    val editando = fluxo.editando

    val voltar = {
        val anterior = PassoDaConferencia.entries.getOrNull(passo.ordinal - 1)
        if (anterior == null) aoSair() else fluxo.mostrar(TelaDaLoja.Conferir(anterior))
    }
    BackHandler { if (editando.isEmpty()) voltar() else if (!fluxo.ocupado) fluxo.editar("") }

    val s = ajustes
    val c = casa
    val b = bairros
    val g = guardado
    if (s == null || c == null || b == null || g == null) {
        Esperando()
        return
    }

    fun salvarAjustes(aoFalhar: (String) -> Unit, aoGravar: () -> Unit, mudar: (StoreSettings) -> StoreSettings) =
        fluxo.salvar(aoFalhar, aoGravar) {
            val antes = loja.settings()
            loja.saveSettings(applyPixGuard(antes, mudar(antes)).settings)
        }

    when (passo) {
        PassoDaConferencia.HORARIO -> {
            val pronto = g as? Guardado.Pronto
            if (editando.isNotEmpty() && pronto != null) {
                EditarHorario(fluxo, casaRepo, pronto.cardapio, pronto.turnos, c) { fluxo.editar("") }
                return
            }
            Passo(fluxo, passo, voltar, "Está certo", "Mudar o horário", { fluxo.editar("horario") }) {
                Pergunta("O horário está certo?", "O robô só aceita pedido nesse horário.")
                val linhas = pronto?.let { horarios(it.cardapio, it.turnos, comFechados = true) }.orEmpty()
                CartaoDeLinhas(linhas.ifEmpty { listOf(LinhaDaLoja("Sem horário", "O robô não aceita nenhum pedido.")) })
            }
        }

        PassoDaConferencia.TAXAS -> {
            Passo(fluxo, passo, voltar, "Estão certas", "Mudar as taxas", { fluxo.editar("bairros") }) {
                Pergunta("As taxas de entrega estão certas?", "O robô cobra esses valores.")
                val linhas = taxas(c, s, b)
                Cartao(
                    *linhas.map { linha -> @Composable { Linha(linha.titulo, linha.texto) } }.toTypedArray(),
                    { Linha("Pedido mínimo", if (s.minOrderCents == 0L) "Sem mínimo" else reais(s.minOrderCents), !fluxo.ocupado) { fluxo.editar("minimo") } },
                )
            }
            when (editando) {
                "bairros" -> AdegaNeighborhoodsSheet(
                    neighborhoods = b,
                    busy = fluxo.ocupado,
                    onSaveNeighborhood = { bairro, aoFalhar, aoGravar -> fluxo.salvar(aoFalhar, aoGravar) { loja.saveNeighborhood(bairro) } },
                    settings = s,
                    onSaveSettings = { _, aoFalhar, aoGravar, mudar -> salvarAjustes(aoFalhar, aoGravar, mudar) },
                    onDismiss = { fluxo.editar("") },
                )
                "minimo" -> AdegaMinOrderSheet(
                    settings = s,
                    busy = fluxo.ocupado,
                    onSaveSettings = { _, aoFalhar, aoGravar, mudar -> salvarAjustes(aoFalhar, aoGravar, mudar) },
                    onDismiss = { fluxo.editar("") },
                )
            }
        }

        PassoDaConferencia.PIX -> {
            val chave = s.pixKey.trim()
            if (chave.isEmpty()) {
                TelaDaLojaPronta(
                    titulo = null,
                    onVoltar = voltar,
                    ocupado = fluxo.ocupado,
                    aviso = fluxo.aviso,
                    passo = passo.ordinal + 1,
                    principal = Acao("Colocar a chave") { fluxo.editar("pix") },
                    alternativa = Acao("Não recebo Pix") {
                        fluxo.confirmar(passo) { loja.settings().let { loja.saveSettings(it.copy(acceptPix = false, newNumberPixFirst = false)) } }
                    },
                ) { Pergunta("Qual é a sua chave Pix?", "O dinheiro dos clientes vai para ela.") }
            } else {
                Passo(fluxo, passo, voltar, "Sim, é minha", "Não, mudar a chave", { fluxo.editar("pix") }) {
                    Pergunta("Esta chave Pix é sua?", "O dinheiro dos clientes vai para ela.")
                    CartaoDeLinhas(
                        listOf(
                            LinhaDaLoja(chavePixParaLer(chave), "Chave Pix"),
                            LinhaDaLoja(s.pixHolderName.trim().ifEmpty { "Sem nome" }, "Nome que aparece no banco"),
                        ),
                    )
                }
            }
            if (editando.isNotEmpty()) {
                AdegaPixSheet(
                    settings = s,
                    activateOnSave = true,
                    busy = fluxo.ocupado,
                    onSaveSettings = { _, aoFalhar, aoGravar, mudar -> salvarAjustes(aoFalhar, aoGravar, mudar) },
                    onDismiss = { fluxo.editar("") },
                )
            }
        }
    }
}

@Composable
private fun Passo(
    fluxo: LojaProntaFluxo,
    passo: PassoDaConferencia,
    voltar: () -> Unit,
    certo: String,
    mudar: String,
    aoMudar: () -> Unit,
    conteudo: @Composable () -> Unit,
) = TelaDaLojaPronta(
    titulo = null,
    onVoltar = voltar,
    ocupado = fluxo.ocupado,
    aviso = fluxo.aviso,
    passo = passo.ordinal + 1,
    principal = Acao(certo) { fluxo.confirmar(passo) },
    alternativa = Acao(mudar, aoMudar),
) { conteudo() }

@Composable
private fun CartaoDeLinhas(linhas: List<LinhaDaLoja>) =
    Cartao(*linhas.map { linha -> @Composable { Linha(linha.titulo, linha.texto) } }.toTypedArray())

internal fun taxas(casa: RestauranteEntity, ajustes: StoreSettings, bairros: List<Neighborhood>): List<LinhaDaLoja> {
    if (!casa.entregaAtiva) return listOf(LinhaDaLoja("Entrega", "Desligada"))
    fun valor(cents: Long) = if (cents == 0L) "Grátis" else reais(cents)
    val linhas = bairros.filter { it.active }.map { LinhaDaLoja(it.name, valor(it.deliveryFeeCents)) } +
        listOfNotNull(ajustes.cityDeliveryFeeCents?.let { LinhaDaLoja("Resto da cidade", valor(it)) })
    return linhas.ifEmpty { listOf(LinhaDaLoja("Nenhum bairro", "O robô não aceita entrega.")) }
}

/** A tela de horários que já existe na aba Cardápio, gravando do mesmo jeito. */
@Composable
private fun EditarHorario(
    fluxo: LojaProntaFluxo,
    repo: RoomCasaRepository,
    cardapio: CardapioDaCasa,
    turnos: List<Turno>,
    casa: RestauranteEntity,
    aoFechar: () -> Unit,
) {
    val fuso by produceState<ZoneId?>(null, fluxo) {
        try {
            value = resolveStoreTimeZone(fluxo.db)
        } catch (cancelado: CancellationException) {
            throw cancelado
        } catch (_: Exception) {
            fluxo.bancoFalhou()
        }
    }
    val zona = fuso
    if (zona == null) {
        Esperando()
        return
    }
    val agora = remember { Instant.now() }
    val hoje = diaDaCasa(agora, zona)
    val naTela = remember(cardapio, turnos, casa, zona) {
        cardapio.cardapios.filter { it.ativo }.sortedBy { it.ordem }.map { c ->
            val estado = estadoDoCardapio(cardapio, turnos, casa.casaAgora(), c.id, agora, zona)
            CardapioNaTela(
                id = c.id,
                nome = c.nome,
                acompanhante = c.tipo == TipoCardapio.ACOMPANHANTE,
                selo = estado.titulo,
                valendo = estado.valendo,
                fechado = c.fechado?.takeIf { it.valeEm(hoje) },
            )
        }
    }
    val editados = naTela.filterNot { it.acompanhante }.mapTo(HashSet()) { it.id }
    fun mudar(aoGravar: () -> Unit = {}, f: (CardapioDaCasa, List<Turno>) -> Pair<CardapioDaCasa, List<Turno>>) =
        fluxo.salvar(aoGravar = aoGravar) {
            check(repo.mudar(f) == ResultadoDaMudanca.Gravada) { "o horário não foi gravado" }
        }

    fun fechar(id: String, valor: Acabou?) = mudar { atual, t ->
        atual.copy(cardapios = atual.cardapios.map { if (it.id == id) it.copy(fechado = valor) else it }) to t
    }
    Horarios(
        cardapios = naTela,
        turnos = turnos,
        casaFechada = casa.casaAgora().fechada?.takeIf { it.valeAte(hoje) },
        hoje = hoje,
        ocupado = fluxo.ocupado,
        novoId = { UUID.randomUUID().toString() },
        onSalvar = { novos ->
            mudar(aoFechar) { atual, antigos -> atual to antigos.filterNot { it.cardapioId in editados } + novos.filter { it.cardapioId in editados } }
        },
        onFecharCasa = { soHoje -> fluxo.salvar { repo.fechar(soHoje, Instant.now()) } },
        onFecharCasaComVolta = { dia -> fluxo.salvar { repo.fecharComVolta(dia) } },
        onAbrirCasa = { fluxo.salvar { repo.abrir() } },
        onFecharCardapio = { id, soHoje -> fechar(id, Acabou(if (soHoje) hoje else null)) },
        onAbrirCardapio = { id -> fechar(id, null) },
        onVoltar = { if (!fluxo.ocupado) aoFechar() },
    )
    if (fluxo.aviso.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { fluxo.aviso = "" },
            text = { Text(fluxo.aviso, fontSize = 16.sp) },
            confirmButton = { TextButton(onClick = { fluxo.aviso = "" }) { Text("Entendi") } },
        )
    }
}
