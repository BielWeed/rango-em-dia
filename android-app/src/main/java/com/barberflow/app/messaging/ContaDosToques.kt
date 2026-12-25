package com.barberflow.app.messaging

/** Um pedido Novo que espera a casa: quando chegou, quando alguém o viu primeiro, e se já provocou o toque curto dele. */
internal class PedidoParado(val id: String, val chegou: Long, val vistoEm: Long? = null, val curtoDado: Boolean = false)

/** O que já tocou e quando a casa respondeu, tudo pela hora do celular. */
internal class NoiteAteAgora(
    val lembrete: Long? = null,
    /** O aviso de pedido novo que só saiu na recuperação ([AvisoRecuperavel]). */
    val avisoAtrasado: Long? = null,
    val curtos: List<Long> = emptyList(),
    /** Cada "Aceitar" e cada "Recusar". */
    val respostas: List<Long> = emptyList(),
    /** Quando começou o dia do caixa: às 6 da manhã. */
    val virada: Long = 0L,
)

/**
 * Quando chamar a casa de novo. Só faz a conta: quem lê, marca e toca é [PedidoEsperando].
 *
 * Pedido que ninguém viu pede um lembrete 5, 15 e 30 minutos depois de chegar. Um lembrete vale por todos, e entre dois passam 10 minutos: o
 * que vence antes disso espera, não some. Depois do último, silêncio.
 *
 * Pedido visto e sem resposta pede um toque curto, um só: 15 minutos depois de chegar ou 10 depois de visto, o que for mais tarde. O curto
 * espera 10 minutos de qualquer lembrete ou curto, e da chegada de um pedido que ninguém viu: esse toca sem parar, e o curto o calaria. O
 * lembrete não espera o curto. São no máximo [CURTOS_POR_VEZ] até a casa aceitar ou recusar algum pedido, para não irritar a casa que não usa
 * esses botões.
 */
internal object ContaDosToques {
    val ESPERAS_MS = listOf(5 * 60_000L, 15 * 60_000L, 30 * 60_000L)
    const val ENTRE_MS = 10 * 60_000L
    /** O alarme pode chegar um instante antes da conta exata, e o lembrete que sai agora vale por quem venceria logo depois. */
    const val FOLGA_MS = 30_000L
    /** Com o celular desligado ou o app fechado à força, o que venceu há mais tempo que isto já não chama ninguém. */
    const val RECENTE_MS = 3_600_000L
    const val CURTOS_POR_VEZ = 2
    private const val CURTO_DA_CHEGADA_MS = 15 * 60_000L
    private const val CURTO_DE_VISTO_MS = 10 * 60_000L

    /** A hora do próximo lembrete, que pode já ter passado: venceu e ainda não saiu. `null`, nenhum. */
    fun lembrete(pedidos: List<PedidoParado>, noite: NoiteAteAgora, agora: Long): Long? {
        val ultimo = noite.lembrete
        val livre = listOfNotNull(ultimo, noite.avisoAtrasado).maxOrNull()?.plus(ENTRE_MS)
        return pedidos.filter { it.vistoEm == null }.mapNotNull { pedido ->
            val vence = ESPERAS_MS.map { pedido.chegou + it }.firstOrNull { ultimo == null || it > ultimo + FOLGA_MS } ?: return@mapNotNull null
            maxOf(vence, livre ?: vence).takeIf { maxOf(it, agora) <= pedido.chegou + RECENTE_MS }
        }.minOrNull()
    }

    /** O próximo toque curto, que também pode já ter passado, e o pedido que o provoca: entre os vencidos, o mais antigo. */
    fun curto(pedidos: List<PedidoParado>, noite: NoiteAteAgora, agora: Long): Pair<Long, PedidoParado>? {
        val ultimaResposta = noite.respostas.maxOrNull() ?: 0L
        if (noite.curtos.count { it > maxOf(noite.virada, ultimaResposta) } >= CURTOS_POR_VEZ) return null
        val chegouSemNinguemVer = pedidos.filter { it.vistoEm == null && it.chegou <= agora + 60_000L }.maxOfOrNull { it.chegou }
        val livre = listOfNotNull(noite.lembrete, noite.avisoAtrasado, noite.curtos.maxOrNull(), chegouSemNinguemVer).maxOrNull()?.plus(ENTRE_MS) ?: 0L
        val liberado = quandoLiberou(noite)
        val horas = pedidos.filter { it.vistoEm != null && !it.curtoDado }.mapNotNull { pedido ->
            val vence = venceOCurto(pedido, agora)
            // Ficou para trás no dia do caixa anterior: às 6 da manhã ninguém é chamado pelo pedido da madrugada.
            if (vence < noite.virada) return@mapNotNull null
            // Calado pelo limite: a casa está com o celular na mão quando responde, e ele espera.
            pedido to maxOf(vence, livre, if (liberado != null && vence <= liberado) liberado + ENTRE_MS else 0L)
        }
        val quando = horas.minOfOrNull { it.second } ?: return null
        return quando to horas.filter { it.second <= maxOf(quando, agora + FOLGA_MS) }.minBy { it.first.chegou }.first
    }

    /** Hora que ficou no futuro é relógio que voltou para trás: conta como já passada, senão o pedido esperaria até ela chegar de novo. */
    private fun venceOCurto(pedido: PedidoParado, agora: Long): Long = listOfNotNull(
        pedido.chegou.takeIf { it <= agora + 60_000L }?.plus(CURTO_DA_CHEGADA_MS), pedido.vistoEm?.takeIf { it <= agora + 60_000L }?.plus(CURTO_DE_VISTO_MS),
    ).maxOrNull() ?: agora

    /** A última resposta que encontrou o limite esgotado. Outra resposta em seguida não empurra de novo quem ela soltou. */
    private fun quandoLiberou(noite: NoiteAteAgora): Long? {
        val respostas = noite.respostas.filter { it > noite.virada }.sorted()
        return respostas.filterIndexed { i, resposta ->
            val desde = respostas.getOrNull(i - 1) ?: noite.virada
            noite.curtos.count { it > desde && it <= resposta } >= CURTOS_POR_VEZ
        }.lastOrNull()
    }
}
