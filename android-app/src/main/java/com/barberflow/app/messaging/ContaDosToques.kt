package com.barberflow.app.messaging

/** Um pedido Novo que espera a casa: quando chegou e se alguém já o viu. */
internal class PedidoParado(val chegou: Long, val visto: Boolean)

/**
 * Quando chamar a casa de novo pelos pedidos que ninguém viu. Só faz a conta: quem lê, marca e toca é [PedidoEsperando].
 *
 * Cada pedido pede um lembrete 5, 15 e 30 minutos depois de chegar. Um lembrete vale por todos, e entre dois passam 10 minutos: o que vence
 * antes disso espera, não some. Depois do último, silêncio.
 */
internal object ContaDosToques {
    val ESPERAS_MS = listOf(5 * 60_000L, 15 * 60_000L, 30 * 60_000L)
    const val ENTRE_MS = 10 * 60_000L
    /** O alarme pode chegar um instante antes da conta exata, e o lembrete que sai agora vale por quem venceria logo depois. */
    const val FOLGA_MS = 30_000L
    /** Com o celular desligado ou o app fechado à força, o que venceu há mais tempo que isto já não chama ninguém. */
    const val RECENTE_MS = 3_600_000L

    /**
     * A hora do próximo lembrete, que pode já ter passado: venceu e ainda não saiu. `null`, nenhum. [ultimo] é o último lembrete que saiu;
     * [avisoAtrasado], o aviso de pedido novo que só saiu na recuperação e por isso também afasta o lembrete.
     */
    fun lembrete(pedidos: List<PedidoParado>, ultimo: Long?, avisoAtrasado: Long?, agora: Long): Long? {
        val livre = listOfNotNull(ultimo, avisoAtrasado).maxOrNull()?.plus(ENTRE_MS)
        return pedidos.filterNot { it.visto }.mapNotNull { pedido ->
            val vence = ESPERAS_MS.map { pedido.chegou + it }.firstOrNull { ultimo == null || it > ultimo + FOLGA_MS } ?: return@mapNotNull null
            maxOf(vence, livre ?: vence).takeIf { maxOf(it, agora) <= pedido.chegou + RECENTE_MS }
        }.minOrNull()
    }
}
