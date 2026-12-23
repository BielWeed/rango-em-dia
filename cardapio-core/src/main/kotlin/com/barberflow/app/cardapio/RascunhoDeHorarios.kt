package com.barberflow.app.cardapio

private const val MINUTOS_NO_DIA: Int = 24 * 60

/** Um turno editado na tela, em minutos do dia da casa (360..1800). */
data class HorarioDaTela(val aceitaDe: Int, val entregaDe: Int, val aceitaAte: Int)

/** Dias da semana (ISO 1..7) que compartilham os mesmos horários na tela. */
data class GrupoDeDias(val dias: Set<Int>, val horarios: List<HorarioDaTela>)

fun gruposDe(turnos: List<Turno>, cardapioId: String): List<GrupoDeDias> =
    diasIguais(turnos, cardapioId).map { (dias, lista) ->
        GrupoDeDias(dias, lista.map { HorarioDaTela(it.aceitaDe, it.entregaDe, it.aceitaAte) })
    }

/**
 * Troca os turnos de [cardapioId] pelos de [grupos], mantendo o id de qualquer turno que continue com o mesmo dia e as mesmas
 * horas e deixando os outros cardápios intocados, na mesma ordem.
 */
fun turnosDe(
    cardapioId: String,
    grupos: List<GrupoDeDias>,
    atuais: List<Turno>,
    novoId: () -> String,
): List<Turno> {
    val idsReaproveitaveis = HashMap<Pair<Int, HorarioDaTela>, ArrayDeque<String>>()
    for (t in atuais) {
        if (t.cardapioId == cardapioId) {
            val chave = t.diaIso to HorarioDaTela(t.aceitaDe, t.entregaDe, t.aceitaAte)
            idsReaproveitaveis.getOrPut(chave) { ArrayDeque() }.addLast(t.id)
        }
    }
    val novos = grupos.flatMap { grupo ->
        grupo.dias.sorted().flatMap { dia ->
            grupo.horarios.map { h ->
                val id = idsReaproveitaveis[dia to h]?.removeFirstOrNull() ?: novoId()
                Turno(
                    id = id,
                    cardapioId = cardapioId,
                    diaIso = dia,
                    aceitaDe = h.aceitaDe,
                    entregaDe = h.entregaDe,
                    aceitaAte = h.aceitaAte,
                )
            }
        }
    }
    return atuais.filter { it.cardapioId != cardapioId } + novos
}

/** Converte um minuto do relógio (0..1439) para o dia da casa (360..1800). Às 6h em ponto, [fim] escolhe o fim do dia (1800). */
fun minutoDoDia(relogio: Int, fim: Boolean = false): Int {
    require(relogio in 0 until MINUTOS_NO_DIA) { "hora do relógio fora de 0..1439" }
    return when {
        relogio < VIRADA_MINUTO -> relogio + MINUTOS_NO_DIA
        relogio == VIRADA_MINUTO && fim -> FIM_DO_DIA_MINUTO
        else -> relogio
    }
}

/** Converte um minuto do dia da casa (360..1800) de volta para o relógio (0..1439). */
fun relogio(minuto: Int): Int = ((minuto % MINUTOS_NO_DIA) + MINUTOS_NO_DIA) % MINUTOS_NO_DIA

/** Põe [dias] no grupo de [indice] e tira esses dias dos outros grupos; grupo que ficar sem dia some. */
fun comDias(grupos: List<GrupoDeDias>, indice: Int, dias: Set<Int>): List<GrupoDeDias> {
    if (indice !in grupos.indices) return grupos
    val limpos = dias.filter { it in 1..7 }.toSet()
    return grupos.mapIndexedNotNull { i, g ->
        val novos = if (i == indice) limpos else g.dias - limpos
        if (novos.isEmpty()) null else g.copy(dias = novos)
    }
}

enum class ErroDeHorario { FIM_ANTES_DO_COMECO, ENTREGA_ANTES_DO_PEDIDO, HORARIOS_SE_CRUZAM, SEM_DIA }

/** Confere um grupo com as mesmas regras de [conferirTurnos]: grupo sem erro nunca gera turno recusado. */
fun erroDoGrupo(g: GrupoDeDias): ErroDeHorario? {
    if (g.dias.isEmpty() || g.dias.any { it !in 1..7 }) return ErroDeHorario.SEM_DIA
    val faixa = VIRADA_MINUTO..FIM_DO_DIA_MINUTO
    for (h in g.horarios) {
        if (h.aceitaDe !in faixa || h.aceitaAte !in faixa || h.aceitaAte <= h.aceitaDe) {
            return ErroDeHorario.FIM_ANTES_DO_COMECO
        }
        if (h.entregaDe !in faixa || h.entregaDe < h.aceitaDe) {
            return ErroDeHorario.ENTREGA_ANTES_DO_PEDIDO
        }
    }
    if (g.horarios.size > MAX_TURNOS_POR_DIA) return ErroDeHorario.HORARIOS_SE_CRUZAM
    val emOrdem = g.horarios.sortedBy { it.aceitaDe }
    if (emOrdem.zipWithNext().any { (a, b) -> b.aceitaDe < a.aceitaAte }) {
        return ErroDeHorario.HORARIOS_SE_CRUZAM
    }
    return null
}
