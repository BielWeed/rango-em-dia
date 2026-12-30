package com.barberflow.app.ajustes

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barberflow.app.adega.data.ResultadoDaMudanca
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.data.resolveStoreTimeZone
import com.barberflow.app.adega.ui.ClockPicker
import com.barberflow.app.adega.ui.SettingsModalSheet
import com.barberflow.app.adega.ui.formatClockMinute
import com.barberflow.app.cardapio.Acabou
import com.barberflow.app.cardapio.Cardapio
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.ErroDeHorario
import com.barberflow.app.cardapio.GrupoDeDias
import com.barberflow.app.cardapio.HorarioDaTela
import com.barberflow.app.cardapio.MAX_TURNOS_POR_DIA
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.cardapio.comDias
import com.barberflow.app.cardapio.diaDaCasa
import com.barberflow.app.cardapio.erroDoGrupo
import com.barberflow.app.cardapio.gruposDe
import com.barberflow.app.cardapio.minutoDoDia
import com.barberflow.app.cardapio.relogio
import com.barberflow.app.cardapio.textoDosDias
import com.barberflow.app.cardapio.turnosDe
import com.barberflow.app.cardapio.vendeNoAlmoco
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.lojapronta.Acao
import com.barberflow.app.lojapronta.BotaoDaLoja
import com.barberflow.app.lojapronta.Cartao
import com.barberflow.app.lojapronta.Linha
import com.barberflow.app.lojapronta.Secao
import com.barberflow.app.restaurante.ui.mensagemDeRecusa
import com.barberflow.app.ui.FeedbackNotice
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

private val DA_NOITE = HorarioDaTela(aceitaDe = 18 * 60, entregaDe = 18 * 60 + 30, aceitaAte = 23 * 60)
private val DO_ALMOCO = HorarioDaTela(aceitaDe = 10 * 60, entregaDe = 11 * 60, aceitaAte = 14 * 60)
private val DIAS = listOf("Segunda", "Terça", "Quarta", "Quinta", "Sexta", "Sábado", "Domingo")
private const val NENHUM = -1

private enum class Hora(val rotulo: String) {
    ACEITA_DE("Aceita pedido a partir das"),
    ENTREGA_DE("Entrega a partir das"),
    ACEITA_ATE("Aceita pedido até as"),
}

/** Quais horas valem em cada dia: a ordem dos grupos na tela não é mudança. */
private fun porDia(grupos: List<GrupoDeDias>) = grupos.flatMap { g -> g.dias.flatMap { dia -> g.horarios.map { dia to it } } }.toSet()

/** Texto simples, para sobreviver ao giro e à morte do processo: "123=600-660-870;1080-1110-1380|7=600-660-840". */
internal fun gruposEmTexto(grupos: List<GrupoDeDias>): String = grupos.joinToString("|") { g ->
    g.dias.sorted().joinToString("") + "=" + g.horarios.joinToString(";") { "${it.aceitaDe}-${it.entregaDe}-${it.aceitaAte}" }
}

internal fun gruposDoTexto(texto: String): List<GrupoDeDias> = if (texto.isEmpty()) emptyList() else texto.split("|").map { grupo ->
    val (dias, horas) = grupo.split("=")
    GrupoDeDias(
        dias.map { it.digitToInt() }.toSet(),
        horas.split(";").map { h -> h.split("-").map { it.toInt() }.let { (de, entrega, ate) -> HorarioDaTela(de, entrega, ate) } },
    )
}

private fun erroEmTexto(erro: ErroDeHorario): String = when (erro) {
    ErroDeHorario.FIM_ANTES_DO_COMECO -> "O fim precisa ser depois do começo."
    ErroDeHorario.ENTREGA_ANTES_DO_PEDIDO -> "A entrega não pode começar antes dos pedidos."
    ErroDeHorario.HORARIOS_SE_CRUZAM -> "Os dois horários se cruzam."
    ErroDeHorario.SEM_DIA -> "Marque pelo menos um dia."
}

/** Muda sobre o cardápio gravado naquele instante, não sobre o que a tela leu: o que outra tela gravou no meio continua. */
private suspend fun mudarCardapio(db: AppDatabase, mudar: (CardapioDaCasa, List<Turno>) -> Pair<CardapioDaCasa, List<Turno>>): String? =
    when (val resultado = RoomCasaRepository(db).mudar(mudar)) {
        ResultadoDaMudanca.Gravada -> null
        is ResultadoDaMudanca.Recusada -> throw FeedbackNotice(mensagemDeRecusa(resultado))
        ResultadoDaMudanca.Estragado -> throw FeedbackNotice("O cardápio não abriu. Veja a aba Cardápio.")
    }

/** Os dias e as horas de um cardápio só. Salvar troca os horários dele; os dos outros cardápios nem passam por aqui. */
@Composable
internal fun PaginaHorarioDoCardapio(p: NaPagina, cardapio: Cardapio, turnos: List<Turno>, hoje: LocalDate, aoFechar: () -> Unit) {
    BackHandler { if (!p.ocupado) aoFechar() }
    val guardados = gruposDe(turnos, cardapio.id)
    // Nulo enquanto ela não mexe: assim a página acompanha o que está gravado.
    var rascunho by rememberSaveable { mutableStateOf<String?>(null) }
    val grupos = rascunho?.let(::gruposDoTexto) ?: guardados
    val mudou = porDia(grupos) != porDia(guardados)
    var conferido by rememberSaveable { mutableStateOf(false) }
    val gravacao = rememberGravacao(p.host, aoFechar)

    // Qual hora está na folha: o grupo, o horário dentro dele e o campo.
    var horaAberta by rememberSaveable { mutableStateOf<String?>(null) }
    var minuto by rememberSaveable { mutableIntStateOf(0) }
    // Qual grupo está escolhendo os dias. O número depois do último é um horário novo.
    var diasDoGrupo by rememberSaveable { mutableIntStateOf(NENHUM) }
    var marcados by rememberSaveable { mutableStateOf("") }

    fun mudar(novos: List<GrupoDeDias>) {
        rascunho = gruposEmTexto(novos)
        gravacao.mexeu()
    }

    fun mudarGrupo(qual: Int, com: (GrupoDeDias) -> GrupoDeDias) = mudar(grupos.mapIndexed { i, g -> if (i == qual) com(g) else g })

    fun abrirDias(qual: Int, dias: Set<Int>) {
        marcados = dias.sorted().joinToString("")
        diasDoGrupo = qual
    }

    val temErro = grupos.any { erroDoGrupo(it) != null }
    PaginaDeAjuste(
        titulo = "Horário de ${cardapio.nome}",
        ocupado = p.ocupado,
        aoVoltar = aoFechar,
        mudou = mudou,
        erro = if (conferido && temErro) "Confira o horário marcado em vermelho." else gravacao.erro,
        salvar = Acao("Salvar") {
            conferido = true
            when {
                temErro -> Unit
                !mudou -> aoFechar()
                else -> gravacao.gravar("Horário de ${cardapio.nome} salvo.") {
                    mudarCardapio(p.db) { atual, todos -> atual to turnosDe(cardapio.id, grupos, todos) { UUID.randomUUID().toString() } }
                }
            }
        },
    ) {
        if (grupos.isEmpty()) Explicacao("Sem horário. O robô não vende este cardápio.")
        grupos.forEachIndexed { qual, grupo ->
            Cartao({ Linha("Dias", textoDosDias(grupo.dias), !p.ocupado) { abrirDias(qual, grupo.dias) } })
            grupo.horarios.forEachIndexed { vez, horario ->
                if (grupo.horarios.size > 1) Secao(if (vez == 0) "Primeiro horário" else "Segundo horário")
                for (hora in Hora.entries) {
                    val valor = when (hora) {
                        Hora.ACEITA_DE -> horario.aceitaDe
                        Hora.ENTREGA_DE -> horario.entregaDe
                        Hora.ACEITA_ATE -> horario.aceitaAte
                    }
                    CampoQueAbre(hora.rotulo, formatClockMinute(relogio(valor)), p.ocupado) {
                        minuto = relogio(valor)
                        horaAberta = "$qual-$vez-${hora.name}"
                    }
                }
            }
            erroDoGrupo(grupo)?.let { erro ->
                Text(
                    erroEmTexto(erro),
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            if (grupo.horarios.size < MAX_TURNOS_POR_DIA) {
                BotaoDeTexto("+ Outro horário (almoço e janta)", !p.ocupado) {
                    val primeiro = grupo.horarios.first()
                    val eDaNoite = primeiro.aceitaDe >= DO_ALMOCO.aceitaAte && primeiro.aceitaAte > DA_NOITE.aceitaDe
                    mudarGrupo(qual) { it.copy(horarios = it.horarios + if (eDaNoite) DO_ALMOCO else DA_NOITE) }
                }
            } else {
                BotaoDeTexto("Tirar o segundo horário", !p.ocupado) { mudarGrupo(qual) { it.copy(horarios = it.horarios.dropLast(1)) } }
            }
        }
        val livres = (1..7).toSet() - grupos.flatMap { it.dias }.toSet()
        if (livres.isNotEmpty()) {
            BotaoDeTexto(if (grupos.isEmpty()) "+ Colocar horário" else "+ Outros dias, com outro horário", !p.ocupado) { abrirDias(grupos.size, livres) }
        }
        FecharOuAbrir(p, cardapio, hoje)
    }

    horaAberta?.let { aberta ->
        val (qual, vez, nome) = aberta.split("-")
        val hora = Hora.valueOf(nome)
        SettingsModalSheet(title = hora.rotulo, busy = p.ocupado, onDismiss = { horaAberta = null }) {
            ClockPicker(title = "Hora", selectedMinute = minuto, enabled = !p.ocupado, onChange = { minuto = it })
            BotaoDaLoja(
                Acao("Pronto") {
                    horaAberta = null
                    // O dia da casa vai das 6h às 6h: "até as 6h" é o fim dele, não o começo.
                    val novo = minutoDoDia(minuto, fim = hora == Hora.ACEITA_ATE)
                    mudarGrupo(qual.toInt()) { g ->
                        g.copy(
                            horarios = g.horarios.mapIndexed { i, h ->
                                when {
                                    i != vez.toInt() -> h
                                    hora == Hora.ACEITA_DE -> h.copy(aceitaDe = novo)
                                    hora == Hora.ENTREGA_DE -> h.copy(entregaDe = novo)
                                    else -> h.copy(aceitaAte = novo)
                                }
                            },
                        )
                    }
                },
                p.ocupado,
            )
        }
    }

    if (diasDoGrupo != NENHUM) {
        val novo = diasDoGrupo >= grupos.size
        SettingsModalSheet(title = "Dias", busy = p.ocupado, onDismiss = { diasDoGrupo = NENHUM }) {
            Cartao(
                *DIAS.mapIndexed { i, nome ->
                    val dia = (i + 1).toString()
                    @Composable { LinhaDeMarcar(nome, dia in marcados, !p.ocupado) { marcados = if (it) marcados + dia else marcados.replace(dia, "") } }
                }.toTypedArray(),
            )
            if (marcados.isEmpty()) Explicacao(erroEmTexto(ErroDeHorario.SEM_DIA))
            BotaoDaLoja(
                Acao("Pronto") {
                    if (marcados.isNotEmpty()) {
                        val base = if (novo) grupos + GrupoDeDias(emptySet(), listOf(if (vendeNoAlmoco(cardapio.nome)) DO_ALMOCO else DA_NOITE)) else grupos
                        mudar(comDias(base, diasDoGrupo, marcados.map { it.digitToInt() }.toSet()))
                        diasDoGrupo = NENHUM
                    }
                },
                p.ocupado,
            )
            if (!novo) {
                BotaoVermelho("Apagar o horário destes dias", !p.ocupado) {
                    mudar(comDias(grupos, diasDoGrupo, emptySet()))
                    diasDoGrupo = NENHUM
                }
            }
        }
    }
}

/** Vale na hora, sem o Salvar: é para o dia em que acabou a comida ou a cozinha não abre. */
@Composable
private fun FecharOuAbrir(p: NaPagina, cardapio: Cardapio, hoje: LocalDate) {
    fun gravar(mensagem: String, fechado: suspend () -> Acabou?) = p.host.gravarNaHora(mensagem) {
        val novo = fechado()
        mudarCardapio(p.db) { atual, todos ->
            atual.copy(cardapios = atual.cardapios.map { if (it.id == cardapio.id) it.copy(fechado = novo) else it }) to todos
        }
    }

    val fechado = cardapio.fechado?.takeIf { it.valeEm(hoje) }
    if (fechado == null) {
        BotaoDeTexto("Hoje não vou vender ${cardapio.nome}", !p.ocupado, MaterialTheme.colorScheme.error) {
            gravar("${cardapio.nome}: fechado só por hoje.") { Acabou(diaDaCasa(Instant.now(), resolveStoreTimeZone(p.db))) }
        }
    } else {
        Explicacao(if (fechado.soNoDia != null) "Você fechou só por hoje." else "Você fechou. Só volta a vender quando você tocar aqui.")
        BotaoDeTexto("Voltar a vender ${cardapio.nome}", !p.ocupado) { gravar("${cardapio.nome} de volta à venda.") { null } }
    }
}

@Composable
private fun BotaoDeTexto(texto: String, habilitado: Boolean, cor: Color = MaterialTheme.colorScheme.primary, aoTocar: () -> Unit) {
    TextButton(onClick = aoTocar, enabled = habilitado, contentPadding = PaddingValues(vertical = 8.dp), modifier = Modifier.heightIn(min = 48.dp)) {
        Text(texto, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = cor)
    }
}

@Composable
private fun LinhaDeMarcar(titulo: String, marcada: Boolean, habilitada: Boolean, aoMudar: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = marcada, enabled = habilitada, role = Role.Checkbox, onValueChange = aoMudar)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(titulo, fontSize = 16.sp, lineHeight = 22.sp, modifier = Modifier.weight(1f))
        Checkbox(checked = marcada, onCheckedChange = null, enabled = habilitada)
    }
}
