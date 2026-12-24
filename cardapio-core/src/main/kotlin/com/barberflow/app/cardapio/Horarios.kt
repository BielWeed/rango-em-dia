package com.barberflow.app.cardapio

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Depois do fim do turno, o que já está no carrinho ainda pode ser confirmado por este tempo (§4.5, regra 5). */
val TOLERANCIA: Duration = Duration.ofMinutes(15)
const val MAX_TURNOS_POR_DIA: Int = 2
private const val DIAS_A_FRENTE: Long = 8
private const val DIAS_PARA_VOLTA: Long = 30

/**
 * Um turno de um cardápio principal. [diaIso] é o dia da casa (1 = segunda … 7 = domingo) e as horas são minutos contados da
 * meia-noite desse dia: de 360 (6h) a 1800 (6h do dia seguinte). A pizza de sexta até 0h30 é `diaIso = 5, aceitaAte = 1470`.
 */
data class Turno(val id: String, val cardapioId: String, val diaIso: Int, val aceitaDe: Int, val entregaDe: Int, val aceitaAte: Int)

/** Ids dos turnos que a tela não deixa salvar. */
fun conferirTurnos(turnos: List<Turno>): List<String> {
    val faixa = VIRADA_MINUTO..FIM_DO_DIA_MINUTO
    val ruins = turnos.filterNot { t ->
        t.diaIso in 1..7 && listOf(t.aceitaDe, t.entregaDe, t.aceitaAte).all { it in faixa } && t.aceitaDe < t.aceitaAte && t.entregaDe >= t.aceitaDe
    }.map { it.id }.toMutableSet()
    for (doDia in turnos.groupBy { it.cardapioId to it.diaIso }.values) {
        val emOrdem = doDia.sortedBy { it.aceitaDe }
        emOrdem.drop(MAX_TURNOS_POR_DIA).forEach { ruins += it.id }
        emOrdem.zipWithNext { a, b -> if (b.aceitaDe < a.aceitaAte) ruins += b.id }
    }
    return turnos.map { it.id }.filter { it in ruins }
}

sealed interface Pausa {
    data class Ate(val quando: Instant) : Pausa
    data object AteEuVoltar : Pausa
}

/** O que a casa decidiu na mão. [fechada]: "Fechar agora", só hoje ou até abrir. */
data class CasaAgora(val fechada: Acabou? = null, val pausa: Pausa? = null)

/** Um turno num dia de verdade. [dia]: o dia da casa a que ele pertence. [aceitaDe] incluso, [aceitaAte] excluso. */
data class Janela(val cardapioId: String, val dia: LocalDate, val aceitaDe: Instant, val entregaDe: Instant, val aceitaAte: Instant) {
    fun aceitaEm(agora: Instant): Boolean = !agora.isBefore(aceitaDe) && agora.isBefore(aceitaAte)
    fun naTolerancia(agora: Instant): Boolean = !agora.isBefore(aceitaAte) && agora.isBefore(aceitaAte.plus(TOLERANCIA))
}

enum class EstadoDaCasa { ABERTA, PAUSADA, FECHADA_PELA_CASA, FORA_DO_HORARIO }

data class Momento(
    val dia: LocalDate,
    val estado: EstadoDaCasa,
    /** Principais que aceitam item novo agora. Vazio se a casa não está [EstadoDaCasa.ABERTA]. */
    val valendo: List<Janela>,
    val acompanhantes: List<String>,
    /** Turnos que acabaram há menos de [TOLERANCIA]: só servem para confirmar o que já está no carrinho e para a [previsao]. */
    val emTolerancia: List<Janela>,
    /** Principais que ainda abrem hoje: "Pizzas: hoje a partir das 18h". Um por cardápio. */
    val aindaHoje: List<Janela>,
    val proxima: Janela?,
    /** Quando a casa volta a aceitar pedido; `null` se está aberta ou se ninguém sabe. */
    val voltaAs: Instant?,
)

fun momento(cardapios: List<Cardapio>, turnos: List<Turno>, casa: CasaAgora, agora: Instant, fuso: ZoneId): Momento {
    val dia = diaDaCasa(agora, fuso)
    val hoje = janelasDoDia(cardapios, turnos, casa, dia, fuso)
    val noTurno = hoje.filter { it.aceitaEm(agora) }
    val estado = when {
        casa.fechada?.valeAte(dia) == true -> EstadoDaCasa.FECHADA_PELA_CASA
        pausada(casa, agora) -> EstadoDaCasa.PAUSADA
        noTurno.isEmpty() -> EstadoDaCasa.FORA_DO_HORARIO
        else -> EstadoDaCasa.ABERTA
    }
    val aberta = estado == EstadoDaCasa.ABERTA
    val abertos = noTurno.map { it.cardapioId }.toSet()
    val proxima = primeiraAbertura(cardapios, turnos, casa, agora, fuso)
    return Momento(
        dia = dia,
        estado = estado,
        valendo = if (aberta) noTurno else emptyList(),
        acompanhantes = if (!aberta) emptyList() else cardapios.filter { it.tipo == TipoCardapio.ACOMPANHANTE }
            .filter { disponivel(it, dia) }.sortedBy { it.ordem }.map { it.id },
        emTolerancia = if (estado == EstadoDaCasa.FECHADA_PELA_CASA || estado == EstadoDaCasa.PAUSADA) emptyList()
        else (janelasDoDia(cardapios, turnos, casa, dia.minusDays(1), fuso) + hoje).filter { it.naTolerancia(agora) },
        aindaHoje = hoje.filter { it.aceitaDe.isAfter(agora) }.filter { it.cardapioId !in abertos }.distinctBy { it.cardapioId },
        proxima = proxima,
        // A pausa conta mesmo com a casa fechada hoje: fechada e pausada "até eu voltar" ninguém sabe quando volta.
        voltaAs = when {
            aberta -> null
            pausada(casa, agora) -> (casa.pausa as? Pausa.Ate)?.let { voltaDaPausa(cardapios, turnos, casa, it.quando, fuso) }
            else -> proxima?.aceitaDe
        },
    )
}

enum class Confirmacao { NAO, SO_O_QUE_JA_ESTA, PODE }

/**
 * [dia]: o dia da casa com que o carrinho se reconfere em [situacao]. Às 6h05, na tolerância do turno que foi até as 6h, ainda é o dia
 * anterior: o feijão que acabou "só hoje" às 5h50 continua acabado.
 */
data class Conferencia(val pode: Confirmacao, val dia: LocalDate)

/**
 * O que está no carrinho deste cardápio pode ser confirmado agora? Olha também o dia da casa anterior: o turno que vai até as 6h
 * tem os seus 15 minutos depois da virada. O que a casa fechou ou pausou na mão não tem tolerância.
 */
fun podeConfirmar(cardapioId: String, cardapios: List<Cardapio>, turnos: List<Turno>, casa: CasaAgora, agora: Instant, fuso: ZoneId): Conferencia {
    val hoje = diaDaCasa(agora, fuso)
    val nao = Conferencia(Confirmacao.NAO, hoje)
    val cardapio = cardapios.firstOrNull { it.id == cardapioId } ?: return nao
    if (pausada(casa, agora) || casa.fechada?.valeAte(hoje) == true || !disponivel(cardapio, hoje)) return nao
    return listOf(hoje.minusDays(1), hoje).filter { disponivel(cardapio, it) }
        .flatMap { janelasDoDia(cardapios, turnos, casa, it, fuso) }
        .filter { cardapio.tipo == TipoCardapio.ACOMPANHANTE || it.cardapioId == cardapioId }
        .mapNotNull {
            when {
                it.aceitaEm(agora) -> Conferencia(Confirmacao.PODE, it.dia)
                it.naTolerancia(agora) -> Conferencia(Confirmacao.SO_O_QUE_JA_ESTA, it.dia)
                else -> null
            }
        }
        .maxWithOrNull(compareBy<Conferencia> { it.pode }.thenBy { it.dia }) ?: nao
}

/**
 * Hora prevista para entregar ou retirar: o mais tarde entre "agora mais o prazo" e a hora em que a entrega começa. Pedido com dois
 * principais espera o mais tarde; pedido só de acompanhante sai com o primeiro dos que estão valendo que começar a entregar. Conta também o turno que acabou
 * de fechar: quem confirma às 11h05 a marmita que só sai ao meio-dia não pode ouvir "11h45".
 */
fun previsao(cardapiosDoPedido: Set<String>, momento: Momento, prazoMin: Int, agora: Instant): Instant {
    val comoSePedisseAgora = agora.plus(Duration.ofMinutes(prazoMin.toLong()))
    val inicio = (momento.valendo + momento.emTolerancia).filter { it.cardapioId in cardapiosDoPedido }.maxOfOrNull { it.entregaDe }
        ?: momento.valendo.ifEmpty { momento.emTolerancia }.minOfOrNull { it.entregaDe }
    return if (inicio == null) comoSePedisseAgora else maxOf(comoSePedisseAgora, inicio)
}

private fun pausada(casa: CasaAgora, agora: Instant): Boolean = when (val pausa = casa.pausa) {
    null -> false
    Pausa.AteEuVoltar -> true
    is Pausa.Ate -> agora.isBefore(pausa.quando)
}

private fun disponivel(cardapio: Cardapio, dia: LocalDate): Boolean = if (!cardapio.ativo) false else cardapio.fechado?.valeEm(dia) != true

/** Turnos dos principais disponíveis no [dia] da casa, na ordem em que abrem. Casa fechada no dia não tem nenhum. */
private fun janelasDoDia(cardapios: List<Cardapio>, turnos: List<Turno>, casa: CasaAgora, dia: LocalDate, fuso: ZoneId): List<Janela> {
    if (casa.fechada?.valeAte(dia) == true) return emptyList()
    val principais = cardapios.filter { it.tipo == TipoCardapio.PRINCIPAL }.filter { disponivel(it, dia) }.associateBy { it.id }
    return turnos.filter { it.diaIso == dia.dayOfWeek.value }.filter { it.cardapioId in principais }
        .sortedWith(compareBy<Turno> { it.aceitaDe }.thenBy { principais.getValue(it.cardapioId).ordem }.thenBy { it.id })
        .map { Janela(it.cardapioId, dia, instanteDoDia(dia, it.aceitaDe, fuso), instanteDoDia(dia, it.entregaDe, fuso), instanteDoDia(dia, it.aceitaAte, fuso)) }
}

private fun primeiraAbertura(cardapios: List<Cardapio>, turnos: List<Turno>, casa: CasaAgora, depoisDe: Instant, fuso: ZoneId): Janela? {
    val dia = diaDaCasa(depoisDe, fuso)
    val fechada = casa.fechada
    // Fechada por vários dias: a busca de 8 dias começa no dia seguinte ao último fechado, senão não alcança a volta.
    val inicio = when {
        fechada == null || !fechada.valeAte(dia) -> dia
        fechada.soNoDia == null -> return null
        else -> fechada.soNoDia.plusDays(1)
    }
    return (0..DIAS_A_FRENTE).asSequence()
        .flatMap { janelasDoDia(cardapios, turnos, casa, inicio.plusDays(it), fuso).asSequence() }
        .firstOrNull { it.aceitaDe.isAfter(depoisDe) }
}

/** Dias em que a casa pode voltar a abrir: 30 dias a partir de depois de amanhã pelo [hoje] da casa, só nos dias com horário. */
fun diasParaVolta(diasComHorario: Set<Int>, hoje: LocalDate): List<LocalDate> {
    if (diasComHorario.isEmpty()) return emptyList()
    val inicio = hoje.plusDays(2)
    return (0L until DIAS_PARA_VOLTA).map { inicio.plusDays(it) }.filter { it.dayOfWeek.value in diasComHorario }
}

/** [diasParaVolta] a partir dos cardápios principais ativos (que não estão fechados até abrir) e seus turnos. */
fun diasParaVolta(cardapios: List<Cardapio>, turnos: List<Turno>, hoje: LocalDate): List<LocalDate> {
    val principais = cardapios.filter { it.ativo && it.tipo == TipoCardapio.PRINCIPAL && (it.fechado == null || it.fechado.soNoDia != null) }
        .mapTo(HashSet()) { it.id }
    val diasComHorario = turnos.filter { it.cardapioId in principais }.mapTo(HashSet()) { it.diaIso }
    return diasParaVolta(diasComHorario, hoje)
}

/** A pausa acaba dentro de um turno: volta nessa hora. Acaba depois dele: volta na abertura seguinte. */
private fun voltaDaPausa(cardapios: List<Cardapio>, turnos: List<Turno>, casa: CasaAgora, fim: Instant, fuso: ZoneId): Instant? {
    val aberta = janelasDoDia(cardapios, turnos, casa, diaDaCasa(fim, fuso), fuso).any { it.aceitaEm(fim) }
    return if (aberta) fim else primeiraAbertura(cardapios, turnos, casa, fim, fuso)?.aceitaDe
}

/** Quem vende marmita ou prato abre no almoço: é o primeiro horário que a tela sugere. */
fun vendeNoAlmoco(nomeDoCardapio: String): Boolean = Regex("(?i)marmit|almo[cç]o|prato|quentinha|self|executiv").containsMatchIn(nomeDoCardapio)
