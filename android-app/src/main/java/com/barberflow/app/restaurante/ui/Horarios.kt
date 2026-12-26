package com.barberflow.app.restaurante.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.barberflow.app.adega.ui.ClockPicker
import com.barberflow.app.adega.ui.DialogoDiaDaVolta
import com.barberflow.app.adega.ui.formatClockMinute
import com.barberflow.app.cardapio.vendeNoAlmoco
import com.barberflow.app.cardapio.Acabou
import com.barberflow.app.cardapio.ErroDeHorario
import com.barberflow.app.cardapio.GrupoDeDias
import com.barberflow.app.cardapio.HorarioDaTela
import com.barberflow.app.cardapio.MAX_TURNOS_POR_DIA
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.cardapio.comDias
import com.barberflow.app.cardapio.diaEData
import com.barberflow.app.cardapio.diasParaVolta
import com.barberflow.app.cardapio.erroDoGrupo
import com.barberflow.app.cardapio.gruposDe
import com.barberflow.app.cardapio.minutoDoDia
import com.barberflow.app.cardapio.relogio
import com.barberflow.app.cardapio.textoDosDias
import com.barberflow.app.cardapio.turnosDe
import com.barberflow.app.ui.AoLadoOuEmbaixo
import com.barberflow.app.ui.ladosLivres
import com.barberflow.app.ui.safeBottomBarPadding
import java.time.LocalDate

data class CardapioNaTela(
    val id: String,
    val nome: String,
    val acompanhante: Boolean,
    val selo: String,
    val valendo: Boolean,
    val fechado: Acabou?,
)

private val FormaCartao = RoundedCornerShape(20.dp)
private val FormaCaixaHora = RoundedCornerShape(12.dp)
private val FormaDialogo = RoundedCornerShape(24.dp)
private val FormaQuadrado = RoundedCornerShape(6.dp)
private val FormaLinhaTocavel = RoundedCornerShape(12.dp)

private val TODOS_OS_DIAS: Set<Int> = (1..7).toSet()
private val HORARIO_PADRAO = HorarioDaTela(aceitaDe = 18 * 60, entregaDe = 18 * 60 + 30, aceitaAte = 23 * 60)
private val HORARIO_ALMOCO = HorarioDaTela(aceitaDe = 10 * 60, entregaDe = 11 * 60, aceitaAte = 14 * 60)

private val DIAS_DA_SEMANA: List<Pair<Int, String>> = listOf(
    1 to "Segunda",
    2 to "Terça",
    3 to "Quarta",
    4 to "Quinta",
    5 to "Sexta",
    6 to "Sábado",
    7 to "Domingo",
)

private enum class CampoHora(val rotulo: String) {
    DE("Pedidos desde"),
    ENTREGA("Entrega desde"),
    ATE("Pedidos até"),
}

private data class EdicaoDeHora(
    val cardapioId: String,
    val indiceGrupo: Int,
    val indiceHorario: Int,
    val campo: CampoHora,
    val minutoRelogio: Int,
)

private data class EdicaoDeDias(
    val cardapioId: String,
    val indiceGrupo: Int?,
    val dias: Set<Int>,
)

// Salva o rascunho como lista plana de strings para sobreviver à rotação no Bundle do Android.
private val RascunhoSaver: Saver<Map<String, List<GrupoDeDias>>, Any> = listSaver<Map<String, List<GrupoDeDias>>, String>(
    save = { mapa ->
        buildList {
            for ((id, grupos) in mapa) {
                add(id)
                add(grupos.size.toString())
                for (g in grupos) {
                    add(g.dias.sorted().joinToString(","))
                    add(g.horarios.size.toString())
                    for (h in g.horarios) {
                        add("${h.aceitaDe},${h.entregaDe},${h.aceitaAte}")
                    }
                }
            }
        }
    },
    restore = { lista ->
        val mapa = LinkedHashMap<String, List<GrupoDeDias>>()
        var i = 0
        while (i < lista.size) {
            val id = lista[i++]
            val nGrupos = lista[i++].toInt()
            val grupos = List(nGrupos) {
                val diasTexto = lista[i++]
                val dias = if (diasTexto.isEmpty()) emptySet() else diasTexto.split(',').map { it.toInt() }.toSet()
                val nHorarios = lista[i++].toInt()
                val horarios = List(nHorarios) {
                    val p = lista[i++].split(',')
                    HorarioDaTela(p[0].toInt(), p[1].toInt(), p[2].toInt())
                }
                GrupoDeDias(dias, horarios)
            }
            mapa[id] = grupos
        }
        mapa
    },
)

private val EdicaoDeHoraSaver: Saver<EdicaoDeHora?, Any> = listSaver(
    save = { e ->
        if (e == null) {
            emptyList()
        } else {
            listOf(
                e.cardapioId,
                e.indiceGrupo.toString(),
                e.indiceHorario.toString(),
                e.campo.name,
                e.minutoRelogio.toString(),
            )
        }
    },
    restore = { lista ->
        if (lista.size < 5) {
            null
        } else {
            EdicaoDeHora(
                cardapioId = lista[0],
                indiceGrupo = lista[1].toInt(),
                indiceHorario = lista[2].toInt(),
                campo = CampoHora.valueOf(lista[3]),
                minutoRelogio = lista[4].toInt(),
            )
        }
    },
)

private val EdicaoDeDiasSaver: Saver<EdicaoDeDias?, Any> = listSaver(
    save = { e ->
        if (e == null) {
            emptyList()
        } else {
            listOf(
                e.cardapioId,
                e.indiceGrupo?.toString().orEmpty(),
                e.dias.sorted().joinToString(","),
            )
        }
    },
    restore = { lista ->
        if (lista.size < 3) {
            null
        } else {
            val diasTexto = lista[2]
            EdicaoDeDias(
                cardapioId = lista[0],
                indiceGrupo = lista[1].toIntOrNull(),
                dias = if (diasTexto.isEmpty()) emptySet() else diasTexto.split(',').map { it.toInt() }.toSet(),
            )
        }
    },
)

private fun rascunhoInicial(
    cardapios: List<CardapioNaTela>,
    turnos: List<Turno>,
): Map<String, List<GrupoDeDias>> =
    cardapios.filterNot { it.acompanhante }.associate { it.id to gruposDe(turnos, it.id) }

private fun assinatura(grupos: List<GrupoDeDias>): Map<Int, List<HorarioDaTela>> {
    val porDia = HashMap<Int, MutableList<HorarioDaTela>>()
    for (g in grupos) {
        for (d in g.dias) {
            porDia.getOrPut(d) { mutableListOf() }.addAll(g.horarios)
        }
    }
    return porDia.mapValues { (_, horarios) ->
        horarios.sortedWith(compareBy<HorarioDaTela> { it.aceitaDe }.thenBy { it.aceitaAte }.thenBy { it.entregaDe })
    }
}

private fun mesmoCardapio(
    a: List<GrupoDeDias>,
    b: List<GrupoDeDias>,
): Boolean = a.all { erroDoGrupo(it) == null } && assinatura(a) == assinatura(b)

@Composable
internal fun Horarios(
    cardapios: List<CardapioNaTela>,
    turnos: List<Turno>,
    casaFechada: Acabou?,
    hoje: LocalDate,
    ocupado: Boolean,
    novoId: () -> String,
    onSalvar: (List<Turno>) -> Unit,
    onFecharCasa: (soHoje: Boolean) -> Unit,
    onFecharCasaComVolta: (LocalDate) -> Unit = {},
    onAbrirCasa: () -> Unit,
    onFecharCardapio: (id: String, soHoje: Boolean) -> Unit,
    onAbrirCardapio: (id: String) -> Unit,
    onVoltar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cores = MaterialTheme.colorScheme
    val empilhado = LocalDensity.current.fontScale > 1.5f
    val idsPrincipais = remember(cardapios) { cardapios.filterNot { it.acompanhante }.map { it.id } }
    val idsPrincipaisSet = remember(idsPrincipais) { idsPrincipais.toSet() }
    val baseAtual = remember(cardapios, turnos) { rascunhoInicial(cardapios, turnos) }

    // Só os cardápios editados pelo dono entram aqui; os demais são lidos sempre do estado atual.
    var rascunho by rememberSaveable(stateSaver = RascunhoSaver) {
        mutableStateOf<Map<String, List<GrupoDeDias>>>(emptyMap())
    }

    var editandoHora by rememberSaveable(stateSaver = EdicaoDeHoraSaver) { mutableStateOf<EdicaoDeHora?>(null) }
    var editandoDias by rememberSaveable(stateSaver = EdicaoDeDiasSaver) { mutableStateOf<EdicaoDeDias?>(null) }
    var cardapioNoDialogoId by rememberSaveable { mutableStateOf<String?>(null) }
    var escolhendoVolta by rememberSaveable { mutableStateOf(false) }
    var pedirConfirmacaoSaida by rememberSaveable { mutableStateOf(false) }

    var enviandoEnvio by remember { mutableStateOf(false) }

    LaunchedEffect(casaFechada) {
        if (casaFechada != null && escolhendoVolta) {
            escolhendoVolta = false
        }
    }

    // Limpa do rascunho qualquer cardápio que sumiu ou já coincide com o estado salvo.
    LaunchedEffect(idsPrincipaisSet, baseAtual) {
        if (rascunho.isNotEmpty()) {
            val filtrado = LinkedHashMap<String, List<GrupoDeDias>>()
            for ((id, grupos) in rascunho) {
                if (id in idsPrincipaisSet && !mesmoCardapio(grupos, baseAtual[id].orEmpty())) {
                    filtrado[id] = grupos
                }
            }
            if (filtrado != rascunho) {
                rascunho = filtrado
            }
        }
    }

    // Trava toque duplo no mesmo quadro sem prender o botão caso a gravação falhe antes de `ocupado` virar true.
    LaunchedEffect(enviandoEnvio, ocupado) {
        if (enviandoEnvio && !ocupado) {
            enviandoEnvio = false
        }
    }

    val rascunhoAtivo = remember(idsPrincipaisSet, rascunho, baseAtual) {
        rascunho.filter { (id, grupos) ->
            id in idsPrincipaisSet && !mesmoCardapio(grupos, baseAtual[id].orEmpty())
        }
    }
    val gruposVisiveis = remember(idsPrincipais, rascunhoAtivo, baseAtual) {
        idsPrincipais.associateWith { id -> rascunhoAtivo[id] ?: baseAtual[id].orEmpty() }
    }
    val houveMudanca = rascunhoAtivo.isNotEmpty()
    val temErro = rascunhoAtivo.values.any { grupos ->
        grupos.any { erroDoGrupo(it) != null }
    }
    val podeSalvar = houveMudanca && !temErro && !ocupado

    fun atualizarCardapio(cardapioId: String, transformar: (List<GrupoDeDias>) -> List<GrupoDeDias>) {
        if (ocupado) return
        val atual = rascunhoAtivo[cardapioId] ?: baseAtual[cardapioId].orEmpty()
        val novo = transformar(atual)
        val proximo = LinkedHashMap<String, List<GrupoDeDias>>(rascunhoAtivo)
        if (mesmoCardapio(novo, baseAtual[cardapioId].orEmpty())) {
            proximo.remove(cardapioId)
        } else {
            proximo[cardapioId] = novo
        }
        rascunho = proximo
        enviandoEnvio = false
    }

    fun tentarVoltar() {
        if (houveMudanca) {
            pedirConfirmacaoSaida = true
        } else {
            onVoltar()
        }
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
                Text(
                    text = "Horários",
                    style = MaterialTheme.typography.headlineMedium,
                    color = cores.onSurface,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                )
            }
            Text(
                text = "Cada cardápio abre e fecha sozinho",
                style = MaterialTheme.typography.bodyMedium,
                color = cores.onSurfaceVariant,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp),
            )
            Text(
                text = "Pode passar da meia-noite, até as 6h. Exemplo: das 18h às 3h.",
                style = MaterialTheme.typography.bodyMedium,
                color = cores.onSurfaceVariant,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp),
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 24.dp, top = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                for (cardapio in cardapios) {
                    val gruposDoCardapio = gruposVisiveis[cardapio.id].orEmpty()
                    CartaoCardapio(
                        cardapio = cardapio,
                        grupos = gruposDoCardapio,
                        ocupado = ocupado,
                        empilhado = empilhado,
                        onTocarNome = { cardapioNoDialogoId = cardapio.id },
                        onTocarDias = { indiceGrupo ->
                            val dias = gruposDoCardapio.getOrNull(indiceGrupo)?.dias ?: return@CartaoCardapio
                            editandoDias = EdicaoDeDias(cardapio.id, indiceGrupo, dias)
                        },
                        onTocarHora = { indiceGrupo, indiceHorario, campo, minutoAtual ->
                            editandoHora = EdicaoDeHora(
                                cardapioId = cardapio.id,
                                indiceGrupo = indiceGrupo,
                                indiceHorario = indiceHorario,
                                campo = campo,
                                minutoRelogio = relogio(minutoAtual),
                            )
                        },
                        onOutroHorario = { diasLivres ->
                            editandoDias = EdicaoDeDias(cardapio.id, null, diasLivres)
                        },
                        onSegundoHorario = { indiceGrupo ->
                            atualizarCardapio(cardapio.id) { atuais ->
                                val alvo = atuais.getOrNull(indiceGrupo) ?: return@atualizarCardapio atuais
                                val primeiro = alvo.horarios.firstOrNull()
                                val novo = if (
                                    primeiro != null &&
                                    primeiro.aceitaDe >= HORARIO_ALMOCO.aceitaAte &&
                                    primeiro.aceitaAte > HORARIO_PADRAO.aceitaDe
                                ) {
                                    HORARIO_ALMOCO
                                } else {
                                    HORARIO_PADRAO
                                }
                                val horarios = if (alvo.horarios.size >= MAX_TURNOS_POR_DIA) alvo.horarios.dropLast(1) else alvo.horarios + novo
                                atuais.mapIndexed { i, g -> if (i == indiceGrupo) g.copy(horarios = horarios) else g }
                            }
                        },
                    )
                }

                Text(
                    text = "Quer receber pedidos antes de começar a entregar? Adiante só \"Pedidos desde\". Exemplo: pedidos desde 8h, entrega desde 11h.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = cores.onSurfaceVariant,
                )

                CartaoFecharCasa(
                    casaFechada = casaFechada,
                    hoje = hoje,
                    ocupado = ocupado,
                    empilhado = empilhado,
                    onFecharCasa = onFecharCasa,
                    onEscolherVolta = { escolhendoVolta = true },
                    onAbrirCasa = onAbrirCasa,
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .ladosLivres()
                .safeBottomBarPadding()
                .padding(horizontal = 24.dp, vertical = 16.dp),
        ) {
            Button(
                onClick = {
                    if (houveMudanca && !temErro && !ocupado && !enviandoEnvio) {
                        enviandoEnvio = true
                        var resultado = turnos
                        for (id in idsPrincipais) {
                            val gruposEditados = rascunhoAtivo[id] ?: continue
                            resultado = turnosDe(id, gruposEditados, resultado, novoId)
                        }
                        onSalvar(resultado)
                    }
                },
                enabled = podeSalvar,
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
                    text = "Salvar horários",
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }

    val horaAtual = editandoHora
    if (horaAtual != null) {
        DialogoRelogio(
            edicao = horaAtual,
            onMudar = { editandoHora = horaAtual.copy(minutoRelogio = it) },
            onCancelar = { editandoHora = null },
            onPronto = {
                val novoMinuto = minutoDoDia(horaAtual.minutoRelogio, fim = horaAtual.campo == CampoHora.ATE)
                atualizarCardapio(horaAtual.cardapioId) { atuais ->
                    atuais.mapIndexed { ig, grupo ->
                        if (ig != horaAtual.indiceGrupo) {
                            grupo
                        } else {
                            grupo.copy(
                                horarios = grupo.horarios.mapIndexed { ih, h ->
                                    if (ih != horaAtual.indiceHorario) {
                                        h
                                    } else {
                                        when (horaAtual.campo) {
                                            CampoHora.DE -> h.copy(aceitaDe = novoMinuto)
                                            CampoHora.ENTREGA -> h.copy(entregaDe = novoMinuto)
                                            CampoHora.ATE -> h.copy(aceitaAte = novoMinuto)
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
                editandoHora = null
            },
        )
    }

    val diasAtual = editandoDias
    if (diasAtual != null) {
        DialogoDias(
            edicao = diasAtual,
            onAlternarDia = { dia ->
                val marcados = if (dia in diasAtual.dias) diasAtual.dias - dia else diasAtual.dias + dia
                editandoDias = diasAtual.copy(dias = marcados)
            },
            onCancelar = { editandoDias = null },
            onApagar = {
                val indice = diasAtual.indiceGrupo
                if (indice != null) {
                    atualizarCardapio(diasAtual.cardapioId) { atuais ->
                        comDias(atuais, indice, emptySet())
                    }
                }
                editandoDias = null
            },
            onPronto = {
                if (diasAtual.dias.isNotEmpty()) {
                    atualizarCardapio(diasAtual.cardapioId) { atuais ->
                        val indice = diasAtual.indiceGrupo
                        if (indice != null) {
                            comDias(atuais, indice, diasAtual.dias)
                        } else {
                            val almoco = cardapios.firstOrNull { it.id == diasAtual.cardapioId }?.let { vendeNoAlmoco(it.nome) } == true
                            val comNovo = atuais + GrupoDeDias(emptySet(), listOf(if (almoco) HORARIO_ALMOCO else HORARIO_PADRAO))
                            comDias(comNovo, comNovo.lastIndex, diasAtual.dias)
                        }
                    }
                    editandoDias = null
                }
            },
        )
    }

    val cardapioDialogo = cardapioNoDialogoId?.let { id -> cardapios.firstOrNull { it.id == id } }
    if (cardapioDialogo != null) {
        DialogoCardapio(
            cardapio = cardapioDialogo,
            onCancelar = { cardapioNoDialogoId = null },
            onFechar = { soHoje ->
                cardapioNoDialogoId = null
                onFecharCardapio(cardapioDialogo.id, soHoje)
            },
            onAbrir = {
                cardapioNoDialogoId = null
                onAbrirCardapio(cardapioDialogo.id)
            },
        )
    }

    if (escolhendoVolta && casaFechada == null) {
        val diasComHorario = remember(cardapios, turnos) {
            val abertos = cardapios.filter { !it.acompanhante && (it.fechado == null || it.fechado.soNoDia != null) }.mapTo(HashSet()) { it.id }
            turnos.filter { it.cardapioId in abertos }.mapTo(HashSet()) { it.diaIso }
        }
        DialogoDiaDaVolta(
            dias = remember(diasComHorario, hoje) { diasParaVolta(diasComHorario, hoje) },
            habilitado = !ocupado,
            onEscolher = { dia ->
                if (escolhendoVolta && !ocupado) {
                    escolhendoVolta = false
                    onFecharCasaComVolta(dia)
                }
            },
            onCancelar = { escolhendoVolta = false },
        )
    }

    if (pedirConfirmacaoSaida) {
        DialogoSairSemSalvar(
            onContinuar = { pedirConfirmacaoSaida = false },
            onSair = {
                pedirConfirmacaoSaida = false
                onVoltar()
            },
        )
    }
}

@Composable
private fun CartaoCardapio(
    cardapio: CardapioNaTela,
    grupos: List<GrupoDeDias>,
    ocupado: Boolean,
    empilhado: Boolean,
    onTocarNome: () -> Unit,
    onTocarDias: (indiceGrupo: Int) -> Unit,
    onTocarHora: (indiceGrupo: Int, indiceHorario: Int, campo: CampoHora, minutoAtual: Int) -> Unit,
    onOutroHorario: (diasLivres: Set<Int>) -> Unit,
    onSegundoHorario: (indiceGrupo: Int) -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    Surface(
        shape = FormaCartao,
        color = cores.surface,
        border = BorderStroke(1.dp, cores.outlineVariant),
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AoLadoOuEmbaixo(
                principal = {
                    Box(
                        modifier = Modifier
                            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                            .clip(FormaLinhaTocavel)
                            .clickable(enabled = !ocupado, role = Role.Button, onClick = onTocarNome)
                            .padding(end = 8.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            text = cardapio.nome,
                            style = MaterialTheme.typography.titleLarge,
                            color = cores.onSurface,
                        )
                    }
                },
                lateral = {
                    if (cardapio.selo.isNotBlank()) {
                        val selo = @Composable {
                            Surface(
                                shape = CircleShape,
                                color = if (cardapio.valendo) cores.primaryContainer else cores.surfaceVariant,
                                shadowElevation = 0.dp,
                            ) {
                                Text(
                                    text = cardapio.selo,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        letterSpacing = 0.sp,
                                        fontWeight = FontWeight.Medium,
                                    ),
                                    color = if (cardapio.valendo) cores.onPrimaryContainer else cores.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                )
                            }
                        }
                        // Selo "Fechado por você" também abre o diálogo para reabrir o cardápio.
                        if (cardapio.fechado != null) {
                            Box(
                                modifier = Modifier
                                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                    .clip(CircleShape)
                                    .clickable(enabled = !ocupado, role = Role.Button, onClick = onTocarNome),
                                contentAlignment = Alignment.Center,
                            ) { selo() }
                        } else {
                            selo()
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                vaoEmbaixo = 6.dp,
            )

            if (cardapio.acompanhante) {
                Text(
                    text = "Sem horário: acompanha o que estiver aberto",
                    style = MaterialTheme.typography.bodyMedium,
                    color = cores.onSurfaceVariant,
                )
            } else {
                if (grupos.isEmpty()) {
                    Text(
                        text = "Sem horário. O robô não vende este cardápio.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = cores.onSurfaceVariant,
                    )
                } else {
                    grupos.forEachIndexed { indiceGrupo, grupo ->
                        if (indiceGrupo > 0) {
                            HorizontalDivider(color = cores.outlineVariant)
                        }
                        BlocoGrupoDeDias(
                            grupo = grupo,
                            ocupado = ocupado,
                            empilhado = empilhado,
                            onTocarDias = { onTocarDias(indiceGrupo) },
                            onSegundoHorario = { onSegundoHorario(indiceGrupo) },
                            onTocarHora = { indiceHorario, campo, minutoAtual ->
                                onTocarHora(indiceGrupo, indiceHorario, campo, minutoAtual)
                            },
                        )
                    }
                }

                val diasLivres = TODOS_OS_DIAS - grupos.flatMap { it.dias }.toSet()
                if (diasLivres.isNotEmpty()) {
                    TextButton(
                        onClick = { onOutroHorario(diasLivres) },
                        enabled = !ocupado,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = "+ Outro horário",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BlocoGrupoDeDias(
    grupo: GrupoDeDias,
    ocupado: Boolean,
    empilhado: Boolean,
    onTocarDias: () -> Unit,
    onSegundoHorario: () -> Unit,
    onTocarHora: (indiceHorario: Int, campo: CampoHora, minutoAtual: Int) -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    val erro = erroDoGrupo(grupo)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(FormaLinhaTocavel)
                .clickable(enabled = !ocupado, role = Role.Button, onClick = onTocarDias)
                .padding(vertical = 8.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                text = textoDosDias(grupo.dias).ifEmpty { "Escolher dias" },
                style = MaterialTheme.typography.titleMedium,
                color = if (ocupado) cores.onSurfaceVariant else cores.onSurface,
            )
        }

        grupo.horarios.forEachIndexed { indiceHorario, horario ->
            FileiraDeHoras(
                horario = horario,
                habilitado = !ocupado,
                empilhado = empilhado,
                onTocar = { campo, minutoAtual -> onTocarHora(indiceHorario, campo, minutoAtual) },
            )
        }

        if (erro != null) {
            Text(
                text = mensagemDeErro(erro),
                style = MaterialTheme.typography.bodySmall,
                color = cores.error,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }

        // Almoço e janta no mesmo dia: vale para cada grupo, mesmo com a casa fechada em algum dia da semana.
        val temSegundo = grupo.horarios.size >= MAX_TURNOS_POR_DIA
        TextButton(
            onClick = onSegundoHorario,
            enabled = !ocupado,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Text(
                text = if (temSegundo) "Tirar o segundo horário" else "+ Segundo horário",
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

@Composable
private fun FileiraDeHoras(
    horario: HorarioDaTela,
    habilitado: Boolean,
    empilhado: Boolean,
    onTocar: (CampoHora, Int) -> Unit,
) {
    if (empilhado) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CaixaDeHora(
                rotulo = CampoHora.DE.rotulo,
                minuto = horario.aceitaDe,
                habilitado = habilitado,
                onClick = { onTocar(CampoHora.DE, horario.aceitaDe) },
                modifier = Modifier.fillMaxWidth(),
            )
            CaixaDeHora(
                rotulo = CampoHora.ENTREGA.rotulo,
                minuto = horario.entregaDe,
                habilitado = habilitado,
                onClick = { onTocar(CampoHora.ENTREGA, horario.entregaDe) },
                modifier = Modifier.fillMaxWidth(),
            )
            CaixaDeHora(
                rotulo = CampoHora.ATE.rotulo,
                minuto = horario.aceitaAte,
                habilitado = habilitado,
                onClick = { onTocar(CampoHora.ATE, horario.aceitaAte) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CaixaDeHora(
                rotulo = CampoHora.DE.rotulo,
                minuto = horario.aceitaDe,
                habilitado = habilitado,
                onClick = { onTocar(CampoHora.DE, horario.aceitaDe) },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
            CaixaDeHora(
                rotulo = CampoHora.ENTREGA.rotulo,
                minuto = horario.entregaDe,
                habilitado = habilitado,
                onClick = { onTocar(CampoHora.ENTREGA, horario.entregaDe) },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
            CaixaDeHora(
                rotulo = CampoHora.ATE.rotulo,
                minuto = horario.aceitaAte,
                habilitado = habilitado,
                onClick = { onTocar(CampoHora.ATE, horario.aceitaAte) },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
        }
    }
}

@Composable
private fun CaixaDeHora(
    rotulo: String,
    minuto: Int,
    habilitado: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cores = MaterialTheme.colorScheme
    val horaTexto = formatClockMinute(relogio(minuto))
    Surface(
        shape = FormaCaixaHora,
        color = cores.background,
        border = BorderStroke(1.dp, cores.outlineVariant),
        shadowElevation = 0.dp,
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(FormaCaixaHora)
            .clickable(enabled = habilitado, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "$rotulo, $horaTexto" },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = rotulo,
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.sp),
                color = cores.onSurfaceVariant,
            )
            Text(
                text = horaTexto,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                ),
                color = if (habilitado) cores.onSurface else cores.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CartaoFecharCasa(
    casaFechada: Acabou?,
    hoje: LocalDate,
    ocupado: Boolean,
    empilhado: Boolean,
    onFecharCasa: (soHoje: Boolean) -> Unit,
    onEscolherVolta: () -> Unit,
    onAbrirCasa: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    Surface(
        shape = FormaCartao,
        color = cores.surface,
        border = BorderStroke(1.dp, cores.outlineVariant),
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (casaFechada == null) {
                Text(
                    text = "Fechar agora",
                    style = MaterialTheme.typography.titleLarge,
                    color = cores.onSurface,
                )
                Text(
                    text = "A casa toda. Para fechar um só, toque nele.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = cores.onSurfaceVariant,
                )
                if (empilhado) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BotaoFecharCasa("Só hoje, até as 6h", !ocupado, { onFecharCasa(true) }, Modifier.fillMaxWidth())
                        BotaoFecharCasa("Até eu abrir", !ocupado, { onFecharCasa(false) }, Modifier.fillMaxWidth())
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BotaoFecharCasa(
                            rotulo = "Só hoje, até as 6h",
                            habilitado = !ocupado,
                            onClick = { onFecharCasa(true) },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                        BotaoFecharCasa(
                            rotulo = "Até eu abrir",
                            habilitado = !ocupado,
                            onClick = { onFecharCasa(false) },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                    }
                }
                BotaoFecharCasa("Escolher o dia da volta", !ocupado, onEscolherVolta, Modifier.fillMaxWidth())
            } else {
                Text(
                    text = "Casa fechada",
                    style = MaterialTheme.typography.titleLarge,
                    color = cores.onSurface,
                )
                val ultimoDia = casaFechada.soNoDia
                Text(
                    text = when {
                        ultimoDia == null -> "Até você abrir"
                        ultimoDia.isAfter(hoje) -> "Fechada, volta ${diaEData(ultimoDia.plusDays(1))}"
                        else -> "Só hoje, volta às 6h"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = cores.onSurfaceVariant,
                )
                Button(
                    onClick = onAbrirCasa,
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
                        .heightIn(min = 48.dp),
                ) {
                    Text(
                        text = "Abrir a casa",
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun BotaoFecharCasa(
    rotulo: String,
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
        modifier = modifier.heightIn(min = 48.dp),
    ) {
        Text(
            text = rotulo,
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DialogoRelogio(
    edicao: EdicaoDeHora,
    onMudar: (Int) -> Unit,
    onCancelar: () -> Unit,
    onPronto: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    BasicAlertDialog(
        onDismissRequest = onCancelar,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .widthIn(max = 560.dp)
                .fillMaxWidth(),
            shape = FormaDialogo,
            color = cores.surface,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                ClockPicker(
                    title = edicao.campo.rotulo,
                    selectedMinute = edicao.minutoRelogio,
                    enabled = true,
                    onChange = onMudar,
                )
                val cancelar: @Composable (Modifier) -> Unit = { tamanho ->
                    OutlinedButton(
                        onClick = onCancelar,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, cores.outlineVariant),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = cores.onSurface),
                        modifier = tamanho.heightIn(min = 48.dp),
                    ) {
                        Text("Cancelar", style = MaterialTheme.typography.labelLarge)
                    }
                }
                val pronto: @Composable (Modifier) -> Unit = { tamanho ->
                    Button(
                        onClick = onPronto,
                        shape = MaterialTheme.shapes.medium,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = cores.primary,
                            contentColor = cores.onPrimary,
                        ),
                        modifier = tamanho.heightIn(min = 48.dp),
                    ) {
                        Text("Pronto", style = MaterialTheme.typography.labelLarge)
                    }
                }
                val densidade = LocalDensity.current
                val medidor = rememberTextMeasurer()
                val estiloBotao = MaterialTheme.typography.labelLarge
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val larguraMetade = with(densidade) { ((maxWidth - 8.dp) / 2).roundToPx() }
                    val margemBotao = with(densidade) { 48.dp.roundToPx() }
                    val empilhar = densidade.fontScale >= 1.25f ||
                        medidor.measure("Cancelar", estiloBotao).size.width + margemBotao > larguraMetade ||
                        medidor.measure("Pronto", estiloBotao).size.width + margemBotao > larguraMetade
                    if (empilhar) {
                        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            pronto(Modifier.fillMaxWidth())
                            cancelar(Modifier.fillMaxWidth())
                        }
                    } else {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            cancelar(Modifier.weight(1f))
                            pronto(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DialogoDias(
    edicao: EdicaoDeDias,
    onAlternarDia: (Int) -> Unit,
    onCancelar: () -> Unit,
    onApagar: () -> Unit,
    onPronto: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    BasicAlertDialog(
        onDismissRequest = onCancelar,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .widthIn(max = 560.dp)
                .fillMaxWidth(),
            shape = FormaDialogo,
            color = cores.surface,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Dias deste horário",
                    style = MaterialTheme.typography.titleLarge,
                    color = cores.onSurface,
                    modifier = Modifier.semantics { heading() },
                )

                for ((diaIso, nome) in DIAS_DA_SEMANA) {
                    val marcado = diaIso in edicao.dias
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(FormaLinhaTocavel)
                            .toggleable(
                                value = marcado,
                                enabled = true,
                                role = Role.Checkbox,
                                onValueChange = { onAlternarDia(diaIso) },
                            )
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        QuadradoDia(marcado = marcado)
                        Text(
                            text = nome,
                            style = MaterialTheme.typography.bodyLarge,
                            color = cores.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                if (edicao.dias.isEmpty()) {
                    Text(
                        text = mensagemDeErro(ErroDeHorario.SEM_DIA),
                        style = MaterialTheme.typography.bodySmall,
                        color = cores.error,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }

                Spacer(Modifier.height(4.dp))
                Button(
                    onClick = onPronto,
                    enabled = edicao.dias.isNotEmpty(),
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

                if (edicao.indiceGrupo != null) {
                    TextButton(
                        onClick = onApagar,
                        colors = ButtonDefaults.textButtonColors(contentColor = cores.error),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Text("Apagar este horário", style = MaterialTheme.typography.labelLarge)
                    }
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
    }
}

@Composable
private fun QuadradoDia(marcado: Boolean) {
    val cores = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(20.dp)
            .clip(FormaQuadrado)
            .then(
                if (marcado) {
                    Modifier.background(cores.primary)
                } else {
                    Modifier.border(1.5.dp, cores.outline, FormaQuadrado)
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
private fun DialogoCardapio(
    cardapio: CardapioNaTela,
    onCancelar: () -> Unit,
    onFechar: (soHoje: Boolean) -> Unit,
    onAbrir: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    val fechado = cardapio.fechado
    BasicAlertDialog(
        onDismissRequest = onCancelar,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .widthIn(max = 560.dp)
                .fillMaxWidth(),
            shape = FormaDialogo,
            color = cores.surface,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (fechado == null) {
                    Text(
                        text = "Fechar ${cardapio.nome} agora?",
                        style = MaterialTheme.typography.titleLarge,
                        color = cores.onSurface,
                        modifier = Modifier.semantics { heading() },
                    )
                    Button(
                        onClick = { onFechar(true) },
                        shape = MaterialTheme.shapes.medium,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = cores.primary,
                            contentColor = cores.onPrimary,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Text("Só hoje, até as 6h", style = MaterialTheme.typography.titleMedium)
                    }
                    OutlinedButton(
                        onClick = { onFechar(false) },
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, cores.outline),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = cores.onSurface),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Text("Até eu abrir", style = MaterialTheme.typography.titleMedium)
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
                } else {
                    Text(
                        text = cardapio.nome,
                        style = MaterialTheme.typography.titleLarge,
                        color = cores.onSurface,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        text = if (fechado.soNoDia != null) "Só hoje, volta às 6h" else "Até você abrir",
                        style = MaterialTheme.typography.bodyMedium,
                        color = cores.onSurfaceVariant,
                    )
                    Button(
                        onClick = onAbrir,
                        shape = MaterialTheme.shapes.medium,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = cores.primary,
                            contentColor = cores.onPrimary,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Text("Abrir ${cardapio.nome}", style = MaterialTheme.typography.titleMedium)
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
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DialogoSairSemSalvar(
    onContinuar: () -> Unit,
    onSair: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    BasicAlertDialog(
        onDismissRequest = onContinuar,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .widthIn(max = 560.dp)
                .fillMaxWidth(),
            shape = FormaDialogo,
            color = cores.surface,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Sair sem salvar?",
                    style = MaterialTheme.typography.titleLarge,
                    color = cores.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = "As mudanças nos horários ainda não foram salvas.",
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
    }
}

private fun mensagemDeErro(erro: ErroDeHorario): String = when (erro) {
    ErroDeHorario.FIM_ANTES_DO_COMECO -> "O fim precisa ser depois do começo."
    ErroDeHorario.ENTREGA_ANTES_DO_PEDIDO -> "A entrega não pode começar antes dos pedidos."
    ErroDeHorario.HORARIOS_SE_CRUZAM -> "Os dois horários se cruzam."
    ErroDeHorario.SEM_DIA -> "Marque pelo menos um dia."
}
